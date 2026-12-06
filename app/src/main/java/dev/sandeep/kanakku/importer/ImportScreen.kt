package dev.sandeep.kanakku.importer

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.room.withTransaction
import dev.sandeep.kanakku.AppContainer
import dev.sandeep.kanakku.Draft
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.Account
import dev.sandeep.kanakku.data.Backup
import dev.sandeep.kanakku.data.Category
import dev.sandeep.kanakku.data.Source
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.ui.CategoryBadge
import dev.sandeep.kanakku.ui.ExpenseEditor
import dev.sandeep.kanakku.ui.KCard
import dev.sandeep.kanakku.ui.KTopBar
import dev.sandeep.kanakku.ui.VSpace
import dev.sandeep.kanakku.ui.theme.Amount
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.util.Time
import dev.sandeep.kanakku.voice.CategoryKeywords
import dev.sandeep.kanakku.voice.LocalVoiceParser
import dev.sandeep.kanakku.widget.Widgets
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** What to do with a day that already has entries on the phone. */
enum class DayChoice(val label: String) { REPLACE("Replace day"), KEEP_BOTH("Keep both"), SKIP("Skip file's") }

private data class Row(val d: Draft, val selected: Boolean, val duplicate: Boolean, val touched: Boolean = false)

private sealed interface Step {
    data object Pick : Step
    data object Reading : Step
    data class Map(val name: String, val header: List<String>, val data: Table) : Step
    data object Review : Step
    data object Conflicts : Step
}

@Composable
fun ImportScreen(onBack: () -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val accounts by remember { app.db.accounts().observeAll() }.collectAsState(emptyList())
    var step by remember { mutableStateOf<Step>(Step.Pick) }
    var error by remember { mutableStateOf<String?>(null) }
    var done by remember { mutableStateOf<String?>(null) }
    val rows = remember { mutableStateListOf<Row>() }
    val phoneCount = remember { mutableStateMapOf<LocalDate, Int>() }
    val choices = remember { mutableStateMapOf<LocalDate, DayChoice>() }

    suspend fun review(found: List<ImportRow>) {
        val drafts = resolve(app, found)
        val days = drafts.map { it.dateTime.toLocalDate() }
        phoneCount.clear(); rows.clear(); choices.clear()
        if (days.isNotEmpty()) {
            val (from, _) = Time.dayRange(days.min())
            val (_, to) = Time.dayRange(days.max())
            val onPhone = app.db.expenses().betweenOnce(from, to)
            onPhone.groupingBy { Time.dateTime(it.timestamp).toLocalDate() }.eachCount().forEach { (d, n) -> phoneCount[d] = n }
            val keys = onPhone.map { key(Time.dateTime(it.timestamp).toLocalDate(), it.amountPaise, it.payee) }.toSet()
            drafts.forEach { d ->
                val dup = key(d.dateTime.toLocalDate(), d.amountPaise ?: 0, d.payee) in keys
                rows += Row(d, selected = !dup, duplicate = dup)
            }
        }
        step = Step.Review
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        error = null; done = null
        step = Step.Reading
        scope.launch {
            try {
                val name = displayName(ctx, uri)
                val bytes = withContext(Dispatchers.IO) { ctx.contentResolver.openInputStream(uri)!!.use { it.readCapped(MAX_FILE_BYTES) } }
                when {
                    bytes.size > 4 && bytes[0] == 0xD0.toByte() && bytes[1] == 0xCF.toByte() ->
                        throw IllegalArgumentException("This is an old .xls file. Open it in Excel or Google Sheets and save it as .xlsx or .csv.")
                    bytes.size > 2 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte() -> {
                        val t = withContext(Dispatchers.Default) { Xlsx.read(bytes.inputStream()) }
                        toMap(name, t)?.let { step = it } ?: throw IllegalArgumentException("The sheet is empty")
                    }
                    else -> {
                        val text = bytes.decodeToString().removePrefix("﻿")
                        val trimmed = text.trimStart()
                        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                            if (JsonRows.isKanakkuBackup(text)) review(fromBackup(text))
                            else toMap(name, JsonRows.table(text))?.let { step = it } ?: throw IllegalArgumentException("The JSON has no entries")
                        } else {
                            toMap(name, Csv.parse(text))?.let { step = it } ?: throw IllegalArgumentException("The file is empty")
                        }
                    }
                }
            } catch (e: Exception) {
                error = e.message ?: "Couldn't read that file"
                step = Step.Pick
            }
        }
    }

    Scaffold(containerColor = K.background, topBar = {
        KTopBar("Import from a file", onBack = {
            when (step) {
                Step.Conflicts -> step = Step.Review
                else -> onBack()
            }
        })
    }) { pad ->
        when (val s = step) {
            Step.Pick, Step.Reading -> Column(Modifier.fillMaxSize().padding(pad).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Add entries from an Excel sheet (.xlsx), a CSV file, or JSON, including a Kanakku backup. " +
                    "Nothing on the phone is removed unless you choose to replace a day.", color = K.ink)
                Text("Bank statement downloads and your own expense sheets both work. You'll check the columns and every entry before anything is saved.",
                    color = K.inkMuted, style = MaterialTheme.typography.bodySmall)
                if (step == Step.Reading) CircularProgressIndicator(color = K.mintStrong)
                else Button(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Choose a file") }
                error?.let { Text(it, color = K.negative) }
                done?.let { KCard(color = K.positiveContainer) { Text(it, color = K.ink) } }
            }
            is Step.Map -> MapStep(s, pad) { map ->
                scope.launch {
                    val start = Columns.findHeader(s.data) + 1
                    review(Columns.rows(s.data.drop(start), map).filter { it.amountPaise != null && it.date != null })
                }
            }
            Step.Review -> ReviewStep(rows, categories, accounts, phoneCount, pad) {
                val conflicts = conflictDays(rows, phoneCount)
                conflicts.forEach { d -> choices.remove(d) }
                if (conflicts.isEmpty()) scope.launch { done = write(app, rows, phoneCount, choices); rows.clear(); step = Step.Pick; Widgets.refresh(ctx) }
                else step = Step.Conflicts
            }
            Step.Conflicts -> ConflictStep(conflictDays(rows, phoneCount), rows, phoneCount, choices, pad) {
                scope.launch { done = write(app, rows, phoneCount, choices); rows.clear(); step = Step.Pick; Widgets.refresh(ctx) }
            }
        }
    }
}

private fun key(day: LocalDate, paise: Long, payee: String) = "$day|$paise|${payee.trim().lowercase()}"

private fun toMap(name: String, t: Table): Step.Map? {
    if (t.isEmpty()) return null
    val h = Columns.findHeader(t)
    return Step.Map(name, t[h], t)
}

/** Days with entries in the file that already have entries on the phone. */
private fun conflictDays(rows: List<Row>, phoneCount: Map<LocalDate, Int>): List<LocalDate> =
    rows.filter { it.selected || it.duplicate }.map { it.d.dateTime.toLocalDate() }.distinct().filter { (phoneCount[it] ?: 0) > 0 }.sorted()

private fun displayName(ctx: Context, uri: Uri): String = runCatching {
    ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
        if (c.moveToFirst()) c.getString(0) else null
    }
}.getOrNull() ?: "file"

private fun fromBackup(text: String): List<ImportRow> {
    val f = Backup.parse(text)
    val cats = f.categories.associate { it.id to it.name }
    val accs = f.accounts.associate { it.id to it.displayName() }
    return f.expenses.map { e ->
        val dt = Time.dateTime(e.timestamp)
        ImportRow(dt.toLocalDate(), dt.toLocalTime(), e.amountPaise, e.type, e.payee, e.note, e.categoryId?.let { cats[it] }, e.accountId?.let { accs[it] })
    }
}

/** Matches each row to your categories (named → learned for that payee → keywords → Others) and accounts. */
private suspend fun resolve(app: AppContainer, found: List<ImportRow>): List<Draft> {
    val cats = app.db.categories().all()
    val accs = app.db.accounts().all()
    val others = app.others(cats)
    fun cat(name: String?) = name?.let { n -> cats.firstOrNull { it.name.equals(n.trim(), true) } }
    return found.filter { it.amountPaise != null && it.date != null }.map { r ->
        val category = cat(r.category)
            ?: (if (r.type == TxType.CREDIT) cat("Income") else null)
            ?: r.payee.takeIf { it.isNotBlank() }?.let { p -> app.db.expenses().lastCategoryFor(p)?.let { id -> cats.firstOrNull { it.id == id } } }
            ?: cat(CategoryKeywords.match(LocalVoiceParser.tokenize(r.payee + " " + r.note + " " + (r.category ?: "")), cats.map { it.name }))
            ?: others
        val account = r.account?.let { a ->
            accs.firstOrNull { it.displayName().equals(a, true) } ?: accs.firstOrNull { acc ->
                (acc.nickname.isNotBlank() && a.contains(acc.nickname, true)) || (acc.bankName != null && a.contains(acc.bankName, true))
            }
        }
        Draft(
            amountPaise = r.amountPaise, type = r.type, payee = r.payee.take(120), note = r.note.take(200),
            categoryId = category?.id, accountId = account?.id,
            dateTime = r.date!!.atTime(r.time ?: LocalTime.NOON), source = Source.IMPORT,
            rawText = listOfNotNull(r.payee.ifBlank { null }, r.note.ifBlank { null }, r.category).joinToString(" · ").take(300),
        )
    }
}

/** Writes everything in one transaction, following each day's choice. Returns a short summary. */
private suspend fun write(app: AppContainer, rows: List<Row>, phoneCount: Map<LocalDate, Int>, choices: Map<LocalDate, DayChoice>): String {
    var added = 0
    var removed = 0
    app.db.withTransaction {
        val byDay = rows.groupBy { it.d.dateTime.toLocalDate() }
        for ((day, list) in byDay) {
            val conflict = (phoneCount[day] ?: 0) > 0
            val choice = if (conflict) choices[day] ?: DayChoice.KEEP_BOTH else DayChoice.KEEP_BOTH
            val take = when (choice) {
                DayChoice.SKIP -> emptyList()
                // Replacing a day means the file's version of it, so duplicates we unticked come back in.
                DayChoice.REPLACE -> list.filter { it.selected || (it.duplicate && !it.touched) }
                DayChoice.KEEP_BOTH -> list.filter { it.selected }
            }
            if (choice == DayChoice.REPLACE) {
                val (from, to) = Time.dayRange(day)
                app.db.expenses().deleteBetween(from, to)
                removed += phoneCount[day] ?: 0
            }
            if (take.isNotEmpty()) { app.db.expenses().insertAll(take.map { it.d.toExpense() }); added += take.size }
        }
    }
    return "Added $added ${if (added == 1) "entry" else "entries"}" + (if (removed > 0) ", replaced $removed on the phone" else "") + "."
}

@Composable
private fun MapStep(s: Step.Map, pad: PaddingValues, onNext: (Map<Field, Int>) -> Unit) {
    val map = remember(s) { mutableStateMapOf<Field, Int>().apply { putAll(Columns.guess(s.header)) } }
    val start = remember(s) { Columns.findHeader(s.data) + 1 }
    val preview = remember(s, map.toMap()) { Columns.rows(s.data.drop(start).take(5), map.toMap()) }
    val ok = Field.DATE in map && (Field.AMOUNT in map || Field.DEBIT in map || Field.CREDIT in map)
    LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(s.name, style = MaterialTheme.typography.titleMedium)
            Text("${s.data.size - start} rows. Check which column is which. Date and an amount (or debit/credit) are needed.",
                color = K.inkMuted, style = MaterialTheme.typography.bodySmall)
        }
        items(Field.entries.toList()) { f ->
            var open by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(f.label, Modifier.weight(1f), color = K.ink)
                Box {
                    TextButton(onClick = { open = true }) {
                        Text(map[f]?.let { s.header.getOrNull(it)?.ifBlank { "Column ${it + 1}" } } ?: "—", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    DropdownMenu(open, { open = false }) {
                        DropdownMenuItem({ Text("— Not in this file") }, { map.remove(f); open = false })
                        s.header.forEachIndexed { i, h ->
                            DropdownMenuItem({ Text(h.ifBlank { "Column ${i + 1}" }) }, {
                                map.entries.removeAll { it.value == i }
                                map[f] = i; open = false
                            })
                        }
                    }
                }
            }
        }
        item { Text("Preview", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 8.dp)) }
        items(preview) { r ->
            KCard {
                Row {
                    Column(Modifier.weight(1f)) {
                        Text(r.payee.ifBlank { "(no description)" }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(r.date?.format(DateTimeFormatter.ofPattern("d MMM yyyy")) ?: "date not read", r.time?.toString(), r.category)
                            .joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = if (r.date == null) K.negative else K.inkMuted)
                    }
                    Text(r.amountPaise?.let { if (r.type == TxType.CREDIT) Money.format(it, true) else Money.format(it) } ?: "no amount",
                        color = when { r.amountPaise == null -> K.negative; r.type == TxType.CREDIT -> K.positive; else -> K.ink })
                }
            }
        }
        item { Button(enabled = ok, onClick = { onNext(map.toMap()) }, modifier = Modifier.fillMaxWidth()) { Text("Next: check the entries") } }
    }
}

@Composable
private fun ReviewStep(
    rows: MutableList<Row>, categories: List<Category>, accounts: List<Account>, phoneCount: Map<LocalDate, Int>,
    pad: PaddingValues, onImport: () -> Unit,
) {
    var editing by remember { mutableStateOf<Int?>(null) }
    val n = rows.count { it.selected }
    val missingCat = rows.count { it.selected && it.d.categoryId == null }
    LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text(if (rows.isEmpty()) "No entries with both a date and an amount were found." else
                "${rows.size} entries read. Ones that already look to be on the phone are unticked. Tap an entry to change it.",
                color = K.inkMuted, style = MaterialTheme.typography.bodySmall)
        }
        itemsIndexed(rows) { i, r ->
            val c = categories.firstOrNull { it.id == r.d.categoryId }
            KCard(onClick = { editing = i }) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(r.selected, { rows[i] = r.copy(selected = it, touched = true) })
                    CategoryBadge(c, 32.dp)
                    Column(Modifier.weight(1f).padding(start = 10.dp)) {
                        Text(r.d.payee.ifBlank { c?.name ?: "Entry" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(listOfNotNull(
                            r.d.dateTime.format(DateTimeFormatter.ofPattern("d MMM yyyy")),
                            c?.name ?: "pick a category",
                            if (r.duplicate) "looks already on phone" else null,
                            if ((phoneCount[r.d.dateTime.toLocalDate()] ?: 0) > 0 && !r.duplicate) "day has entries" else null,
                        ).joinToString(" · "), style = MaterialTheme.typography.bodySmall,
                            color = if (c == null) K.negative else if (r.duplicate) K.peachStrong else K.inkMuted)
                    }
                    Text(if (r.d.type == TxType.CREDIT) Money.format(r.d.amountPaise ?: 0, true) else Money.format(r.d.amountPaise ?: 0),
                        style = Amount.row, color = if (r.d.type == TxType.CREDIT) K.positive else K.ink)
                }
            }
        }
        if (rows.isNotEmpty()) item {
            if (missingCat > 0) Text("$missingCat ticked ${if (missingCat == 1) "entry needs" else "entries need"} a category.", color = K.negative)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { rows.indices.forEach { rows[it] = rows[it].copy(selected = true, touched = true) } }) { Text("Tick all") }
                Button(enabled = n > 0 && missingCat == 0, onClick = onImport, modifier = Modifier.weight(1f)) { Text("Import $n") }
            }
        }
    }
    editing?.let { i ->
        var d by remember(i) { mutableStateOf(rows[i].d) }
        AlertDialog(
            onDismissRequest = { editing = null },
            text = { Column(Modifier.heightIn(max = 560.dp).verticalScroll(rememberScrollState())) { ExpenseEditor(d, categories, accounts, { d = it }, highlightMissing = true, allowPhoto = false) } },
            confirmButton = { TextButton(onClick = { rows[i] = rows[i].copy(d = d, selected = true, touched = true); editing = null }) { Text("Done") } },
            dismissButton = { TextButton(onClick = { editing = null }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun ConflictStep(
    days: List<LocalDate>, rows: List<Row>, phoneCount: Map<LocalDate, Int>, choices: MutableMap<LocalDate, DayChoice>,
    pad: PaddingValues, onImport: () -> Unit,
) {
    val fmt = DateTimeFormatter.ofPattern("EEE d MMM yyyy")
    val allChosen = days.all { it in choices }
    LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            Text("${days.size} ${if (days.size == 1) "day" else "days"} in the file already ${if (days.size == 1) "has" else "have"} entries on the phone",
                style = MaterialTheme.typography.titleMedium)
            Text("Replace day: the phone's entries for that day go, the file's come in. Keep both: add the file's alongside. " +
                "Skip file's: leave that day as it is on the phone.", color = K.inkMuted, style = MaterialTheme.typography.bodySmall)
            VSpace(8.dp)
            Text("For all days", style = MaterialTheme.typography.labelLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                DayChoice.entries.forEach { c ->
                    FilterChip(days.isNotEmpty() && days.all { choices[it] == c }, { days.forEach { choices[it] = c } }, { Text(c.label) })
                }
            }
        }
        items(days) { day ->
            val inFile = rows.count { it.d.dateTime.toLocalDate() == day && (it.selected || it.duplicate) }
            KCard {
                Text(day.format(fmt), style = MaterialTheme.typography.titleSmall)
                Text("${phoneCount[day] ?: 0} on phone · $inFile in file", color = K.inkMuted, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    DayChoice.entries.forEach { c -> FilterChip(choices[day] == c, { choices[day] = c }, { Text(c.label) }) }
                }
            }
        }
        item {
            if (!allChosen) Text("Choose what to do for every day first.", color = K.inkMuted, style = MaterialTheme.typography.bodySmall)
            Button(enabled = allChosen, onClick = onImport, modifier = Modifier.fillMaxWidth()) { Text("Import") }
        }
    }
}
