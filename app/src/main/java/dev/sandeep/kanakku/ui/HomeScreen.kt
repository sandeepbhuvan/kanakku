package dev.sandeep.kanakku.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.AppSettings
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.ui.theme.Amount
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import java.time.LocalDate
import java.time.YearMonth

/**
 * Home: this month's spending as plain text at the top, one card with the category donut,
 * and the last few entries. The full breakdown and budgets are one tap away.
 */
@Composable
fun HomeScreen(
    month: YearMonth,
    onMonth: (YearMonth) -> Unit,
    settings: AppSettings,
    padding: PaddingValues,
    onCategory: (Long?) -> Unit,
    onAllExpenses: () -> Unit,
    onEdit: (Long) -> Unit,
    onOpen: (String) -> Unit,
) {
    val app = LocalContext.current.app
    val (from, to) = remember(month) { dev.sandeep.kanakku.util.Time.monthRange(month) }
    val totals by remember(month) { app.db.expenses().totals(from, to) }.collectAsState(emptyList())
    val entries by remember(month) { app.db.expenses().between(from, to) }.collectAsState(emptyList())
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val accounts by remember { app.db.accounts().observeAll() }.collectAsState(emptyList())
    val budgets by remember { app.db.budgets().observeAll() }.collectAsState(emptyList())

    val spent = totals.filter { it.type == TxType.DEBIT }.sumOf { it.totalPaise }
    val received = totals.filter { it.type == TxType.CREDIT }.sumOf { it.totalPaise }
    val net = received - spent
    val byCat = totals.filter { it.type == TxType.DEBIT }.groupBy { it.categoryId }
        .mapValues { (_, v) -> v.sumOf { it.totalPaise } }
        .entries.sortedByDescending { it.value }
    val overall = budgets.firstOrNull { it.categoryId == null }
    val today = LocalDate.now()
    val isNow = month == YearMonth.from(today)
    // Last month, for "by this day" comparisons; only for the current month.
    val (lastFrom, lastTo) = remember(month) { dev.sandeep.kanakku.util.Time.monthRange(month.minusMonths(1)) }
    val lastMonth by remember(month) { app.db.expenses().between(lastFrom, lastTo) }.collectAsState(emptyList())
    val compare = if (isNow) dev.sandeep.kanakku.util.Compare.of(entries, lastMonth, month, today.dayOfMonth) else null
    val daily = if (isNow) dev.sandeep.kanakku.util.DailyBudget.of(today, overall?.amountPaise, entries) else null

    LazyColumn(
        Modifier.fillMaxSize().background(K.background),
        contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = padding.calculateTopPadding() + 12.dp, bottom = padding.calculateBottomPadding() + 24.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                MonthHeader(month, onMonth)
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { onOpen("edit/0") }) { Icon(Icons.Rounded.Add, "Type an expense", tint = K.inkMuted) }
            }
        }
        if (!settings.hasApiKey) item {
            Row(
                Modifier.padding(top = 12.dp).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(K.butter)
                    .clickable { onOpen("apikey") }.padding(16.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Rounded.Key, null, tint = K.butterStrong)
                Column(Modifier.weight(1f)) {
                    Text("Add your free Gemini key", style = MaterialTheme.typography.titleSmall, color = K.ink)
                    Text("Voice works offline, but Gemini understands Indian languages and mixed speech far better.",
                        style = MaterialTheme.typography.bodySmall, color = K.ink)
                }
            }
        }

        // ---- totals, as text
        item {
            Column(Modifier.padding(top = 24.dp).clickable(onClickLabel = "See all expenses") { onAllExpenses() }) {
                Text("Spent this month", style = MaterialTheme.typography.labelLarge, color = K.inkMuted)
                Text(Money.format(spent), style = Amount.hero, color = K.ink, maxLines = 1, modifier = Modifier.padding(top = 2.dp))
            }
        }
        if (overall != null) item {
            val left = overall.amountPaise - spent
            val daysLeft = if (isNow) month.lengthOfMonth() - today.dayOfMonth + 1 else null
            Column(Modifier.padding(top = 14.dp)) {
                BudgetBar(spent, overall.amountPaise)
                Text(
                    buildString {
                        append(if (left >= 0) "${Money.format(left)} left of ${Money.format(overall.amountPaise)}" else "${Money.format(-left)} over your ${Money.format(overall.amountPaise)} budget")
                        val perDay = daily?.perDay
                        if (daysLeft != null && perDay != null && left > 0)
                            append(" · ${Money.format(perDay)} a day for $daysLeft ${if (daysLeft == 1) "day" else "days"}")
                        else if (daysLeft != null) append(" · $daysLeft ${if (daysLeft == 1) "day" else "days"} to go")
                    },
                    style = MaterialTheme.typography.bodySmall, color = if (left >= 0) K.inkMuted else K.negative,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        }
        if (overall == null && daily != null && spent > 0) item {
            Text("Avg ${Money.format(daily.average)} a day this month", style = MaterialTheme.typography.bodySmall, color = K.inkMuted,
                modifier = Modifier.padding(top = 6.dp))
        }
        item {
            Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(32.dp)) {
                Stat("Received", Money.format(received), K.ink)
                Stat("Net", Money.format(net, sign = net > 0), if (net >= 0) K.positive else K.negative)
            }
        }
        compare?.let { c ->
            val lastName = month.minusMonths(1).format(java.time.format.DateTimeFormatter.ofPattern("MMMM"))
            item {
                Column(Modifier.padding(top = 14.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        when {
                            c.diff == 0L -> "Same as by this day in $lastName"
                            c.diff < 0 -> "${Money.format(-c.diff)} less than by this day in $lastName"
                            else -> "${Money.format(c.diff)} more than by this day in $lastName"
                        },
                        style = MaterialTheme.typography.bodySmall, color = if (c.diff > 0) K.negative else K.inkMuted,
                    )
                    c.mover?.let { m ->
                        val name = categories.firstOrNull { it.id == m.categoryId }?.name ?: "Uncategorised"
                        Text("$name is ${if (m.percent > 0) "up" else "down"} ${kotlin.math.abs(m.percent)}% on $lastName",
                            style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                    }
                }
            }
        }

        // ---- where it went
        item {
            Column(
                Modifier.padding(top = 28.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(K.surface)
                    .clickable(onClickLabel = "See all categories") { onOpen("breakdown") }.padding(20.dp),
            ) {
                if (byCat.isEmpty()) {
                    Text("Nothing spent yet", style = MaterialTheme.typography.titleSmall)
                    Text("Tap the mic and say what you spent, in any language.", style = MaterialTheme.typography.bodyMedium,
                        color = K.inkMuted, modifier = Modifier.padding(top = 4.dp))
                } else {
                    // The four biggest categories; the rest share one grey slice.
                    val top = byCat.take(if (byCat.size > 4) 3 else 4)
                    val rest = byCat.drop(top.size)
                    val rows = top.map { (id, v) ->
                        val c = categories.firstOrNull { it.id == id }
                        Triple(c?.name ?: "Uncategorised", v, c?.tint(K.dark) ?: K.outline)
                    } + (if (rest.isNotEmpty()) listOf(Triple("${rest.size} more", rest.sumOf { it.value }, K.outline)) else emptyList())
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                        Donut(rows.map { Slice(it.second, it.third) }, Modifier.size(112.dp), thickness = 14.dp)
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            rows.forEach { (name, v, color) ->
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.size(8.dp).clip(CircleShape).background(color))
                                    Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                    Text("${if (spent > 0) v * 100 / spent else 0}%", style = Amount.row.copy(fontSize = MaterialTheme.typography.bodyMedium.fontSize), color = K.inkMuted)
                                }
                            }
                        }
                    }
                    Row(Modifier.padding(top = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("All categories and budgets", style = MaterialTheme.typography.labelLarge, color = K.mintStrong)
                        Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, null, tint = K.mintStrong, modifier = Modifier.size(18.dp))
                    }
                }
            }
        }

        // ---- recent
        if (entries.isNotEmpty()) {
            item {
                Row(Modifier.padding(top = 28.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Recent", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    Text("See all", style = MaterialTheme.typography.labelLarge, color = K.mintStrong,
                        modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable { onAllExpenses() }.heightIn(min = 40.dp).padding(horizontal = 8.dp, vertical = 10.dp))
                }
            }
            items(entries.take(3), key = { it.id }) { e ->
                ExpenseRow(e, categories, accounts, showDate = true, modifier = Modifier.clickable { onEdit(e.id) })
            }
        }
    }
}

@Composable
private fun Stat(label: String, value: String, color: Color) {
    Column {
        Text(label, style = MaterialTheme.typography.labelLarge, color = K.inkMuted)
        Text(value, style = Amount.tile.copy(fontSize = MaterialTheme.typography.titleLarge.fontSize), color = color, maxLines = 1)
    }
}
