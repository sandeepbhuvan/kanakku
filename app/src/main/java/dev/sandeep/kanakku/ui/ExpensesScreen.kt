package dev.sandeep.kanakku.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.Account
import dev.sandeep.kanakku.data.Category
import dev.sandeep.kanakku.data.Expense
import dev.sandeep.kanakku.data.Source
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.ui.theme.Amount
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.util.Time
import dev.sandeep.kanakku.widget.Widgets
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun ExpensesScreen(
    month: YearMonth,
    onMonth: (YearMonth) -> Unit,
    categoryFilter: Long?,
    onCategoryFilter: (Long?) -> Unit,
    padding: PaddingValues,
    snackbar: SnackbarHostState,
    onEdit: (Long) -> Unit,
) {
    val ctx = LocalContext.current
    val app = ctx.app
    val scope = rememberCoroutineScope()
    val (from, to) = remember(month) { Time.monthRange(month) }
    val all by remember(month) { app.db.expenses().between(from, to) }.collectAsState(emptyList())
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val accounts by remember { app.db.accounts().observeAll() }.collectAsState(emptyList())
    var byCategory by remember { mutableStateOf(false) }
    var typeFilter by remember { mutableStateOf<TxType?>(null) }
    var accountFilter by remember { mutableStateOf<Long?>(null) }
    var confirmDelete by remember { mutableStateOf<Expense?>(null) }

    val list = all.filter { e ->
        (typeFilter == null || e.type == typeFilter) &&
            (accountFilter == null || e.accountId == accountFilter) &&
            (categoryFilter == null || (if (categoryFilter == -1L) e.categoryId == null else e.categoryId == categoryFilter))
    }

    LazyColumn(
        Modifier.fillMaxSize().background(K.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 96.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Expenses", style = MaterialTheme.typography.headlineSmall)
                Spacer(Modifier.weight(1f))
                MonthPicker(month, onMonth)
            }
        }
        item {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                item { FilterChip(byCategory, { byCategory = !byCategory }, { Text("Group by category") }) }
                item { FilterChip(typeFilter == TxType.DEBIT, { typeFilter = if (typeFilter == TxType.DEBIT) null else TxType.DEBIT }, { Text("Spent") }) }
                item { FilterChip(typeFilter == TxType.CREDIT, { typeFilter = if (typeFilter == TxType.CREDIT) null else TxType.CREDIT }, { Text("Received") }) }
                if (categoryFilter != null) item {
                    FilterChip(true, { onCategoryFilter(null) }, { Text((categories.firstOrNull { it.id == categoryFilter }?.name ?: "Uncategorised") + "  ✕") })
                }
                items(accounts) { a -> FilterChip(accountFilter == a.id, { accountFilter = if (accountFilter == a.id) null else a.id }, { Text(a.displayName()) }) }
            }
        }
        if (list.isEmpty()) item {
            Text("No entries here. Use the mic, the + button, or import your bank SMS.", color = K.inkMuted, modifier = Modifier.padding(vertical = 24.dp))
        }
        val groups: List<Pair<String, List<Expense>>> = if (byCategory) {
            list.groupBy { it.categoryId }.entries.sortedByDescending { g -> g.value.sumOf { it.amountPaise } }
                .map { (id, v) -> (categories.firstOrNull { it.id == id }?.name ?: "Uncategorised") to v }
        } else {
            list.groupBy { Time.dateTime(it.timestamp).toLocalDate() }.entries.sortedByDescending { it.key }
                .map { (d, v) -> dayLabel(d) to v }
        }
        groups.forEach { (label, rows) ->
            item(key = "h_$label") {
                val out = rows.filter { it.type == TxType.DEBIT }.sumOf { it.amountPaise }
                val inc = rows.filter { it.type == TxType.CREDIT }.sumOf { it.amountPaise }
                Row(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = K.inkMuted, modifier = Modifier.weight(1f))
                    Text(buildString {
                        if (out > 0) append("−").append(Money.format(out))
                        if (inc > 0) { if (out > 0) append("  "); append(Money.format(inc, sign = true)) }
                    }, style = MaterialTheme.typography.labelLarge, color = K.inkMuted)
                }
            }
            items(rows, key = { it.id }) { e ->
                ExpenseRow(e, categories, accounts, showDate = byCategory,
                    modifier = Modifier.combinedClickable(onClick = { onEdit(e.id) }, onLongClick = { confirmDelete = e }))
            }
        }
    }

    confirmDelete?.let { e ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Delete this entry?") },
            text = { Text("${e.payee.ifBlank { "Entry" }} · ${Money.format(e.amountPaise)}") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = null
                    scope.launch {
                        app.db.expenses().delete(e)
                        Widgets.refresh(ctx)
                        val r = snackbar.showSnackbar("Deleted", "Undo", duration = SnackbarDuration.Short)
                        if (r == SnackbarResult.ActionPerformed) { app.db.expenses().insert(e); Widgets.refresh(ctx) }
                    }
                }) { Text("Delete", color = K.negative) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("Cancel") } },
        )
    }
}

fun dayLabel(d: LocalDate): String = when (d) {
    LocalDate.now() -> "Today"
    LocalDate.now().minusDays(1) -> "Yesterday"
    else -> d.format(DateTimeFormatter.ofPattern("EEEE, d MMMM"))
}

@Composable
fun ExpenseRow(e: Expense, categories: List<Category>, accounts: List<Account>, showDate: Boolean, modifier: Modifier = Modifier) {
    val c = categories.firstOrNull { it.id == e.categoryId }
    val dt = Time.dateTime(e.timestamp)
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(K.surface).then(modifier).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CategoryBadge(c)
        Column(Modifier.weight(1f)) {
            Text(e.payee.ifBlank { c?.name ?: "Expense" }, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildList {
                add(if (showDate) dt.format(DateTimeFormatter.ofPattern("d MMM, h:mm a")) else dt.format(DateTimeFormatter.ofPattern("h:mm a")))
                accounts.firstOrNull { it.id == e.accountId }?.let { add(it.displayName()) }
                when (e.source) {
                    Source.VOICE_AI, Source.VOICE_OFFLINE -> add("voice")
                    Source.SMS -> add("SMS")
                    Source.RECURRING -> add("recurring")
                    Source.IMPORT -> add("imported")
                    else -> {}
                }
                if (e.aiSuggestion != null) add("AI correction waiting")
            }.joinToString(" · ")
            Text(sub, style = MaterialTheme.typography.bodySmall, color = if (e.aiSuggestion != null) K.lavenderStrong else K.inkMuted,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            if (e.type == TxType.CREDIT) Money.format(e.amountPaise, sign = true) else Money.format(e.amountPaise),
            style = Amount.row, color = if (e.type == TxType.CREDIT) K.positive else K.ink,
        )
    }
}
