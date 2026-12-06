package dev.sandeep.kanakku.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.ArrowDropDown
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.Account
import dev.sandeep.kanakku.data.AccountMode
import dev.sandeep.kanakku.data.Category
import dev.sandeep.kanakku.data.Expense
import dev.sandeep.kanakku.data.Frequency
import dev.sandeep.kanakku.data.RecurringRule
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.ui.theme.Amount
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Bill
import dev.sandeep.kanakku.util.CardCycle
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.work.Jobs
import dev.sandeep.kanakku.work.RecurringEngine
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val DAY = DateTimeFormatter.ofPattern("d MMM")
private val MONTH_YEAR = DateTimeFormatter.ofPattern("MMM yyyy")

/** Spent minus refunds. */
private fun List<Expense>.billTotal() = sumOf { if (it.type == TxType.CREDIT) -it.amountPaise else it.amountPaise }

/** The date of an EMI's last instalment. */
fun RecurringRule.lastInstalment(): LocalDate? {
    val left = remaining ?: return null
    if (left <= 0) return null
    var d = LocalDate.ofEpochDay(nextDueEpochDay)
    repeat(left - 1) { d = RecurringEngine.next(d, Frequency.MONTHLY, anchorDay) }
    return d
}

// ------------------------------------------------------------------ accounts list

@Composable
fun AccountsScreen(onBack: () -> Unit, onOpen: (String) -> Unit) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val accounts by remember { app.db.accounts().observeAll() }.collectAsState(emptyList())
    val settings by app.settings.flow.collectAsState(null)
    val total = settings?.creditLimitTotal
    // Two cycles back covers every card's current and last bill.
    val since = remember { dev.sandeep.kanakku.util.Time.millis(LocalDate.now().minusDays(70).atStartOfDay()) }
    val recent by remember { app.db.expenses().between(since, Long.MAX_VALUE) }.collectAsState(emptyList())
    var editing by remember { mutableStateOf<Account?>(null) }
    var editTotal by remember { mutableStateOf(false) }
    val cards = accounts.filter { it.isCard }
    val others = accounts.filter { !it.isCard }
    // This month's money in and out per account (null = no account).
    val thisMonth = java.time.YearMonth.now()
    val flows = remember(recent) {
        recent.filter { java.time.YearMonth.from(dev.sandeep.kanakku.util.Time.dateTime(it.timestamp)) == thisMonth }
            .groupBy { it.accountId }
            .mapValues { (_, v) -> AccountFlow(v.filter { it.type == TxType.DEBIT }.sumOf { it.amountPaise }, v.filter { it.type == TxType.CREDIT }.sumOf { it.amountPaise }) }
    }
    val monthName = thisMonth.format(java.time.format.DateTimeFormatter.ofPattern("MMMM"))

    Scaffold(containerColor = K.background, topBar = { KTopBar("Accounts and cards", onBack = onBack) },
        floatingActionButton = { Button(onClick = { editing = Account(mode = AccountMode.SAVINGS_UPI) }) { Text("Add account") } }) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 96.dp),
        ) {
            if (cards.isNotEmpty()) {
                item { Heading("Credit cards") }
                item {
                    val used = cards.sumOf { it.limitPaise ?: 0 }
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { editTotal = true }.padding(vertical = 8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Total credit limit", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                            Text(total?.let { Money.format(it) } ?: "Set", style = Amount.row, color = if (total == null) K.mintStrong else K.ink)
                        }
                        if (total != null) {
                            BudgetBar(used, total, Modifier.padding(top = 10.dp))
                            Text("Card limits use ${Money.format(used)} of it", style = MaterialTheme.typography.bodySmall, color = K.inkMuted,
                                modifier = Modifier.padding(top = 6.dp))
                        }
                    }
                }
                items(cards, key = { it.id }) { c ->
                    val subtitle = c.statementDay?.let { sd ->
                        val b = CardCycle.billFor(LocalDate.now(), sd, c.dueDay)
                        val amt = recent.filter { it.accountId == c.id && b.contains(dev.sandeep.kanakku.util.Time.dateTime(it.timestamp).toLocalDate()) }.billTotal()
                        "${b.name} so far ${Money.format(amt)} · due ${b.due.format(DAY)}"
                    } ?: "Add the statement day to see bills"
                    AccountRow(c.displayName(), subtitle, flows[c.id], showLine = false) { onOpen("card/${c.id}") }
                }
            }
            item { Heading("Default account") }
            item {
                val def = accounts.firstOrNull { it.id == settings?.defaultAccountId }
                var open by remember { mutableStateOf(false) }
                Box {
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(12.dp)).clickable { open = true }.padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(def?.displayName() ?: "None", style = MaterialTheme.typography.bodyLarge)
                            Text("Used when you don't say how you paid", style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                        }
                        Icon(androidx.compose.material.icons.Icons.Rounded.ArrowDropDown, null, tint = K.inkMuted)
                    }
                    DropdownMenu(open, { open = false }, Modifier.heightIn(max = 320.dp)) {
                        DropdownMenuItem({ Text("None") }, { scope.launch { app.settings.setDefaultAccount(null) }; open = false })
                        accounts.forEach { a ->
                            DropdownMenuItem({ Text(a.displayName()) }, { scope.launch { app.settings.setDefaultAccount(a.id) }; open = false })
                        }
                    }
                }
            }
            item { Heading(if (cards.isEmpty()) "Accounts" else "Other accounts") }
            items(others, key = { it.id }) { a ->
                AccountRow(a.displayName(), listOfNotNull(a.bankName, a.mode.label).joinToString(" · "), flows[a.id]) { editing = a }
            }
            flows[null]?.let { f ->
                item {
                    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("No account", style = MaterialTheme.typography.bodyLarge, color = K.inkMuted)
                            Text(f.line(), style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                        }
                        Text(Money.format(f.net, sign = f.net > 0), style = Amount.row, color = if (f.net >= 0) K.positive else K.negative)
                    }
                }
            }
            item {
                Text("Amounts are $monthName so far: received − spent. Card spends count as spent in the month you buy.",
                    style = MaterialTheme.typography.bodySmall, color = K.inkMuted, modifier = Modifier.padding(top = 12.dp))
            }
        }
    }
    editing?.let { a ->
        AccountDialog(a, onSave = { scope.launch { app.db.accounts().upsert(it) }; editing = null },
            onDelete = if (a.id != 0L) ({
                scope.launch {
                    app.db.expenses().clearAccount(a.id); app.db.payees().clearAccount(a.id); app.db.recurring().deleteEmisFor(a.id); app.db.recurring().clearAccount(a.id); app.db.accounts().delete(a)
                    if (settings?.defaultAccountId == a.id) app.settings.setDefaultAccount(null)
                }
                editing = null
            }) else null,
            onDismiss = { editing = null },
            otherCardLimits = cards.filter { it.id != a.id }.sumOf { it.limitPaise ?: 0 }, totalLimit = total)
    }
    if (editTotal) TotalLimitDialog(total, cards.sumOf { it.limitPaise ?: 0 }, onSave = { v -> scope.launch { app.settings.setCreditLimitTotal(v) }; editTotal = false }) { editTotal = false }
}

@Composable
private fun Heading(text: String) {
    Text(text, style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 24.dp, bottom = 8.dp))
}

@Composable
private fun AccountRow(title: String, subtitle: String, flow: AccountFlow? = null, showLine: Boolean = true, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
            if (showLine) flow?.let { Text(it.line(), style = MaterialTheme.typography.bodySmall, color = K.inkMuted) }
        }
        flow?.let { Text(Money.format(it.net, sign = it.net > 0), style = Amount.row, color = if (it.net >= 0) K.positive else K.negative) }
        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = K.inkMuted)
    }
}

/** One account's month: what went out and what came in. */
private data class AccountFlow(val spent: Long, val received: Long) {
    val net: Long get() = received - spent
    fun line(): String = listOfNotNull(
        if (spent > 0) "Spent ${Money.format(spent)}" else null,
        if (received > 0) "received ${Money.format(received)}" else null,
    ).joinToString(" · ").replaceFirstChar { it.uppercase() }
}

@Composable
private fun TotalLimitDialog(current: Long?, cardLimits: Long, onSave: (Long?) -> Unit, onDismiss: () -> Unit) {
    var text by remember { mutableStateOf(current?.let { Money.inputText(it) } ?: "") }
    val v = Money.parseInput(text)
    val tooLow = v != null && v < cardLimits
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Total credit limit") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The most you can owe across all your cards. Each card's limit is checked against it.",
                    style = MaterialTheme.typography.bodyMedium, color = K.inkMuted)
                OutlinedTextField(text, { t -> text = t.filter { it.isDigit() } }, prefix = { Text(Money.symbol + " ") }, singleLine = true,
                    isError = tooLow, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = if (tooLow) ({ Text("Your card limits already add up to ${Money.format(cardLimits)}") }) else null)
            }
        },
        confirmButton = { TextButton(enabled = !tooLow, onClick = { onSave(v) }) { Text("Save") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

// ------------------------------------------------------------------ one card

@Composable
fun CardScreen(id: Long, onBack: () -> Unit, onOpen: (String) -> Unit) {
    val app = LocalContext.current.app
    val scope = rememberCoroutineScope()
    val accounts by remember { app.db.accounts().observeAll() }.collectAsState(emptyList())
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val rules by remember { app.db.recurring().observeAll() }.collectAsState(emptyList())
    val settings by app.settings.flow.collectAsState(null)
    val card = accounts.firstOrNull { it.id == id }
    var edit by remember { mutableStateOf(false) }
    var emi by remember { mutableStateOf<RecurringRule?>(null) }
    // The past bill opened to show its entries.
    var shown by remember { mutableStateOf<LocalDate?>(null) }

    Scaffold(containerColor = K.background, topBar = {
        KTopBar(card?.displayName() ?: "Card", onBack = onBack) {
            IconButton(onClick = { edit = true }) { Icon(Icons.Rounded.Edit, "Edit card", tint = K.inkMuted) }
        }
    }) { pad ->
        if (card == null) return@Scaffold
        val today = LocalDate.now()
        val sd = card.statementDay
        val open = sd?.let { CardCycle.billFor(today, it, card.dueDay) }
        // This bill and the five before it.
        val bills = remember(open, sd, card.dueDay) {
            if (open == null || sd == null) emptyList() else generateSequence(open) { CardCycle.previous(it, sd, card.dueDay) }.take(6).toList()
        }
        val entries by remember(bills) {
            if (bills.isEmpty()) kotlinx.coroutines.flow.flowOf(emptyList<Expense>())
            else app.db.expenses().forAccount(id, bills.last().fromMillis, bills.first().toMillis)
        }.collectAsState(emptyList())
        fun inBill(b: Bill) = entries.filter { b.contains(dev.sandeep.kanakku.util.Time.dateTime(it.timestamp).toLocalDate()) }
        val emis = rules.filter { it.isEmi && it.accountId == id && it.active }

        LazyColumn(
            Modifier.fillMaxSize().padding(pad),
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
        ) {
            if (open == null) item {
                Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(K.butter).clickable { edit = true }.padding(16.dp)) {
                    Text("Add the statement day", style = MaterialTheme.typography.titleSmall, color = K.ink)
                    Text("Then Kanakku shows what's on each bill and when it's due.", style = MaterialTheme.typography.bodySmall, color = K.ink)
                }
            } else {
                val now = inBill(open).billTotal()
                val last = bills.getOrNull(1)
                val lastTotal = last?.let { inBill(it).billTotal() } ?: 0
                item {
                    Text("${open.name} so far", style = MaterialTheme.typography.labelLarge, color = K.inkMuted)
                    Text(Money.format(now), style = Amount.hero, color = K.ink, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
                    Text("Statement on ${open.statement.format(DAY)} · due ${open.due.format(DAY)}. What you spend after ${open.statement.format(DAY)} goes on the next bill.",
                        style = MaterialTheme.typography.bodySmall, color = K.inkMuted, modifier = Modifier.padding(top = 6.dp))
                }
                card.limitPaise?.let { limit ->
                    // The last bill counts against the limit until its due date (we don't know when you pay it).
                    val used = now + (if (last != null && !today.isAfter(last.due)) lastTotal else 0)
                    item {
                        Column(Modifier.padding(top = 20.dp)) {
                            BudgetBar(used, limit)
                            Text(
                                if (used <= limit) "${Money.format(limit - used)} available of ${Money.format(limit)}"
                                else "${Money.format(used - limit)} over your ${Money.format(limit)} limit",
                                style = MaterialTheme.typography.bodySmall, color = if (used <= limit) K.inkMuted else K.negative,
                                modifier = Modifier.padding(top = 8.dp),
                            )
                        }
                    }
                }
                if (last != null) item {
                    Heading("Last statement")
                    val days = java.time.temporal.ChronoUnit.DAYS.between(today, last.due)
                    val paidKey = dev.sandeep.kanakku.work.Reminders.paidKey(card.id, last.due)
                    val paid = paidKey in (settings?.paidBills ?: emptySet())
                    BillRow(last, lastTotal, when {
                        paid -> "Paid · was due ${last.due.format(DAY)}"
                        days > 1 -> "Due in $days days, on ${last.due.format(DAY)}"
                        days == 1L -> "Due tomorrow"
                        days == 0L -> "Due today"
                        else -> "Was due ${last.due.format(DAY)}"
                    }, highlight = !paid && days in 0..5, open = shown == last.statement) {
                        shown = if (shown == last.statement) null else last.statement
                    }
                    if (shown == last.statement) BillEntries(inBill(last), categories, accounts) { onOpen("edit/$it") }
                    if (lastTotal > 0) TextButton(onClick = {
                        scope.launch {
                            app.settings.markBillPaid(paidKey, !paid)
                            if (!paid) dev.sandeep.kanakku.work.Reminders.cancel(app.context, 4000 + card.id.toInt())
                        }
                    }) { Text(if (paid) "Not paid yet" else "Mark as paid") }
                }

                // ---- EMIs
                item {
                    Row(Modifier.padding(top = 24.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("EMIs", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            val start = today.plusDays(1)
                            emi = RecurringRule(amountPaise = 0, payee = "", accountId = id, isEmi = true, frequency = Frequency.MONTHLY,
                                anchorDay = start.dayOfMonth, nextDueEpochDay = start.toEpochDay(), remaining = 12,
                                categoryId = categories.firstOrNull { it.name.equals("Others", true) }?.id)
                        }) { Text("Add EMI") }
                    }
                }
                if (emis.isEmpty()) item {
                    Text("No EMIs on this card. Each month's instalment is added as an expense on its date, so it lands on that bill.",
                        style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                } else {
                    item {
                        Text("${Money.format(emis.sumOf { it.amountPaise })} a month", style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                    }
                    items(emis, key = { "emi${it.id}" }) { r ->
                        val end = r.lastInstalment()
                        AccountRow(r.payee,
                            "${Money.format(r.amountPaise)} a month · ${r.remaining} left · next ${LocalDate.ofEpochDay(r.nextDueEpochDay).format(DAY)}" +
                                (end?.let { " · ends ${it.format(MONTH_YEAR)}" } ?: "")) { emi = r }
                    }
                }

                // ---- this bill's entries
                val current = inBill(open)
                if (current.isNotEmpty()) {
                    item { Heading("On the ${open.name}") }
                    items(current, key = { it.id }) { e ->
                        ExpenseRow(e, categories, accounts, showDate = true, modifier = Modifier.clickable { onOpen("edit/${e.id}") })
                    }
                }
                if (bills.size > 2) {
                    item { Heading("Earlier bills") }
                    items(bills.drop(2), key = { "bill${it.statement}" }) { b ->
                        BillRow(b, inBill(b).billTotal(), "Statement ${b.statement.format(DAY)} · due ${b.due.format(DAY)}", open = shown == b.statement) {
                            shown = if (shown == b.statement) null else b.statement
                        }
                        if (shown == b.statement) BillEntries(inBill(b), categories, accounts) { onOpen("edit/$it") }
                    }
                }
            }
        }
    }

    if (edit && card != null) {
        val cards = accounts.filter { it.isCard && it.id != card.id }
        AccountDialog(card, onSave = { scope.launch { app.db.accounts().upsert(it) }; edit = false },
            onDelete = {
                scope.launch { app.db.expenses().clearAccount(card.id); app.db.recurring().deleteEmisFor(card.id); app.db.recurring().clearAccount(card.id); app.db.accounts().delete(card) }
                edit = false; onBack()
            },
            onDismiss = { edit = false },
            otherCardLimits = cards.sumOf { it.limitPaise ?: 0 }, totalLimit = settings?.creditLimitTotal)
    }
    emi?.let { r ->
        EmiDialog(r, categories,
            onSave = { saved -> scope.launch { app.db.recurring().upsert(saved); Jobs.runRecurring(app) }; emi = null },
            onDelete = if (r.id != 0L) ({ scope.launch { app.db.recurring().delete(r) }; emi = null }) else null,
            onDismiss = { emi = null })
    }
}

@Composable
private fun BillRow(b: Bill, total: Long, subtitle: String, highlight: Boolean = false, open: Boolean = false, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(b.name, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = if (highlight) K.peachStrong else K.inkMuted)
        }
        Text(Money.format(total), style = Amount.row)
        Icon(
            if (open) androidx.compose.material.icons.Icons.Rounded.ExpandLess else androidx.compose.material.icons.Icons.Rounded.ExpandMore,
            if (open) "Hide entries" else "Show entries", tint = K.inkMuted, modifier = Modifier.padding(start = 4.dp),
        )
    }
}

/** A bill's entries, shown under its row. */
@Composable
private fun BillEntries(entries: List<Expense>, categories: List<Category>, accounts: List<Account>, onEdit: (Long) -> Unit) {
    if (entries.isEmpty()) Text("Nothing on this bill.", style = MaterialTheme.typography.bodySmall, color = K.inkMuted,
        modifier = Modifier.padding(bottom = 8.dp))
    entries.forEach { e -> ExpenseRow(e, categories, accounts, showDate = true, modifier = Modifier.clickable { onEdit(e.id) }) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun EmiDialog(initial: RecurringRule, categories: List<Category>, onSave: (RecurringRule) -> Unit, onDelete: (() -> Unit)?, onDismiss: () -> Unit) {
    var r by remember { mutableStateOf(initial) }
    var amount by remember { mutableStateOf(if (initial.amountPaise > 0) Money.inputText(initial.amountPaise) else "") }
    var left by remember { mutableStateOf(initial.remaining?.toString() ?: "") }
    var pickDate by remember { mutableStateOf(false) }
    var catMenu by remember { mutableStateOf(false) }
    val count = left.toIntOrNull()?.takeIf { it in 1..600 }
    val valid = Money.parseInput(amount) != null && r.payee.isNotBlank() && count != null
    val next = LocalDate.ofEpochDay(r.nextDueEpochDay)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (initial.id == 0L) "New EMI" else "EMI") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(r.payee, { r = r.copy(payee = it) }, label = { Text("What it's for (phone, laptop…)") }, singleLine = true)
                OutlinedTextField(amount, { amount = it.filter { c -> c.isDigit() || c == '.' } }, label = { Text("Each month") },
                    prefix = { Text(Money.symbol + " ") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), singleLine = true)
                OutlinedTextField(left, { left = it.filter { c -> c.isDigit() }.take(3) }, label = { Text("Instalments left") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true,
                    supportingText = { Text("Only ones not yet charged. Past ones aren't added again.") })
                Text("Next instalment: " + next.format(DateTimeFormatter.ofPattern("EEE, d MMM yyyy")),
                    color = K.mintStrong, modifier = Modifier.clickable { pickDate = true }.padding(vertical = 6.dp))
                if (count != null) {
                    val end = r.copy(remaining = count).lastInstalment()
                    Text("Last one ${end?.format(DateTimeFormatter.ofPattern("d MMM yyyy"))}", style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                }
                Box {
                    Text("Category: " + (categories.firstOrNull { it.id == r.categoryId }?.name ?: "Pick one"),
                        color = K.mintStrong, modifier = Modifier.clickable { catMenu = true }.padding(vertical = 6.dp))
                    DropdownMenu(catMenu, { catMenu = false }, Modifier.heightIn(max = 280.dp)) {
                        categories.forEach { c -> DropdownMenuItem({ Text(c.name) }, { r = r.copy(categoryId = c.id); catMenu = false }) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid && r.categoryId != null, onClick = {
                onSave(r.copy(amountPaise = Money.parseInput(amount)!!, payee = r.payee.trim(), remaining = count, active = true, type = TxType.DEBIT))
            }) { Text("Save") }
        },
        dismissButton = {
            Row {
                if (onDelete != null) TextButton(onClick = onDelete) { Text("Delete", color = K.negative) }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
    if (pickDate) {
        val state = rememberDatePickerState(next.atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli())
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
            dismissButton = { TextButton(onClick = { pickDate = false }) { Text("Cancel") } },
        ) { DatePicker(state) }
    }
}
