package dev.sandeep.kanakku.ui

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.PopupProperties
import dev.sandeep.kanakku.ai.AiError
import dev.sandeep.kanakku.ai.GeminiClient
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.Account
import dev.sandeep.kanakku.data.AccountMode
import dev.sandeep.kanakku.data.AppSettings
import dev.sandeep.kanakku.data.Backup
import dev.sandeep.kanakku.data.BackupFile
import dev.sandeep.kanakku.data.Banks
import dev.sandeep.kanakku.data.Category
import dev.sandeep.kanakku.data.DefaultCategories
import dev.sandeep.kanakku.data.ThemeMode
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.widget.Widgets
import kotlinx.coroutines.launch
import java.time.LocalDate

@Composable
fun SettingsScreen(settings: AppSettings, padding: PaddingValues, onOpen: (String) -> Unit) {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    var pendingRestore by remember { mutableStateOf<BackupFile?>(null) }
    var exportAsk by remember { mutableStateOf(false) }
    var exportAll by remember { mutableStateOf(true) }

    suspend fun exportRows(): List<List<String>> {
        val list = if (exportAll) app.db.expenses().all()
        else java.time.YearMonth.now().let { m -> dev.sandeep.kanakku.util.Time.monthRange(m).let { (f, t) -> app.db.expenses().betweenOnce(f, t).sortedBy { it.timestamp } } }
        return dev.sandeep.kanakku.importer.Export.rows(list, app.db.categories().all(), app.db.accounts().all())
    }
    fun exported(r: Result<Int>) = Toast.makeText(ctx, r.fold({ "Exported $it entries" }, { "Couldn't export: ${it.message}" }), Toast.LENGTH_LONG).show()
    val xlsxLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            exported(runCatching {
                val rows = exportRows()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { dev.sandeep.kanakku.importer.Export.xlsx(rows, it) } }
                rows.size
            })
        }
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            exported(runCatching {
                val rows = exportRows()
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { ctx.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(dev.sandeep.kanakku.importer.Export.csv(rows).toByteArray()) } }
                rows.size
            })
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        scope.launch {
            val n = runCatching { app.settings.current().let { s -> Backup.export(ctx, app.db, uri, s.creditLimitTotal, s.defaultAccountId) } }
            Toast.makeText(ctx, n.fold({ "Saved $it entries to the backup file" }, { "Couldn't save: ${it.message}" }), Toast.LENGTH_LONG).show()
        }
    }
    val importLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri ?: return@rememberLauncherForActivityResult
        runCatching { Backup.read(ctx, uri) }.fold({ pendingRestore = it }, {
            Toast.makeText(ctx, "That file couldn't be read: ${it.message}", Toast.LENGTH_LONG).show()
        })
    }

    LazyColumn(
        Modifier.fillMaxSize().background(K.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item { Text("More", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(top = 8.dp, bottom = 8.dp)) }
        item { NavRow("Recurring entries", "Rent, subscriptions and other regular payments") { onOpen("recurring") } }
        item { SectionLabel("AI") }
        item {
            NavRow("Gemini API key", if (settings.hasApiKey) "Set · model ${settings.model.ifBlank { "not chosen" }}" else "Not set: voice uses the offline parser") { onOpen("apikey") }
        }
        item {
            SwitchRow("Use Gemini for SMS the phone can't read", settings.aiForSms) { v -> scope.launch { app.settings.setAiForSms(v) } }
        }
        item {
            SwitchRow("Improve offline voice saves with AI later", settings.improveLater) { v -> scope.launch { app.settings.setImproveLater(v) } }
        }
        item {
            CurrencyRow(settings.currency) { scope.launch { app.settings.setCurrency(it) } }
        }
        item {
            NavRow("Languages you speak", dev.sandeep.kanakku.util.Languages.names(settings.languages)) { onOpen("languages") }
        }
        item {
            val langs = dev.sandeep.kanakku.util.Languages.chosen(settings.languages)
            ChoiceRow("Offline speech language", langs.map { it.speech to it.english }, settings.offlineLanguage) {
                scope.launch { app.settings.setOfflineLanguage(it) }
            }
        }
        item { SectionLabel("Your data") }
        item { NavRow("Accounts and credit cards", "Banks, cash, wallets; card bills, limits and EMIs") { onOpen("accounts") } }
        item { NavRow("Categories", "Add, rename, recolour") { onOpen("categories") } }
        item { NavRow("Payees", "Fix a payee everywhere; its usual category and account") { onOpen("payees") } }
        item { NavRow("Monthly budgets", "Overall and per category") { onOpen("budgets") } }
        item { NavRow("People and groups", "Who you usually split bills with") { onOpen("people") } }
        item { SwitchRow("Keep split history (who still owes you)", settings.keepSplitHistory) { v -> scope.launch { app.settings.setKeepSplitHistory(v) } } }
        item { NavRow("Quick add widget", if (settings.quickMode == dev.sandeep.kanakku.data.QuickMode.CUSTOM) "Shows your 3 chips" else "Shows your most frequent entries") { onOpen("quickadd") } }
        item { SectionLabel("Import and backup") }
        item { NavRow("Import this month's bank SMS", if (settings.smsImportDone) "Done once; you can import again" else "Share or paste them in; edit each one after") { onOpen("sms") } }
        item { NavRow("Import from Excel, CSV or JSON", "Adds entries. You choose what happens on days that already have some") { onOpen("import") } }
        item {
            val on = listOfNotNull(
                settings.localEvery.takeIf { it != dev.sandeep.kanakku.data.BackupEvery.OFF && settings.localFolder != null }?.let { "phone folder ${it.label.lowercase()}" },
                settings.driveEvery.takeIf { it != dev.sandeep.kanakku.data.BackupEvery.OFF && settings.driveEmail != null }?.let { "Drive ${it.label.lowercase()}" },
            )
            NavRow("Automatic backups", if (on.isEmpty()) "Off: back up to a phone folder or Google Drive on a schedule" else "On: " + on.joinToString(", ")) { onOpen("backups") }
        }
        item { NavRow("Export to Excel or CSV", "A sheet of your entries; it can be imported back") { exportAsk = true } }
        item { NavRow("Back up to a file", "Move your data to another phone") { exportLauncher.launch("kanakku-${LocalDate.now()}.kanakku.json") } }
        item { NavRow("Restore from a file", "Replaces everything on this phone") { importLauncher.launch(arrayOf("application/json", "application/octet-stream", "*/*")) } }
        item { SectionLabel("Look") }
        item {
            ChoiceRow("Theme", listOf(ThemeMode.SYSTEM.name to "System", ThemeMode.LIGHT.name to "Light", ThemeMode.DARK.name to "Dark"), settings.theme.name) {
                scope.launch { app.settings.setTheme(ThemeMode.valueOf(it)) }
            }
        }
        item {
            Text("Everything stays on this phone. Voice clips, bank SMS the phone can't read, and what you give the Split tab (text, voice, bill photos) go to Google's Gemini only when you've added a key. Backups go to Google Drive only if you connect it.",
                style = MaterialTheme.typography.bodySmall, color = K.inkMuted, modifier = Modifier.padding(top = 16.dp))
        }
    }

    if (exportAsk) AlertDialog(
        onDismissRequest = { exportAsk = false },
        title = { Text("Export entries") },
        text = {
            Column {
                Text("Which entries?", style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(exportAll, { exportAll = true }, { Text("All") })
                    FilterChip(!exportAll, { exportAll = false }, { Text("This month") })
                }
            }
        },
        confirmButton = {
            Row {
                TextButton(onClick = { exportAsk = false; csvLauncher.launch("kanakku-${LocalDate.now()}.csv") }) { Text("CSV") }
                TextButton(onClick = { exportAsk = false; xlsxLauncher.launch("kanakku-${LocalDate.now()}.xlsx") }) { Text("Excel") }
            }
        },
        dismissButton = { TextButton(onClick = { exportAsk = false }) { Text("Cancel") } },
    )

    pendingRestore?.let { f ->
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            title = { Text("Replace everything?") },
            text = { Text("This backup from ${f.createdAt.take(10)} has ${f.expenses.size} entries, ${f.accounts.size} accounts and ${f.categories.size} categories. Everything on this phone now will be replaced and can't be brought back.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingRestore = null
                    scope.launch {
                        Backup.restore(app.db, f, app.photoDir()); Widgets.refresh(ctx)
                        if (f.version >= 4) app.settings.setCreditLimitTotal(f.creditLimitTotal)
                        if (f.version >= 5) app.settings.setDefaultAccount(f.defaultAccountId)
                        app.mergeTravel()
                        Toast.makeText(ctx, "Restored ${f.expenses.size} entries", Toast.LENGTH_LONG).show()
                    }
                }) { Text("Replace", color = K.negative) }
            },
            dismissButton = { TextButton(onClick = { pendingRestore = null }) { Text("Cancel") } },
        )
    }
}

@Composable
fun NavRow(title: String, subtitle: String, onClick: () -> Unit) {
    KCard(onClick = onClick) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
            }
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = K.inkMuted)
        }
    }
}

@Composable
fun SwitchRow(title: String, value: Boolean, onChange: (Boolean) -> Unit) {
    KCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f).padding(end = 8.dp))
            Switch(value, onChange)
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoiceRow(title: String, options: List<Pair<String, String>>, selected: String, onPick: (String) -> Unit) {
    KCard {
        Text(title, style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            options.forEach { (v, l) -> FilterChip(selected == v, { onPick(v) }, { Text(l) }) }
        }
    }
}

// ------------------------------------------------------------------ API key

@Composable
fun ApiKeyScreen(onBack: () -> Unit, onboarding: Boolean = false) {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    val settings by app.settings.flow.collectAsState(AppSettings())
    var key by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var modelMenu by remember { mutableStateOf(false) }

    Scaffold(containerColor = K.background, topBar = { KTopBar("Gemini API key", onBack = onBack) }) { pad ->
        Column(Modifier.fillMaxSize().padding(pad).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Kanakku uses your own free Gemini key from Google AI Studio to understand voice notes in English and Indian languages, even when you mix them.",
                style = MaterialTheme.typography.bodyLarge)
            KCard(color = K.butter) {
                Text("How to get one", style = MaterialTheme.typography.titleSmall)
                Text("1. Open aistudio.google.com and sign in with your Google account.\n2. Tap “Get API key”, then “Create API key”.\n3. Copy it and paste it below.",
                    style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://aistudio.google.com/apikey"))) }) {
                    Text("Open AI Studio", color = K.butterStrong)
                }
            }
            KCard(color = K.lavender) {
                Text("What gets sent to Google", style = MaterialTheme.typography.titleSmall)
                Text("Your voice clips, bank SMS the phone can't read by itself (you can turn that off), and the text, voice or bill photo you give the Split tab. On the free tier Google may use what you send to improve its products. Nothing else leaves your phone.",
                    style = MaterialTheme.typography.bodyMedium)
            }
            OutlinedTextField(key, { key = it.trim() }, label = { Text(if (settings.hasApiKey) "Replace key" else "API key") },
                visualTransformation = PasswordVisualTransformation(), singleLine = true, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Button(enabled = key.length > 20 && !busy, onClick = {
                    busy = true; message = null
                    scope.launch {
                        try {
                            val list = GeminiClient(key, "").listModels()
                            val pick = GeminiClient.pickDefault(list) ?: throw AiError.Other("No Flash model is available to this key")
                            app.settings.setApiKey(key); app.settings.setModel(pick)
                            models = list.filter { "gemini" in it }
                            message = "Key works. Using $pick."
                            key = ""
                            if (onboarding) onBack()
                        } catch (e: AiError) { message = e.message } catch (e: Exception) { message = "Couldn't check the key: ${e.message}" }
                        busy = false
                    }
                }) { Text("Check and save") }
                if (busy) CircularProgressIndicator(Modifier.size(24.dp))
            }
            message?.let { Text(it, color = if (it.startsWith("Key works")) K.positive else K.negative) }
            if (onboarding && !settings.hasApiKey) TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) { Text("Skip: use offline voice only") }
            if (settings.hasApiKey) {
                HorizontalDivider(color = K.outline)
                Box {
                    NavRow("Model", settings.model.ifBlank { "Not chosen" }) {
                        scope.launch {
                            if (models.isEmpty()) models = runCatching { app.gemini()?.listModels().orEmpty() }.getOrDefault(emptyList()).filter { "gemini" in it }
                            modelMenu = true
                        }
                    }
                    DropdownMenu(modelMenu, { modelMenu = false }, Modifier.heightIn(max = 400.dp)) {
                        models.forEach { m -> DropdownMenuItem({ Text(m) }, { scope.launch { app.settings.setModel(m, manual = true) }; modelMenu = false }) }
                    }
                }
                OutlinedButton(onClick = { scope.launch { app.settings.setApiKey(null) } }) { Text("Remove key", color = K.negative) }
            }
        }
    }
}

// ------------------------------------------------------------------ accounts

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AccountDialog(
    initial: Account,
    onSave: (Account) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
    /** Limits of the other credit cards, and the total they must stay within. */
    otherCardLimits: Long = 0,
    totalLimit: Long? = null,
) {
    var a by remember { mutableStateOf(initial) }
    var bankQuery by remember { mutableStateOf(initial.bankName.orEmpty()) }
    var bankMenu by remember { mutableStateOf(false) }
    var otherBank by remember { mutableStateOf(initial.bankName != null && initial.bankName !in Banks.all) }
    val needsBank = a.mode.needsBank
    var stmtText by remember { mutableStateOf(initial.statementDay?.toString() ?: "") }
    var dueText by remember { mutableStateOf(initial.dueDay?.toString() ?: "") }
    var limitText by remember { mutableStateOf(initial.limitPaise?.let { Money.inputText(it) } ?: "") }
    fun day(t: String) = t.toIntOrNull()?.takeIf { it in 1..31 }
    val daysOk = (stmtText.isBlank() || day(stmtText) != null) && (dueText.isBlank() || day(dueText) != null)
    val limit = Money.parseInput(limitText)
    val over = if (a.isCard && limit != null) dev.sandeep.kanakku.util.CardCycle.overTotal(listOf(otherCardLimits, limit), totalLimit) else 0L
    val valid = (!needsBank || !a.bankName.isNullOrBlank()) && (!a.isCard || (daysOk && over == 0L))

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "New account" else "Account") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Type", style = MaterialTheme.typography.labelLarge, color = K.inkMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    AccountMode.entries.forEach { m -> FilterChip(a.mode == m, { a = a.copy(mode = m) }, { Text(m.label) }) }
                }
                if (needsBank || a.mode == AccountMode.PREPAID || a.mode == AccountMode.WALLET) {
                    Box {
                        OutlinedTextField(
                            value = bankQuery,
                            onValueChange = {
                                bankQuery = it
                                bankMenu = !otherBank
                                // a typed name only counts once it's picked from the list, or for "Other"
                                a = a.copy(bankName = if (otherBank) it.ifBlank { null } else Banks.all.firstOrNull { b -> b.equals(it, true) })
                            },
                            label = { Text(if (otherBank) "Bank name" else "Bank (type to search)") },
                            singleLine = true, modifier = Modifier.fillMaxWidth(),
                        )
                        val matches = (Banks.all.filter { bankQuery.isBlank() || it.contains(bankQuery, ignoreCase = true) } + Banks.OTHER)
                        // focusable = false keeps the keyboard up and the text field focused while the list filters
                        DropdownMenu(bankMenu && !otherBank, { bankMenu = false }, Modifier.heightIn(max = 280.dp),
                            properties = PopupProperties(focusable = false)) {
                            matches.forEach { b ->
                                DropdownMenuItem({ Text(b) }, {
                                    if (b == Banks.OTHER) { otherBank = true; a = a.copy(bankName = bankQuery.ifBlank { null }) }
                                    else { a = a.copy(bankName = b); bankQuery = b }
                                    bankMenu = false
                                })
                            }
                        }
                    }
                    if (!otherBank) TextButton(onClick = { bankMenu = true; bankQuery = "" }) { Text("Show all banks (Kerala banks first)") }
                }
                OutlinedTextField(a.nickname, { a = a.copy(nickname = it) }, label = { Text("Nickname (optional), e.g. Salary account") }, singleLine = true)
                if (a.mode != AccountMode.CASH) OutlinedTextField(a.last4.orEmpty(), { v -> a = a.copy(last4 = v.filter { it.isDigit() }.take(4).ifBlank { null }) },
                    label = { Text("Last 4 digits (matches SMS)") }, singleLine = true, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                if (a.isCard) {
                    VSpace(4.dp)
                    Text("Bill", style = MaterialTheme.typography.labelLarge, color = K.inkMuted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(stmtText, { v -> stmtText = v.filter { it.isDigit() }.take(2) },
                            label = { Text("Statement day") }, placeholder = { Text("e.g. 25") }, singleLine = true,
                            isError = stmtText.isNotBlank() && day(stmtText) == null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                        OutlinedTextField(dueText, { v -> dueText = v.filter { it.isDigit() }.take(2) },
                            label = { Text("Due day") }, placeholder = { Text("e.g. 14") }, singleLine = true,
                            isError = dueText.isNotBlank() && day(dueText) == null,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.weight(1f))
                    }
                    Text("Days of the month, 1 to 31. What you spend after the statement day goes on the next bill.",
                        style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                    OutlinedTextField(limitText, { v -> limitText = v.filter { it.isDigit() } },
                        label = { Text("Card limit (optional)") }, prefix = { Text(Money.symbol + " ") }, singleLine = true,
                        isError = over > 0, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth(),
                        supportingText = when {
                            over > 0 -> ({ Text("${Money.format(over)} over your total credit limit of ${Money.format(totalLimit!!)}") })
                            totalLimit != null -> ({ Text("Up to ${Money.format((totalLimit - otherCardLimits).coerceAtLeast(0))} is left of your total limit") })
                            else -> null
                        })
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { val card = if (a.isCard) a.copy(statementDay = day(stmtText), dueDay = day(dueText), limitPaise = limit)
                else a.copy(statementDay = null, dueDay = null, limitPaise = null)
                onSave(if (card.mode.needsBank || card.mode == AccountMode.PREPAID || card.mode == AccountMode.WALLET) card else card.copy(bankName = null)) }) { Text("Save") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = K.negative) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

// ------------------------------------------------------------------ categories

@Composable
fun CategoriesScreen(onBack: () -> Unit) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    var editing by remember { mutableStateOf<Category?>(null) }
    Scaffold(containerColor = K.background, topBar = { KTopBar("Categories", onBack = onBack) },
        floatingActionButton = {
            Button(onClick = {
                val (l, d) = DefaultCategories.palette[categories.size % DefaultCategories.palette.size]
                editing = Category(name = "", color = l, colorDark = d, sortOrder = categories.size)
            }) { Text("Add category") }
        }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(categories, key = { it.id }) { c ->
                KCard(onClick = { editing = c }) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        CategoryBadge(c); Text(c.name, style = MaterialTheme.typography.titleSmall)
                    }
                }
            }
            val more = DefaultCategories.optional.filter { (n, _) -> categories.none { it.name.equals(n, true) } }
            if (more.isNotEmpty()) item {
                Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("More you can add", style = MaterialTheme.typography.titleMedium)
                    Text("Tap one to add it. Voice entries start using it straight away.", style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                    OptionalCategories(more) { (name, icon) ->
                        val (l, d) = DefaultCategories.palette[categories.size % DefaultCategories.palette.size]
                        scope.launch { app.db.categories().upsert(Category(name = name, color = l, colorDark = d, icon = icon, sortOrder = categories.size)) }
                    }
                }
            }
        }
    }
    editing?.let { c ->
        CategoryDialog(c, onSave = { scope.launch { app.db.categories().upsert(it) }; editing = null },
            onDelete = if (c.id != 0L) ({ scope.launch { app.db.expenses().clearCategory(c.id); app.db.payees().clearCategory(c.id); app.db.budgets().remove(c.id); app.db.categories().delete(c) }; editing = null }) else null,
            onDismiss = { editing = null })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OptionalCategories(options: List<Pair<String, String>>, onAdd: (Pair<String, String>) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { o ->
            androidx.compose.material3.AssistChip(
                onClick = { onAdd(o) },
                label = { Text(o.first) },
                leadingIcon = { Icon(categoryIcon(o.second), null, Modifier.size(18.dp)) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryDialog(initial: Category, onSave: (Category) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
    var c by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "New category" else "Category") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(c.name, { c = c.copy(name = it) }, label = { Text("Name") }, singleLine = true)
                Text("Colour", style = MaterialTheme.typography.labelLarge, color = K.inkMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DefaultCategories.palette.forEach { (l, d) ->
                        val sel = c.color == l
                        Box(Modifier.size(36.dp).clip(CircleShape).background(Color(if (K.dark) d else l))
                            .border(if (sel) 3.dp else 0.dp, K.ink, CircleShape).clickable { c = c.copy(color = l, colorDark = d) })
                    }
                }
                Text("Icon", style = MaterialTheme.typography.labelLarge, color = K.inkMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    categoryIconKeys.forEach { k ->
                        Box(Modifier.size(40.dp).clip(CircleShape).background(if (c.icon == k) c.tint(K.dark) else K.surfaceSunk).clickable { c = c.copy(icon = k) },
                            contentAlignment = Alignment.Center) { Icon(categoryIcon(k), k, tint = if (c.icon == k && K.dark) K.background else K.ink) }
                    }
                }
            }
        },
        confirmButton = { TextButton(enabled = c.name.isNotBlank(), onClick = { onSave(c.copy(name = c.name.trim())) }) { Text("Save") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = K.negative) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

// ------------------------------------------------------------------ budgets

@Composable
fun BudgetsScreen(onBack: () -> Unit) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val budgets by remember { app.db.budgets().observeAll() }.collectAsState(emptyList())
    Scaffold(containerColor = K.background, topBar = { KTopBar("Monthly budgets", onBack = onBack) }) { pad ->
        LazyColumn(Modifier.fillMaxSize().padding(pad), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            val spendCats = categories.filter { it.name != "Income" }
            val overall = budgets.firstOrNull { it.categoryId == null }?.amountPaise
            val catBudgets = budgets.filter { b -> b.categoryId != null && spendCats.any { it.id == b.categoryId } }
            val biggest = catBudgets.maxByOrNull { it.amountPaise }
            val catTotal = catBudgets.sumOf { it.amountPaise }
            item { Text("Budgets repeat every month. Leave a box empty for no budget. A category's budget can't be more than the monthly budget.",
                color = K.inkMuted, style = MaterialTheme.typography.bodyMedium) }
            item {
                BudgetField("Monthly", null, overall, check = { v ->
                    if (v != null && biggest != null && v < biggest.amountPaise)
                        "At least ${Money.format(biggest.amountPaise)}, the ${spendCats.firstOrNull { it.id == biggest.categoryId }?.name ?: "largest category"} budget"
                    else null
                }) { v -> scope.launch { app.db.budgets().set(null, v) } }
            }
            if (overall != null) item {
                if (catTotal > overall)
                    Text("Category budgets add up to ${Money.format(catTotal)}, more than the monthly ${Money.format(overall)}.",
                        color = K.negative, style = MaterialTheme.typography.bodySmall)
                else
                    Text("Not allocated to a category: ${Money.format(overall - catTotal)} (of ${Money.format(overall)}; ${Money.format(catTotal)} given to categories)",
                        color = K.inkMuted, style = MaterialTheme.typography.bodySmall)
            }
            items(spendCats, key = { it.id }) { c ->
                BudgetField(c.name, c, budgets.firstOrNull { it.categoryId == c.id }?.amountPaise, check = { v ->
                    if (v != null && overall != null && v > overall) "Can't be more than the monthly ${Money.format(overall)}" else null
                }) { v -> scope.launch { app.db.budgets().set(c.id, v) } }
            }
        }
    }
}

@Composable
private fun BudgetField(label: String, c: Category?, current: Long?, check: (Long?) -> String?, onSet: (Long?) -> Unit) {
    // Keyed on the field, not the saved value: an invalid entry stays on screen with its error instead of snapping back.
    var text by remember { mutableStateOf(current?.let { Money.inputText(it) } ?: "") }
    val error = check(Money.parseInput(text))
    KCard {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (c != null) CategoryBadge(c, 32.dp)
            Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
            OutlinedTextField(text, { v ->
                text = v.filter { it.isDigit() }
                val value = Money.parseInput(text)
                if (check(value) == null) onSet(value)
            },
                prefix = { Text(Money.symbol + " ") }, singleLine = true, modifier = Modifier.weight(1f), isError = error != null,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        if (error != null) {
            VSpace(6.dp)
            Text(error, color = K.negative, style = MaterialTheme.typography.bodySmall)
        }
    }
}

/** Your currency. Voice entries in other currencies are converted into it. */
@Composable
private fun CurrencyRow(code: String, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    val cur = dev.sandeep.kanakku.util.Currencies.of(code)
    NavRow("Currency", "${cur.name} (${cur.symbol.trim()}). Amounts you say in other currencies are converted.") { open = true }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        title = { Text("Your currency") },
        text = {
            Column {
                Text("Changing this doesn't convert entries you already have.", style = MaterialTheme.typography.bodySmall, color = K.inkMuted,
                    modifier = Modifier.padding(bottom = 8.dp))
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 420.dp)) {
                    items(dev.sandeep.kanakku.util.Currencies.all) { c ->
                        Row(
                            Modifier.fillMaxWidth().clickable { onPick(c.code); open = false }.heightIn(min = 48.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            androidx.compose.material3.RadioButton(c.code == cur.code, { onPick(c.code); open = false })
                            Text(c.name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                            Text(c.symbol.trim(), style = MaterialTheme.typography.bodyMedium, color = K.inkMuted)
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Close") } },
    )
}
