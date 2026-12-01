package dev.sandeep.kanakku.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.ai.AiError
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.AppSettings
import dev.sandeep.kanakku.data.Expense
import dev.sandeep.kanakku.data.Source
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.sms.SmsParser
import dev.sandeep.kanakku.ui.theme.Amount
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.util.Time
import dev.sandeep.kanakku.voice.CategoryKeywords
import dev.sandeep.kanakku.voice.LocalVoiceParser
import dev.sandeep.kanakku.widget.Widgets
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

private data class SmsRow(val p: SmsParser.Parsed, var selected: Boolean, val duplicate: Boolean, val viaAi: Boolean = false)

/** Paste or share bank SMS in; review; import. Nothing reads the SMS inbox. */
@Composable
fun SmsImportScreen(sharedText: String?, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    val settings by app.settings.flow.collectAsState(AppSettings())
    var input by remember { mutableStateOf(sharedText.orEmpty()) }
    val rows = remember { mutableStateListOf<SmsRow>() }
    val unread = remember { mutableStateListOf<String>() }
    var busy by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }

    fun read() = scope.launch {
        val existing = app.db.expenses().dedupeKeys().toSet()
        val msgs = SmsParser.split(input)
        val parsed = msgs.map { SmsParser.parse(it) }
        rows.clear(); unread.clear()
        val seen = mutableSetOf<String>()
        parsed.filter { it.ok }.forEach { p ->
            val key = p.dedupeKey()
            val dup = key != null && (key in existing || !seen.add(key))
            rows += SmsRow(p, selected = !dup, duplicate = dup)
        }
        unread += parsed.filter { !it.ok && !it.skipped }.map { it.raw }
        val skipped = parsed.count { it.skipped }
        note = "Found ${rows.size} transactions" +
            (if (skipped > 0) ", skipped $skipped (OTPs, offers, reminders)" else "") +
            (if (unread.isNotEmpty()) ", couldn't read ${unread.size}" else "") + "."
    }

    LaunchedEffect(sharedText) { if (!sharedText.isNullOrBlank()) read() }

    Scaffold(containerColor = K.background, topBar = { KTopBar("Import bank SMS", onBack = onBack) }) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).background(K.background),
            contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                KCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Read this month's SMS automatically", style = MaterialTheme.typography.titleSmall, color = K.inkMuted)
                            Text("Coming in a future update", style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                        }
                        Button(onClick = {}, enabled = false) { Text("Read inbox") }
                    }
                }
            }
            item {
                KCard(color = K.peach) {
                    Text("For now: share or paste", style = MaterialTheme.typography.titleSmall)
                    Text("Open your Messages app, long-press this month's bank messages to select them, tap Share and pick Kanakku. Or copy them and paste below. Kanakku never reads your inbox.",
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
            item {
                OutlinedTextField(input, { input = it }, label = { Text("Bank messages") }, minLines = 4,
                    modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp))
            }
            item {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString()?.let { input = if (input.isBlank()) it else input + "\n\n" + it }
                    }) { Text("Paste") }
                    Button(enabled = input.isNotBlank(), onClick = { read() }) { Text("Read messages") }
                }
            }
            note?.let { item { Text(it, color = K.inkMuted) } }
            if (unread.isNotEmpty() && settings.aiForSms && settings.hasApiKey) item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = !busy, onClick = {
                        busy = true
                        scope.launch {
                            try {
                                val client = app.gemini() ?: throw AiError.NoKey()
                                val existing = app.db.expenses().dedupeKeys().toSet()
                                val msgs = unread.toList()
                                val found = msgs.chunked(25).flatMap { chunk ->
                                    client.parseSms(chunk, LocalDateTime.now()).mapNotNull { item ->
                                        val raw = chunk.getOrNull(item.index) ?: return@mapNotNull null
                                        if (!item.isTransaction || item.amount == null) return@mapNotNull null
                                        SmsParser.Parsed(raw, ok = true, amountPaise = Money.toPaise(item.amount),
                                            type = if (item.type == "CREDIT") TxType.CREDIT else TxType.DEBIT, payee = item.payee.orEmpty(),
                                            last4 = item.last4, date = item.date?.let { runCatching { LocalDate.parse(it) }.getOrNull() },
                                            time = item.time?.let { runCatching { LocalTime.parse(it) }.getOrNull() })
                                    }
                                }
                                found.forEach { p -> val dup = p.dedupeKey() in existing; rows += SmsRow(p, !dup, dup, viaAi = true) }
                                unread.clear()
                                note = "Gemini read ${found.size} more."
                            } catch (e: Exception) { note = "Gemini couldn't help: ${e.message}" }
                            busy = false
                        }
                    }) { Text("Read ${unread.size} more with Gemini") }
                    if (busy) CircularProgressIndicator()
                }
            }
            itemsIndexed(rows) { i, r ->
                KCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(r.selected, { rows[i] = r.copy(selected = it) })
                        Column(Modifier.weight(1f)) {
                            Text(r.p.payee.ifBlank { r.p.bank ?: "Bank transaction" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(listOfNotNull(
                                r.p.date?.format(DateTimeFormatter.ofPattern("d MMM")) ?: "date not in SMS: today",
                                r.p.time?.format(DateTimeFormatter.ofPattern("h:mm a")),
                                r.p.last4?.let { "··$it" },
                                if (r.duplicate) "already imported" else null,
                                if (r.viaAi) "read by Gemini" else null,
                            ).joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = if (r.duplicate) K.peachStrong else K.inkMuted)
                        }
                        Text(if (r.p.type == TxType.CREDIT) Money.format(r.p.amountPaise ?: 0, true) else Money.format(r.p.amountPaise ?: 0),
                            style = Amount.row, color = if (r.p.type == TxType.CREDIT) K.positive else K.ink)
                    }
                }
            }
            if (rows.isNotEmpty()) item {
                val n = rows.count { it.selected }
                Button(enabled = n > 0, modifier = Modifier.fillMaxWidth(), onClick = {
                    scope.launch {
                        val cats = app.db.categories().all()
                        val accs = app.db.accounts().all()
                        val list = rows.filter { it.selected }.map { r ->
                            val p = r.p
                            val acc = accs.firstOrNull { p.last4 != null && it.last4 == p.last4 } ?: accs.firstOrNull { p.bank != null && it.bankName == p.bank }
                            val catName = if (p.type == TxType.CREDIT) "Income" else CategoryKeywords.match(LocalVoiceParser.tokenize(p.payee))
                            val learned = p.payee.takeIf { it.isNotBlank() }?.let { app.db.expenses().lastCategoryFor(it) }
                            val dt = LocalDateTime.of(p.date ?: LocalDate.now(), p.time ?: LocalTime.NOON)
                            Expense(amountPaise = p.amountPaise ?: 0, type = p.type, payee = p.payee,
                                categoryId = learned ?: cats.firstOrNull { it.name == catName }?.id ?: cats.firstOrNull { it.name == "Others" }?.id,
                                accountId = acc?.id, timestamp = Time.millis(dt), source = Source.SMS, rawText = p.raw, dedupeKey = p.dedupeKey())
                        }
                        app.db.expenses().insertAll(list)
                        app.settings.setSmsImportDone()
                        Widgets.refresh(ctx)
                        note = "Imported ${list.size}. Edit any of them from the Expenses tab."
                        rows.clear()
                    }
                }) { Text("Import $n") }
            }
            if (rows.isEmpty() && settings.smsImportDone) item {
                TextButton(onClick = onBack) { Text("Done") }
            }
        }
    }
}
