package dev.sandeep.kanakku

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import dev.sandeep.kanakku.ai.AiError
import dev.sandeep.kanakku.ai.DateResolver
import dev.sandeep.kanakku.ai.GeminiClient
import dev.sandeep.kanakku.ai.ParsedExpense
import dev.sandeep.kanakku.ai.PromptContext
import dev.sandeep.kanakku.data.Account
import dev.sandeep.kanakku.data.Banks
import dev.sandeep.kanakku.data.Category
import dev.sandeep.kanakku.data.Expense
import dev.sandeep.kanakku.data.KanakkuDb
import dev.sandeep.kanakku.data.Settings
import dev.sandeep.kanakku.data.Source
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.util.Time
import dev.sandeep.kanakku.voice.LocalVoiceParser
import dev.sandeep.kanakku.voice.OnDeviceTranscriber
import dev.sandeep.kanakku.work.Jobs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import androidx.room.withTransaction
import java.io.File
import java.time.LocalDateTime

class KanakkuApp : Application() {
    val container by lazy { AppContainer(this) }
    override fun onCreate() {
        super.onCreate()
        Jobs.createChannels(this)
        // Amounts everywhere (screens, widgets, exports) follow the currency chosen in Settings.
        container.scope.launch { container.settings.flow.collect { Money.currency = dev.sandeep.kanakku.util.Currencies.of(it.currency) } }
        container.scope.launch {
            container.db.seedIfEmpty()
            // A failed merge is retried next launch rather than crashing this one.
            if (!container.settings.travelMerged() && runCatching { container.mergeTravel() }.isSuccess) container.settings.setTravelMerged()
            container.catchUp()
            dev.sandeep.kanakku.widget.Widgets.updateAllNow(this@KanakkuApp)
        }
        Jobs.schedule(this)
    }
}

val Context.app: AppContainer get() = (applicationContext as KanakkuApp).container

/** "paid for petrol" → "Paid for petrol". Leaves VPAs like "swiggy@icici" alone. */
fun String.capFirst(): String = if ('@' in this) this else replaceFirstChar { it.titlecase() }

/** What the confirm sheet / editor works on before it becomes an [Expense]. */
data class Draft(
    val id: Long = 0,
    val amountPaise: Long? = null,
    val type: TxType = TxType.DEBIT,
    val payee: String = "",
    val note: String = "",
    val categoryId: Long? = null,
    val accountId: Long? = null,
    val dateTime: LocalDateTime = LocalDateTime.now().withSecond(0).withNano(0),
    val source: Source = Source.MANUAL,
    val rawText: String = "",
    val clipPath: String? = null,
    val inFuture: Boolean = false,
    /** Shown above the form: why this is an offline guess, what went wrong. */
    val notice: String? = null,
    val aiSuggestion: String? = null,
    val dedupeKey: String? = null,
    val photoPath: String? = null,
    /** Set when the amount was paid in another currency; the note gets "$20 at ₹93.08" on save. */
    val foreign: dev.sandeep.kanakku.util.Foreign? = null,
) {
    private fun fullNote(): String {
        val extra = foreign?.noteText()
        return if (extra == null || note.contains(extra)) note.trim() else listOf(note.trim(), extra).filter { it.isNotBlank() }.joinToString(" · ")
    }

    fun toExpense(): Expense = Expense(
        id = id, amountPaise = amountPaise ?: 0, type = type, payee = payee.trim().capFirst(), note = fullNote().capFirst(),
        categoryId = categoryId, accountId = accountId, timestamp = Time.millis(dateTime), source = source,
        rawText = rawText, clipPath = clipPath, aiSuggestion = aiSuggestion, dedupeKey = dedupeKey, photoPath = photoPath,
    )

    companion object {
        fun from(e: Expense) = Draft(
            id = e.id, amountPaise = e.amountPaise, type = e.type, payee = e.payee, note = e.note,
            categoryId = e.categoryId, accountId = e.accountId, dateTime = Time.dateTime(e.timestamp), source = e.source,
            rawText = e.rawText, clipPath = e.clipPath, aiSuggestion = e.aiSuggestion, dedupeKey = e.dedupeKey,
            photoPath = e.photoPath,
        )
    }
}

/** Picks one of your own categories: the named one, else "Others", else none (then you must pick). */
object CategoryPick {
    fun others(cats: List<Category>): Category? = cats.firstOrNull { it.name.equals("Others", true) }
    fun resolve(name: String?, cats: List<Category>): Category? =
        name?.trim()?.takeIf { it.isNotEmpty() }?.let { n ->
            cats.firstOrNull { it.name.equals(n, true) }
                // Travel was folded into Transport: old suggestions and files still say Travel.
                ?: if (n.equals("Travel", true)) cats.firstOrNull { it.name.equals("Transport", true) } else null
        } ?: others(cats)
}

class AppContainer(val context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = KanakkuDb.get(context)
    val settings = Settings(context)

    fun online(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }

    suspend fun gemini(): GeminiClient? {
        val key = settings.apiKey() ?: return null
        val model = settings.current().model.ifBlank { return null }
        return GeminiClient(key, model)
    }

    /** Recurring items due and old clips: runs on app open, widget tap and from WorkManager. */
    suspend fun catchUp() {
        Jobs.runRecurring(this)
        runCatching { dev.sandeep.kanakku.work.Alerts.checkBudgets(this) }
        Jobs.cleanupClips(this)
        db.expenses().capitaliseText()
        refreshDefaultModel()
    }

    /** Keeps the automatic model pick current (e.g. moves to a "hydrogen" model once the key has one). */
    private suspend fun refreshDefaultModel() {
        if (settings.modelIsManual() || !online()) return
        val key = settings.apiKey() ?: return
        val best = runCatching { GeminiClient.pickDefault(GeminiClient(key, "").listModels()) }.getOrNull() ?: return
        if (best != settings.current().model) settings.setModel(best)
    }

    fun clipFile(): File = File(context.filesDir, "clips").apply { mkdirs() }.let { File(it, "clip_${System.currentTimeMillis()}.wav") }

    // ------------------------------------------------------------ voice → draft

    suspend fun promptContext(): Triple<PromptContext, List<Category>, List<Account>> {
        val cats = db.categories().all()
        val accs = db.accounts().all()
        val builtIn = dev.sandeep.kanakku.data.DefaultCategories.names
        val words = accs.zip(aliases(accs)).associate { (a, al) ->
            a.displayName() to (al.aliases + listOfNotNull(a.last4?.let { "card ending $it" })).distinct()
        }
        val payees = runCatching { dev.sandeep.kanakku.data.PayeeMemory.promptLines(payeeInfos(), cats, accs) }.getOrDefault(emptyList())
        return Triple(PromptContext(LocalDateTime.now(), cats.map { it.name }, accs.map { it.displayName() },
            dev.sandeep.kanakku.util.Languages.names(settings.current().languages), settings.current().currency,
            accountWords = words, customCategories = cats.map { it.name }.filter { n -> builtIn.none { it.equals(n, true) } },
            payees = payees), cats, accs)
    }

    suspend fun payeeInfos(): List<dev.sandeep.kanakku.data.PayeeInfo> =
        dev.sandeep.kanakku.data.PayeeMemory.summarise(db.expenses().payeeStats(), db.payees().all())

    /**
     * Applies what Kanakku remembers about the payee: your rule's category (unless [heard] names a category),
     * else a learned one in place of Others; the payee's usual account when none was said; your spelling.
     */
    suspend fun withPayeeMemory(d: Draft, heard: String, cats: List<Category>): Draft {
        if (d.payee.isBlank()) return d
        val key = dev.sandeep.kanakku.data.PayeeMemory.key(d.payee)
        val info = payeeInfos().firstOrNull { it.key == key } ?: return d
        val named = LocalVoiceParser.namedCategory(heard, cats.map { it.name }) != null
        val a = dev.sandeep.kanakku.data.PayeeMemory.apply(d.categoryId, d.accountId, d.payee, info, named, others(cats)?.id)
        return d.copy(categoryId = a.categoryId, accountId = a.accountId?.takeIf { id -> db.accounts().all().any { it.id == id } } ?: d.accountId,
            payee = a.payee)
    }

    /** Fills in your default account when the entry has none (you didn't say how you paid). */
    suspend fun withDefaultAccount(d: Draft): Draft {
        if (d.accountId != null) return d
        val id = settings.current().defaultAccountId ?: return d
        return if (db.accounts().all().any { it.id == id }) d.copy(accountId = id) else d
    }

    suspend fun newDraft(): Draft = withDefaultAccount(Draft())

    /** Gemini first; on any failure, on-device speech to text and the rule-based parser. */
    suspend fun processClip(wav: File): Draft {
        val (ctx, cats, accs) = promptContext()
        val client = gemini()
        val reason: String = if (client == null) "No Gemini key set" else if (!online()) "You're offline" else {
            try {
                val p = client.parseVoice(wav, ctx)
                val ai = withPayeeMemory(fromAi(p, cats, accs, ctx.now), p.transcript.orEmpty(), cats)
                return withDefaultAccount(convertForeign(ai.copy(source = Source.VOICE_AI, clipPath = null), p.currency)).also { wav.delete() }
            } catch (e: AiError) {
                e.message ?: "Gemini failed"
            } catch (e: Exception) {
                "Gemini failed: ${e.message}"
            }
        }
        val lang = settings.current().offlineLanguage
        val text = OnDeviceTranscriber.transcribeFile(context, wav, lang)
            ?: return withDefaultAccount(Draft(source = Source.VOICE_OFFLINE, clipPath = wav.path,
                notice = "$reason, and the phone couldn't turn the clip into text. Fill it in, or tap Record again."))
        return fromTranscript(text, cats, accs).copy(clipPath = wav.path, notice = "$reason. Offline guess from: “$text”")
    }

    suspend fun fromTranscript(text: String, cats: List<Category>? = null, accs: List<Account>? = null): Draft {
        val categories = cats ?: db.categories().all()
        val accounts = accs ?: db.accounts().all()
        val now = LocalDateTime.now()
        val learned = mutableMapOf<String, String?>()
        // learned lookups need the DB; prefetch for the words in the transcript
        val r0 = LocalVoiceParser.parse(text, now, categories.map { it.name }, aliases(accounts))
        if (r0.payee.isNotBlank()) learned[r0.payee] = db.expenses().lastCategoryFor(r0.payee)?.let { id -> categories.firstOrNull { it.id == id }?.name }
        val r = LocalVoiceParser.parse(text, now, categories.map { it.name }, aliases(accounts)) { learned[it] }
        val res = DateResolver.resolveLocal(r.date, r.time, now)
        return withDefaultAccount(convertForeign(withPayeeMemory(Draft(
            amountPaise = r.amountPaise, type = r.type, payee = r.payee, note = r.note,
            categoryId = CategoryPick.resolve(r.category, categories)?.id,
            accountId = r.accountId, dateTime = res.dateTime, inFuture = res.inFuture,
            source = Source.VOICE_OFFLINE, rawText = text,
        ), text, categories), dev.sandeep.kanakku.util.Currencies.spoken(text)))
    }

    val rates by lazy { dev.sandeep.kanakku.util.Rates(File(context.filesDir, "rates").apply { mkdirs() }) }

    /**
     * An amount said in another currency ("20 dollars"), converted into yours at today's rate.
     * The note keeps what was said and the rate. With no rate (offline, never fetched), the amount is
     * left for you to fill in.
     */
    suspend fun convertForeign(d: Draft, foreign: String?): Draft {
        val home = settings.current().currency
        val said = d.amountPaise
        if (foreign.isNullOrBlank() || foreign.equals(home, true) || said == null) return d
        val from = dev.sandeep.kanakku.util.Currencies.any(foreign)
        val saidText = Money.format(said, cur = from)
        val q = kotlinx.coroutines.withContext(Dispatchers.IO) { rates.quote(from.code, home) }
            ?: return d.copy(amountPaise = null, foreign = dev.sandeep.kanakku.util.Foreign(from.code, said, null),
                notice = "You said $saidText. There's no exchange rate without internet: type the rate, or the amount in $home.")
        return d.copy(
            amountPaise = dev.sandeep.kanakku.util.Rates.convert(said, q.rate),
            foreign = dev.sandeep.kanakku.util.Foreign(from.code, said, q.rate),
            notice = d.notice ?: if (!q.fresh) "Converted from $saidText with the last rate saved on this phone." else null,
        )
    }

    fun fromAi(p: ParsedExpense, cats: List<Category>, accs: List<Account>, now: LocalDateTime): Draft {
        val res = DateResolver.resolve(p.date, p.time, now)
        return Draft(
            amountPaise = p.amount?.let { Money.toPaise(it) },
            type = if (p.type.equals("CREDIT", true)) TxType.CREDIT else TxType.DEBIT,
            payee = p.payee.orEmpty().capFirst(), note = p.note.orEmpty().capFirst(),
            categoryId = CategoryPick.resolve(p.category, cats)?.id,
            accountId = accs.firstOrNull { it.displayName().equals(p.account, true) }?.id,
            dateTime = res.dateTime, inFuture = res.inFuture, rawText = p.transcript.orEmpty(),
        )
    }

    /**
     * Travel and Transport are one category now: Travel's entries, recurring items, budget and widget chips
     * move to Transport and Travel goes. With no Transport, Travel is just renamed. Runs once, and after a restore.
     */
    suspend fun mergeTravel() {
        val cats = db.categories().all()
        val travel = cats.firstOrNull { it.name.equals("Travel", true) } ?: return
        val transport = cats.firstOrNull { it.name.equals("Transport", true) }
        if (transport == null) { db.categories().upsert(travel.copy(name = "Transport", icon = "transport")); return }
        db.withTransaction {
            db.expenses().moveCategory(travel.id, transport.id)
            db.recurring().moveCategory(travel.id, transport.id)
            db.payees().moveCategory(travel.id, transport.id)
            val budgets = db.budgets().all()
            budgets.firstOrNull { it.categoryId == travel.id }?.let { tb ->
                val pb = budgets.firstOrNull { it.categoryId == transport.id }?.amountPaise ?: 0
                db.budgets().set(transport.id, pb + tb.amountPaise)
                db.budgets().remove(travel.id)
            }
            db.categories().delete(travel)
        }
        val s = settings.current()
        if (s.quickChips.any { it?.categoryId == travel.id })
            settings.setQuickChips(s.quickChips.map { c -> if (c?.categoryId == travel.id) c.copy(categoryId = transport.id) else c })
    }

    /** Pull to refresh: due recurring items and EMIs, entries waiting for Gemini, and the widgets. */
    suspend fun refresh() {
        kotlinx.coroutines.withTimeoutOrNull(5_000) { runCatching { catchUp() } }
        // Gemini corrections run as unique background work, so a slow call never holds the spinner.
        Jobs.improveSoon(context)
        dev.sandeep.kanakku.widget.Widgets.updateAllNow(context)
    }

    /** The fallback when nothing matched: your "Others" category, or null (then you must pick one). */
    fun others(cats: List<Category>): Category? = CategoryPick.others(cats)

    fun photoDir(): File = File(context.filesDir, "photos").apply { mkdirs() }

    fun aliases(accounts: List<Account>) = accounts.map { a ->
        val words = mutableListOf<String>()
        if (a.nickname.isNotBlank()) words += a.nickname
        a.bankName?.let { words += Banks.spokenAliases(it) }
        words += a.mode.label.lowercase()
        when (a.mode) {
            dev.sandeep.kanakku.data.AccountMode.CASH -> words += listOf("cash", "kaash", "കാശ്", "പണം")
            dev.sandeep.kanakku.data.AccountMode.SAVINGS_UPI -> words += listOf("gpay", "google pay", "phonepe", "paytm", "upi")
            dev.sandeep.kanakku.data.AccountMode.CREDIT_CARD -> words += listOf("credit card", "cc")
            dev.sandeep.kanakku.data.AccountMode.DEBIT_CARD -> words += listOf("debit card", "atm card")
            else -> {}
        }
        a.bankName?.let { b -> Banks.spokenAliases(b).forEach { words += "$it ${a.mode.label.lowercase()}" } }
        LocalVoiceParser.AccountAlias(a.id, words.distinct())
    }

    suspend fun save(d: Draft): Long {
        val e = d.toExpense()
        return (if (e.id == 0L) db.expenses().insert(e) else { db.expenses().upsert(e); e.id })
            .also { dev.sandeep.kanakku.work.Alerts.checkSoon(this) }
    }
}
