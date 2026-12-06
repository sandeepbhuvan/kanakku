package dev.sandeep.kanakku.voice

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import dev.sandeep.kanakku.Draft
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.Source
import dev.sandeep.kanakku.ui.ExpenseEditor
import dev.sandeep.kanakku.ui.KCard
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.ui.theme.KanakkuTheme
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.widget.Widgets
import dev.sandeep.kanakku.work.Jobs
import kotlinx.coroutines.launch
import java.io.File

/** Opened by the widget or the mic button: record → understand → confirm → save. */
class VoiceCaptureActivity : ComponentActivity() {

    private sealed interface Phase {
        data object Starting : Phase
        data object Recording : Phase
        data object Listening : Phase
        data object Understanding : Phase
        data class Confirm(val draft: Draft) : Phase
    }

    private var phase by mutableStateOf<Phase>(Phase.Starting)
    private var level by mutableFloatStateOf(0f)
    private var recorder: WavRecorder? = null
    private var clip: File? = null
    private var saved = false
    private var work: kotlinx.coroutines.Job? = null

    /** Stops recording or understanding, throws the clip away, saves nothing. */
    private fun cancel() {
        work?.cancel()
        recorder?.stop()
        clip?.delete()
        finish()
    }

    private var askingPermission = false

    private val askMic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        askingPermission = false
        if (ok) start() else { Toast.makeText(this, "Kanakku needs the microphone to record expenses", Toast.LENGTH_LONG).show(); finish() }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            val s by app.settings.flow.collectAsState(null)
            KanakkuTheme(s?.theme ?: dev.sandeep.kanakku.data.ThemeMode.SYSTEM) { Screen() }
        }
        app.scope.launch { app.catchUp() }
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) start()
        else { askingPermission = true; askMic.launch(Manifest.permission.RECORD_AUDIO) }
    }

    /** Leaving for another app without saving throws the draft away, so the next mic tap starts fresh. */
    override fun onStop() {
        super.onStop()
        if (!saved && !askingPermission && !isChangingConfigurations && !isFinishing) cancel()
    }

    /** A new mic tap while an old sheet is still around: drop the old one and record again. */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        if (askingPermission || saved) return
        restart()
    }

    /** Throws away the current clip and draft and records from scratch (Gemini first, as always). */
    private fun restart() {
        work?.cancel(); recorder?.stop(); clip?.delete(); clip = null
        (phase as? Phase.Confirm)?.draft?.clipPath?.let { File(it).delete() }
        phase = Phase.Starting
        start()
    }

    private fun start() { work = lifecycleScope.launch { record() } }

    private suspend fun record() {
        val aiReady = app.settings.current().hasApiKey && app.online()
        if (!aiReady && Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) { listenLive(); return }
        val file = app.clipFile().also { clip = it }
        val rec = WavRecorder().also { recorder = it }
        phase = Phase.Recording
        val end = rec.record(file) { level = it }
        recorder = null
        if (end == WavRecorder.End.NO_SPEECH) {
            file.delete()
            phase = Phase.Confirm(app.withDefaultAccount(Draft(source = Source.VOICE_OFFLINE, notice = "Didn't hear anything. Fill it in, or tap Record again.")))
            return
        }
        if (isFinishing) return
        phase = Phase.Understanding
        phase = Phase.Confirm(app.processClip(file))
    }

    private suspend fun listenLive() {
        phase = Phase.Listening
        val lang = app.settings.current().offlineLanguage
        val text = OnDeviceTranscriber.listenLive(this, lang)
        phase = if (text == null) Phase.Confirm(app.withDefaultAccount(Draft(source = Source.VOICE_OFFLINE, notice = "The phone's speech recognizer didn't catch that. Fill it in by hand.")))
        else Phase.Confirm(app.fromTranscript(text).copy(notice = "Offline guess from: “$text”", clipPath = (phase as? Phase.Confirm)?.draft?.clipPath))
    }

    private fun save(d: Draft) = lifecycleScope.launch {
        val s = app.settings.current()
        val keepClip = d.source == Source.VOICE_OFFLINE && d.clipPath != null && s.improveLater && s.hasApiKey
        val toSave = if (keepClip) d else d.copy(clipPath = null)
        if (!keepClip) d.clipPath?.let { File(it).delete() }
        app.save(toSave)
        saved = true
        if (keepClip) Jobs.improveSoon(this@VoiceCaptureActivity)
        Widgets.refresh(this@VoiceCaptureActivity)
        val cat = d.categoryId?.let { id -> app.db.categories().all().firstOrNull { it.id == id }?.name }
        Toast.makeText(this@VoiceCaptureActivity, "Saved ${Money.format(d.amountPaise ?: 0)}${cat?.let { " · $it" } ?: ""}", Toast.LENGTH_SHORT).show()
        finish()
    }

    override fun onDestroy() {
        recorder?.stop()
        if (!saved && isFinishing) clip?.delete()
        super.onDestroy()
    }

    @Composable
    private fun Screen() {
        val scope = rememberCoroutineScope()
        Box(
            Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f))
                .clickable(remember { MutableInteractionSource() }, null) { if (phase !is Phase.Confirm) cancel() },
            contentAlignment = Alignment.BottomCenter,
        ) {
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp))
                    .background(if (phase is Phase.Confirm) K.surface else K.lavender)
                    .clickable(remember { MutableInteractionSource() }, null) {}
                    .navigationBarsPadding().imePadding().padding(20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (val p = phase) {
                    Phase.Starting -> Text("Getting the mic ready…", color = K.ink)
                    Phase.Recording -> Recording()
                    Phase.Listening -> {
                        Text("Listening (offline)…", style = MaterialTheme.typography.titleMedium, color = K.lavenderStrong)
                        Text("Say where, how much and when.", color = K.ink)
                        CircularProgressIndicator(color = K.lavenderStrong)
                    }
                    Phase.Understanding -> {
                        Text("Understanding…", style = MaterialTheme.typography.titleMedium, color = K.lavenderStrong)
                        CircularProgressIndicator(color = K.lavenderStrong)
                    }
                    is Phase.Confirm -> Confirm(p.draft, onRecordAgain = { restart() })
                }
                if (phase !is Phase.Confirm) {
                    Button(
                        onClick = { cancel() },
                        colors = ButtonDefaults.buttonColors(containerColor = K.surface, contentColor = K.ink),
                        border = androidx.compose.foundation.BorderStroke(1.dp, K.outline),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) {
                        Icon(Icons.Rounded.Close, null, Modifier.size(18.dp))
                        Text("  Cancel")
                    }
                }
            }
        }
    }

    @Composable
    private fun Recording() {
        val scale by animateFloatAsState(1f + level * 0.6f, label = "level")
        Text("Say what you spent", style = MaterialTheme.typography.titleMedium, color = K.lavenderStrong)
        Text("“Lunch 450 yesterday 2pm” · “auto 80 kal shaam” · “chaya 20 innale”", style = MaterialTheme.typography.bodyMedium, color = K.ink)
        Box(Modifier.size(140.dp), contentAlignment = Alignment.Center) {
            Box(Modifier.size(88.dp).scale(scale).clip(CircleShape).background(K.lavenderStrong.copy(alpha = 0.25f)))
            Box(Modifier.size(80.dp).clip(CircleShape).background(K.mintStrong).clickable { recorder?.stop() }, contentAlignment = Alignment.Center) {
                Icon(Icons.Rounded.Check, "Done, use this recording", tint = K.onMintStrong, modifier = Modifier.size(36.dp))
            }
        }
        Text("Take your time. Tap ✓ when you're done.", style = MaterialTheme.typography.bodySmall, color = K.ink)
    }

    @Composable
    private fun Confirm(initial: Draft, onRecordAgain: () -> Unit) {
        val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
        val accounts by remember { app.db.accounts().observeAll() }.collectAsState(emptyList())
        var d by remember(initial) { mutableStateOf(initial) }
        var tried by remember { mutableStateOf(false) }
        Column(Modifier.heightIn(max = 640.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Check and save", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
                if (d.source == Source.VOICE_OFFLINE) dev.sandeep.kanakku.ui.Pill("Offline guess", K.butter, K.butterStrong)
            }
            d.notice?.let { KCard(color = K.surfaceSunk) { Text(it, style = MaterialTheme.typography.bodyMedium, color = K.ink) } }
            if (d.source == Source.VOICE_AI && d.rawText.isNotBlank()) Text("“${d.rawText}”", color = K.inkMuted, style = MaterialTheme.typography.bodyMedium)
            ExpenseEditor(d, categories, accounts, { d = it }, highlightMissing = true)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { cancel() }) { Text("Cancel") }
                OutlinedButton(onClick = onRecordAgain) {
                    Icon(Icons.Rounded.Mic, null, Modifier.size(18.dp)); Text(" Record again")
                }
                Box(Modifier.weight(1f))
                Button(onClick = { tried = true; if (d.amountPaise != null && d.categoryId != null) save(d) }) { Text("Save") }
            }
            if (tried && d.amountPaise == null) Text("Add an amount first.", color = K.negative)
            else if (tried && d.categoryId == null) Text("Pick a category.", color = K.negative)
        }
    }
}
