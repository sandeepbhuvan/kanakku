package dev.sandeep.kanakku.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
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
import java.time.LocalDate
import kotlinx.coroutines.launch
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalFoundationApi::class, ExperimentalMaterial3Api::class)
@Composable
fun ExpensesScreen(
    month: YearMonth,
    onMonth: (YearMonth) -> Unit,
    categoryFilter: Long?,
    onCategoryFilter: (Long?) -> Unit,
    padding: PaddingValues,
    onDelete: (Expense) -> Unit,
    onAdd: () -> Unit,
    onEdit: (Long) -> Unit,
) {
    val ctx = LocalContext.current
    val app = ctx.app
    val (from, to) = remember(month) { Time.monthRange(month) }
    val all by remember(month) { app.db.expenses().between(from, to) }.collectAsState(emptyList())
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val accounts by remember { app.db.accounts().observeAll() }.collectAsState(emptyList())
    var byCategory by remember { mutableStateOf(false) }
    var typeFilter by remember { mutableStateOf<TxType?>(null) }
    var accountFilter by remember { mutableStateOf<Long?>(null) }
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var sheet by remember { mutableStateOf(false) }
    // The one row swiped open to show Delete.
    var openId by remember { mutableStateOf<Long?>(null) }
    var refreshing by remember { mutableStateOf(false) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val q = query.trim()
    val list = all.filter { e ->
        (typeFilter == null || e.type == typeFilter) &&
            (accountFilter == null || e.accountId == accountFilter) &&
            (categoryFilter == null || (if (categoryFilter == -1L) e.categoryId == null else e.categoryId == categoryFilter)) &&
            (q.isEmpty() || matches(e, q, categories))
    }
    val filters = listOfNotNull(typeFilter, accountFilter, categoryFilter).size + (if (byCategory) 1 else 0)

    androidx.compose.material3.pulltorefresh.PullToRefreshBox(
        isRefreshing = refreshing,
        onRefresh = {
            refreshing = true
            scope.launch {
                runCatching { app.refresh() }
                refreshing = false
            }
        },
        modifier = Modifier.fillMaxSize().background(K.background).padding(top = padding.calculateTopPadding()),
    ) {
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 12.dp, bottom = padding.calculateBottomPadding() + 24.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MonthHeader(month, onMonth)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { searching = !searching; if (!searching) query = "" }) {
                    Icon(if (searching) Icons.Rounded.Close else Icons.Rounded.Search, if (searching) "Close search" else "Search", tint = K.inkMuted)
                }
                IconButton(onClick = { sheet = true }) {
                    BadgedBox(badge = { if (filters > 0) Badge(containerColor = K.mintStrong, contentColor = K.onMintStrong) { Text("$filters") } }) {
                        Icon(Icons.Rounded.FilterList, "Filters", tint = K.inkMuted)
                    }
                }
                IconButton(onClick = onAdd) { Icon(Icons.Rounded.Add, "Type an expense", tint = K.inkMuted) }
            }
        }
        if (searching) item {
            val focus = remember { FocusRequester() }
            LaunchedEffect(Unit) { focus.requestFocus() }
            OutlinedTextField(
                query, { query = it }, placeholder = { Text("Payee, note, category or amount") }, singleLine = true,
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                shape = MaterialTheme.shapes.medium,
                colors = OutlinedTextFieldDefaults.colors(unfocusedContainerColor = K.surface, focusedContainerColor = K.surface, unfocusedBorderColor = K.outline),
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp).focusRequester(focus),
            )
        }
        // Active filters as removable chips, so it's clear why the list is short.
        if (filters > 0) item {
            LazyRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (categoryFilter != null) item {
                    RemovableChip(categories.firstOrNull { it.id == categoryFilter }?.name ?: "Uncategorised") { onCategoryFilter(null) }
                }
                typeFilter?.let { t -> item { RemovableChip(if (t == TxType.DEBIT) "Spent" else "Received") { typeFilter = null } } }
                accountFilter?.let { id -> item { RemovableChip(accounts.firstOrNull { it.id == id }?.displayName() ?: "Account") { accountFilter = null } } }
                if (byCategory) item { RemovableChip("By category") { byCategory = false } }
            }
        }
        if (list.isEmpty()) item {
            Text(
                if (q.isNotEmpty() || filters > 0) "Nothing matches. Try another search or clear the filters."
                else "No entries this month. Tap the mic and say what you spent.",
                color = K.inkMuted, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 32.dp),
            )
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
                Row(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 4.dp)) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = K.inkMuted, modifier = Modifier.weight(1f))
                    Text(buildString {
                        if (out > 0) append(Money.format(out))
                        if (inc > 0) { if (out > 0) append("  "); append(Money.format(inc, sign = true)) }
                    }, style = MaterialTheme.typography.labelLarge, color = K.inkMuted)
                }
            }
            items(rows, key = { it.id }) { e ->
                SwipeToReveal(
                    open = openId == e.id,
                    onOpenChange = { o -> openId = if (o) e.id else if (openId == e.id) null else openId },
                    onDelete = { openId = null; onDelete(e) },
                ) {
                    ExpenseRow(e, categories, accounts, showDate = byCategory,
                        modifier = Modifier.combinedClickable(
                            onClick = { if (openId != null) openId = null else onEdit(e.id) },
                            onLongClick = { openId = e.id },
                        ))
                }
            }
        }
    }

    }

    // Fully open, so dragging inside scrolls the chips instead of pulling the sheet down.
    if (sheet) ModalBottomSheet(
        onDismissRequest = { sheet = false }, containerColor = K.surface,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        FilterSheet(
            byCategory, { byCategory = it }, typeFilter, { typeFilter = it }, accountFilter, { accountFilter = it }, accounts,
            categoryFilter, onCategoryFilter, categories,
            onClear = { byCategory = false; typeFilter = null; accountFilter = null; onCategoryFilter(null) },
        )
    }
}

private fun matches(e: Expense, q: String, categories: List<Category>): Boolean {
    val cat = categories.firstOrNull { it.id == e.categoryId }?.name.orEmpty()
    val digits = q.filter { it.isDigit() }
    return e.payee.contains(q, true) || e.note.contains(q, true) || cat.contains(q, true) ||
        (digits.isNotEmpty() && digits == q.replace(",", "").replace(Money.symbol, "").trim() && (e.amountPaise / 100).toString().startsWith(digits))
}

@Composable
private fun RemovableChip(text: String, onRemove: () -> Unit) {
    InputChip(selected = true, onClick = onRemove, label = { Text(text) },
        trailingIcon = { Icon(Icons.Rounded.Close, "Remove $text filter", Modifier.padding(start = 2.dp)) })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FilterSheet(
    byCategory: Boolean, onByCategory: (Boolean) -> Unit,
    type: TxType?, onType: (TxType?) -> Unit,
    account: Long?, onAccount: (Long?) -> Unit, accounts: List<Account>,
    category: Long?, onCategory: (Long?) -> Unit, categories: List<Category>,
    onClear: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().verticalScroll(androidx.compose.foundation.rememberScrollState()).navigationBarsPadding().padding(start = 24.dp, end = 24.dp, bottom = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Filters", style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("Clear all") }
        }
        SheetLabel("Show")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(type == null, { onType(null) }, { Text("Everything") })
            FilterChip(type == TxType.DEBIT, { onType(TxType.DEBIT) }, { Text("Spent") })
            FilterChip(type == TxType.CREDIT, { onType(TxType.CREDIT) }, { Text("Received") })
        }
        SheetLabel("Group by")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(!byCategory, { onByCategory(false) }, { Text("Day") })
            FilterChip(byCategory, { onByCategory(true) }, { Text("Category") })
        }
        if (accounts.isNotEmpty()) {
            SheetLabel("Account")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(account == null, { onAccount(null) }, { Text("All") })
                accounts.forEach { a -> FilterChip(account == a.id, { onAccount(if (account == a.id) null else a.id) }, { Text(a.displayName()) }) }
            }
        }
        SheetLabel("Category")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(category == null, { onCategory(null) }, { Text("All") })
            categories.forEach { c -> FilterChip(category == c.id, { onCategory(if (category == c.id) null else c.id) }, { Text(c.name) }) }
        }
    }
}

@Composable
private fun SheetLabel(text: String) =
    Text(text, style = MaterialTheme.typography.labelLarge, color = K.inkMuted, modifier = Modifier.padding(top = 12.dp))

fun dayLabel(d: LocalDate): String = when (d) {
    LocalDate.now() -> "Today"
    LocalDate.now().minusDays(1) -> "Yesterday"
    else -> d.format(DateTimeFormatter.ofPattern(if (d.year == LocalDate.now().year) "EEEE, d MMMM" else "EEEE, d MMMM yyyy"))
}

/** One entry as a flat row: no card, so a long list stays calm. The background hides the swipe's Delete button. */
@Composable
fun ExpenseRow(e: Expense, categories: List<Category>, accounts: List<Account>, showDate: Boolean, modifier: Modifier = Modifier) {
    val c = categories.firstOrNull { it.id == e.categoryId }
    val dt = Time.dateTime(e.timestamp)
    Row(
        Modifier.fillMaxWidth().background(K.background).then(modifier).heightIn(min = 64.dp).padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        CategoryBadge(c)
        Column(Modifier.weight(1f)) {
            Text(e.payee.ifBlank { c?.name ?: "Expense" }, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val sub = buildList {
                val time = dt.format(DateTimeFormatter.ofPattern("h:mm a"))
                val day = when (dt.toLocalDate()) {
                    LocalDate.now() -> "Today"
                    LocalDate.now().minusDays(1) -> "Yesterday"
                    else -> dt.format(DateTimeFormatter.ofPattern("d MMM"))
                }
                add(if (showDate) "$day, $time" else time)
                accounts.firstOrNull { it.id == e.accountId }?.let { add(it.displayName()) }
                when (e.source) {
                    Source.VOICE_AI, Source.VOICE_OFFLINE -> add("voice")
                    Source.SMS -> add("SMS")
                    Source.RECURRING -> add("recurring")
                    Source.IMPORT -> add("imported")
                    else -> {}
                }
                if (e.photoPath != null) add("photo")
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
