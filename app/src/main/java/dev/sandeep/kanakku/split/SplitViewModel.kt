package dev.sandeep.kanakku.split

import android.app.Application
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import dev.sandeep.kanakku.Draft
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.Person
import dev.sandeep.kanakku.data.Source
import dev.sandeep.kanakku.voice.CategoryKeywords
import dev.sandeep.kanakku.voice.LocalVoiceParser
import dev.sandeep.kanakku.voice.OnDeviceTranscriber
import dev.sandeep.kanakku.voice.WavRecorder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Everything about the split in progress. Kept in memory only: it survives swiping between tabs and is
 * gone when the app closes or you start a new split.
 */
class SplitViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.app

    var text by mutableStateOf("")
    val people = mutableStateListOf(ME)
    val items = mutableStateListOf<SplitItem>()
    val extras = mutableStateListOf<SplitExtra>()
    val shares = mutableStateListOf<Share>()
    var totalPaise by mutableStateOf<Long?>(null)
    var merchant by mutableStateOf("")
    var category by mutableStateOf<String?>(null)
    var bill by mutableStateOf<ByteArray?>(null)
    var billPreview by mutableStateOf<Bitmap?>(null)
    var notice by mutableStateOf<String?>(null)
    var heard by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
    var recording by mutableStateOf(false)
    var level by mutableStateOf(0f)
    /** Set once there is something to show below the input card. */
    var hasResult by mutableStateOf(false)

    /** The saved history row for this split, so pressing Done twice doesn't save it twice. */
    private var historyId: Long? = null
    private var recorder: WavRecorder? = null
    private var job: Job? = null

    val result: SplitResult get() = SplitMath.compute(people.toList(), items.toList(), extras.toList(), totalPaise, shares.toList())

    fun reset() {
        job?.cancel(); recorder?.stop()
        text = ""; people.clear(); people += ME; items.clear(); extras.clear(); shares.clear()
        totalPaise = null; merchant = ""; category = null; bill = null; billPreview = null
        notice = null; heard = null; busy = false; recording = false; hasResult = false
        historyId = null
    }

    // ------------------------------------------------------------ people

    fun addPerson(name: String) {
        val n = name.trim()
        if (n.isNotBlank() && people.none { it.equals(n, true) }) people += n
    }

    fun removePerson(name: String) {
        if (name == ME && people.size == 1) return
        people.remove(name)
        items.replaceAll { it.copy(units = it.units - name).let { i -> if (i.unitPaise != null) i.withUnitPrice(i.unitPaise) else i } }
        shares.removeAll { it.person == name }
    }

    fun saveToList(name: String) = viewModelScope.launch {
        if (app.db.people().people().none { it.name.equals(name, true) }) app.db.people().upsert(Person(name = name))
    }

    /** Ticks [person] on or off an item. An item nobody is ticked on is shared by everyone. */
    fun toggle(itemIndex: Int, person: String) {
        val it = items[itemIndex]
        val current = it.sharedBy.ifEmpty { people.toSet() }
        val next = if (person in current) current - person else current + person
        items[itemIndex] = it.copy(units = if (next == people.toSet() || next.isEmpty()) emptyMap() else next.associateWith { 1.0 })
    }

    /** Changes [person]'s quantity on an item by [delta] (steps of 0.5). */
    fun step(itemIndex: Int, person: String, delta: Double) {
        val it = items[itemIndex]
        val base = if (it.units.isEmpty()) people.associateWith { 1.0 } else it.units
        val now = base[person] ?: 0.0
        items[itemIndex] = it.copy(units = base).withUnits(person, now + delta)
    }

    fun setQty(itemIndex: Int, person: String, qty: Double) {
        val it = items[itemIndex]
        val base = if (it.units.isEmpty()) people.associateWith { 1.0 } else it.units
        items[itemIndex] = it.copy(units = base).withUnits(person, qty)
    }

    /** Switches an item between ticking people and counting what each had. */
    fun setByQuantity(itemIndex: Int, on: Boolean) {
        val it = items[itemIndex]
        items[itemIndex] = if (on) it.copy(byQuantity = true, units = it.units.ifEmpty { people.associateWith { 1.0 } })
        else it.copy(byQuantity = false, unitPaise = null, units = it.sharedBy.let { s -> if (s.isEmpty() || s == people.toSet()) emptyMap() else s.associateWith { 1.0 } })
    }

    // ------------------------------------------------------------ input

    fun setBill(uri: Uri) = viewModelScope.launch {
        val jpeg = withContext(Dispatchers.IO) { runCatching { shrink(uri) }.getOrNull() }
        if (jpeg == null) { notice = "Couldn't open that picture"; return@launch }
        bill = jpeg
        billPreview = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
    }

    fun clearBill() { bill = null; billPreview = null }

    fun startRecording() {
        if (recording || busy) return
        val file = File(app.context.cacheDir, "split_clip.wav")
        val rec = WavRecorder().also { recorder = it }
        recording = true
        job = viewModelScope.launch {
            val end = rec.record(file) { level = it }
            recorder = null; recording = false; level = 0f
            if (end == WavRecorder.End.NO_SPEECH) { notice = "Didn't hear anything. Try again or type it."; file.delete(); return@launch }
            work(file)
        }
    }

    fun stopRecording() { recorder?.stop() }

    fun cancelRecording() { job?.cancel(); recorder?.stop(); recording = false; level = 0f }

    /** Reads whatever was given (text, voice, bill) with Gemini, or on the phone when Gemini isn't available. */
    fun work(wav: File? = null) {
        if (busy) return
        job = viewModelScope.launch {
            busy = true
            try { understand(wav) } finally { busy = false; wav?.delete() }
        }
    }

    private suspend fun understand(wav: File?) {
        notice = null; heard = null
        val everyone = app.db.people().people()
        val known = everyone.map { it.name }
        val members = app.db.people().members()
        val groupNames = app.db.people().groups().associate { g ->
            g.name to members.filter { it.groupId == g.id }.mapNotNull { m -> everyone.firstOrNull { it.id == m.personId }?.name }
        }
        val cats = app.db.categories().all().map { it.name }
        val typed = text.trim().ifBlank { null }
        val alreadyIn = people.filter { it != ME }
        val prompt = listOfNotNull(typed, alreadyIn.takeIf { it.isNotEmpty() }?.let { "People already added: ${it.joinToString(", ")}" }).joinToString("\n").ifBlank { null }

        val client = app.gemini()
        val reason = if (client == null) "No Gemini key set" else if (!app.online()) "You're offline" else {
            try {
                val ai = client.parseSplit(prompt, wav, bill, known, groupNames, cats)
                val (g, s) = LocalSplitParser.fromAi(ai, known)
                apply(g, s)
                category = ai.category
                heard = ai.transcript.ifBlank { null }
                return
            } catch (e: Exception) {
                e.message ?: "Gemini failed"
            }
        }
        // Offline: the phone's own readers, then simple rules.
        val parts = mutableListOf<SplitGuess>()
        if (bill != null) {
            val billText = runCatching { readBill(bill!!) }.getOrNull()
            if (billText.isNullOrBlank()) notice = "$reason, and the phone couldn't read the bill. Add the items by hand."
            else { parts += LocalSplitParser.parseBill(billText, known); heard = billText.lines().take(12).joinToString(" · ") }
        }
        var said = typed
        if (wav != null) {
            val t = OnDeviceTranscriber.transcribeFile(app.context, wav, app.settings.current().offlineLanguage)
            if (t == null && typed == null && bill == null) { notice = "$reason, and the phone couldn't turn the clip into text. Type it instead."; hasResult = true; return }
            if (t != null) { said = listOfNotNull(typed, t).joinToString(", "); heard = t; text = said }
        }
        if (said != null) parts += LocalSplitParser.parseText(said, known)
        if (parts.isEmpty()) { notice = "$reason. Type what to split, record it, or add a bill."; return }
        val merged = SplitGuess(
            people = parts.flatMap { it.people }.distinct(),
            items = parts.flatMap { it.items },
            extras = parts.flatMap { it.extras },
            totalPaise = parts.firstNotNullOfOrNull { it.totalPaise },
            merchant = parts.firstNotNullOfOrNull { it.merchant },
        )
        apply(merged, emptyList())
        if (notice == null) notice = "$reason. Offline guess: check the items and people."
    }

    private fun apply(g: SplitGuess, s: List<Share>) {
        g.people.forEach { addPerson(it) }
        items.clear(); items += g.items
        extras.clear(); extras += g.extras
        shares.clear(); shares += s
        totalPaise = g.totalPaise ?: totalPaise
        g.merchant?.let { merchant = it }
        hasResult = true
    }

    // ------------------------------------------------------------ closing

    /** Your share as an expense to confirm, or null when you aren't part of it. */
    suspend fun myShareDraft(): Draft? {
        val mine = result.perPerson[ME] ?: return null
        if (mine <= 0) return null
        val cats = app.db.categories().all()
        val guess = category ?: CategoryKeywords.match(LocalVoiceParser.tokenize(merchant + " " + items.joinToString(" ") { it.name }), cats.map { it.name })
        val cat = cats.firstOrNull { it.name.equals(guess, true) } ?: app.others(cats)
        val others = people.filter { it != ME }
        // The bill photo comes along as the expense's photo.
        val photo = bill?.let { jpeg ->
            withContext(Dispatchers.IO) { runCatching { File(app.photoDir(), "photo_${System.currentTimeMillis()}.jpg").apply { writeBytes(jpeg) }.path }.getOrNull() }
        }
        return app.withDefaultAccount(Draft(
            photoPath = photo,
            amountPaise = mine,
            payee = merchant.ifBlank { items.firstOrNull()?.name.orEmpty() },
            note = if (others.isEmpty()) "" else "Split ${people.size} ways with ${others.joinToString(", ")}",
            categoryId = cat?.id, source = Source.MANUAL,
            rawText = heard ?: text,
        ))
    }

    suspend fun save(d: Draft) { app.save(d) }

    /** Saves the split to Past splits, only when "Keep split history" is on. */
    /** The split as a message for WhatsApp. */
    fun shareText(): String {
        val r = result
        return ShareText.split(
            merchant.ifBlank { items.firstOrNull()?.name ?: "Split ${people.size} ways" }, java.time.LocalDate.now(),
            items.toList(), extras.toList(), r.computedTotal, r.perPerson,
        )
    }

    suspend fun saveHistory() {
        if (!app.settings.current().keepSplitHistory) return
        val r = result
        val shares = r.perPerson.filter { it.value != 0L }.map { dev.sandeep.kanakku.data.SplitShare(it.key, it.value) }
        if (shares.isEmpty()) return
        val rec = dev.sandeep.kanakku.data.SplitRecord(
            id = historyId ?: 0, timestamp = System.currentTimeMillis(),
            title = merchant.ifBlank { items.firstOrNull()?.name ?: "Split ${people.size} ways" },
            totalPaise = r.computedTotal, sharesJson = SplitHistory.encode(shares),
        )
        val id = app.db.splits().upsert(rec)
        if (historyId == null) historyId = id
    }

    // ------------------------------------------------------------ images

    private fun shrink(uri: Uri): ByteArray = dev.sandeep.kanakku.util.Images.shrink(app.context, uri)

    /** The phone's own text reader (ML Kit, on-device). Lines top to bottom. */
    private suspend fun readBill(jpeg: ByteArray): String {
        val bmp = BitmapFactory.decodeByteArray(jpeg, 0, jpeg.size)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        try {
            val result = suspendCancellableCoroutine { cont ->
                recognizer.process(InputImage.fromBitmap(bmp, 0))
                    .addOnSuccessListener { cont.resume(it) }
                    .addOnFailureListener { cont.resumeWithException(it) }
            }
            // Rebuild rows: ML Kit often reads the item column and the price column as separate blocks,
            // so join lines whose vertical centres line up.
            val lines = result.textBlocks.flatMap { it.lines }.filter { it.boundingBox != null }
            val rows = mutableListOf<MutableList<com.google.mlkit.vision.text.Text.Line>>()
            for (l in lines.sortedBy { it.boundingBox!!.centerY() }) {
                val row = rows.lastOrNull()
                val h = l.boundingBox!!.height()
                if (row != null && kotlin.math.abs(row.first().boundingBox!!.centerY() - l.boundingBox!!.centerY()) < h * 0.6) row += l else rows += mutableListOf(l)
            }
            return rows.joinToString("\n") { r -> r.sortedBy { it.boundingBox!!.left }.joinToString(" ") { it.text } }
        } finally {
            recognizer.close()
        }
    }

    override fun onCleared() { recorder?.stop() }
}
