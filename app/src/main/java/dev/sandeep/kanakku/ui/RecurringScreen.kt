package dev.sandeep.kanakku.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.Frequency
import dev.sandeep.kanakku.data.RecurringRule
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.ui.theme.Amount
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

@Composable
fun RecurringScreen(padding: PaddingValues, editRequest: Int) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val rules by remember { app.db.recurring().observeAll() }.collectAsState(emptyList())
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val accounts by remember { app.db.accounts().observeAll() }.collectAsState(emptyList())
    var editing by remember { mutableStateOf<RecurringRule?>(null) }
    var lastRequest by remember { mutableStateOf(editRequest) }
    if (editRequest != lastRequest) {
        lastRequest = editRequest
        editing = RecurringRule(amountPaise = 0, payee = "", anchorDay = LocalDate.now().dayOfMonth, nextDueEpochDay = LocalDate.now().toEpochDay())
    }

    LazyColumn(
        Modifier.fillMaxSize().background(K.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Text("Recurring", style = MaterialTheme.typography.headlineSmall)
            Text("Added by themselves on the due date. You get a notification and can edit or delete the entry.",
                style = MaterialTheme.typography.bodyMedium, color = K.inkMuted)
        }
        if (rules.isEmpty()) item {
            KCard(color = K.lavender) {
                Text("Nothing recurring yet", style = MaterialTheme.typography.titleSmall)
                Text("Add rent, subscriptions, EMIs or your salary with the + button.", style = MaterialTheme.typography.bodyMedium)
            }
        }
        items(rules, key = { it.id }) { r ->
            val c = categories.firstOrNull { it.id == r.categoryId }
            KCard(onClick = { editing = r }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CategoryBadge(c)
                    Column(Modifier.weight(1f)) {
                        Text(r.payee, style = MaterialTheme.typography.titleSmall)
                        Text("${r.frequency.label} · next ${LocalDate.ofEpochDay(r.nextDueEpochDay).format(DateTimeFormatter.ofPattern("d MMM yyyy"))}" +
                            (if (!r.active) " · paused" else ""), style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                    }
                    Text(if (r.type == TxType.CREDIT) Money.format(r.amountPaise, true) else Money.format(r.amountPaise),
                        style = Amount.row, color = if (r.type == TxType.CREDIT) K.positive else K.ink)
                }
            }
        }
    }

    editing?.let { r ->
        RuleDialog(r, categories, accounts,
            onSave = { scope.launch { app.db.recurring().upsert(it); app.catchUp() }; editing = null },
            onDelete = if (r.id != 0L) ({ scope.launch { app.db.recurring().delete(r) }; editing = null }) else null,
            onDismiss = { editing = null })
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun RuleDialog(
    initial: RecurringRule,
    categories: List<dev.sandeep.kanakku.data.Category>,
    accounts: List<dev.sandeep.kanakku.data.Account>,
    onSave: (RecurringRule) -> Unit,
    onDelete: (() -> Unit)?,
    onDismiss: () -> Unit,
) {
    var r by remember { mutableStateOf(initial) }
    var amount by remember { mutableStateOf(if (initial.amountPaise > 0) Money.inputText(initial.amountPaise) else "") }
    var pickDate by remember { mutableStateOf(false) }
    var accountMenu by remember { mutableStateOf(false) }
    val valid = Money.parseInput(amount) != null && r.payee.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "New recurring entry" else "Recurring entry") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    listOf(TxType.DEBIT to "Spent", TxType.CREDIT to "Received").forEachIndexed { i, (t, l) ->
                        SegmentedButton(r.type == t, { r = r.copy(type = t) }, SegmentedButtonDefaults.itemShape(i, 2)) { Text(l) }
                    }
                }
                OutlinedTextField(r.payee, { r = r.copy(payee = it) }, label = { Text("Name (rent, Netflix, salary…)") }, singleLine = true)
                OutlinedTextField(amount, { amount = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Amount") }, prefix = { Text("₹ ") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Frequency.entries.forEach { f -> FilterChip(r.frequency == f, { r = r.copy(frequency = f) }, { Text(f.label) }) }
                }
                Text("Next due: " + LocalDate.ofEpochDay(r.nextDueEpochDay).format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy")),
                    color = K.mintStrong, modifier = Modifier.clickable { pickDate = true }.padding(vertical = 6.dp))
                Text("Category", style = MaterialTheme.typography.labelLarge, color = K.inkMuted)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    categories.forEach { c -> FilterChip(r.categoryId == c.id, { r = r.copy(categoryId = c.id) }, { Text(c.name) }) }
                }
                Box {
                    Text("Paid with: " + (accounts.firstOrNull { it.id == r.accountId }?.displayName() ?: "No account"),
                        color = K.mintStrong, modifier = Modifier.clickable { accountMenu = true }.padding(vertical = 6.dp))
                    DropdownMenu(accountMenu, { accountMenu = false }) {
                        DropdownMenuItem({ Text("No account") }, { r = r.copy(accountId = null); accountMenu = false })
                        accounts.forEach { a -> DropdownMenuItem({ Text(a.displayName()) }, { r = r.copy(accountId = a.id); accountMenu = false }) }
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Active", modifier = Modifier.weight(1f))
                    Switch(r.active, { r = r.copy(active = it) })
                }
            }
        },
        confirmButton = { TextButton(enabled = valid, onClick = { onSave(r.copy(amountPaise = Money.parseInput(amount)!!, payee = r.payee.trim())) }) { Text("Save") } },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = K.negative) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )

    if (pickDate) {
        val state = rememberDatePickerState(LocalDate.ofEpochDay(r.nextDueEpochDay).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
        DatePickerDialog(
            onDismissRequest = { pickDate = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { ms ->
                        val d = Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate()
                        r = r.copy(nextDueEpochDay = d.toEpochDay(), anchorDay = d.dayOfMonth)
                    }
                    pickDate = false
                }) { Text("OK") }
            },
        ) { DatePicker(state) }
    }
}
