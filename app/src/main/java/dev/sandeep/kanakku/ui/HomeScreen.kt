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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.foundation.combinedClickable
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.Sms
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.AppSettings
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.ui.theme.Amount
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.util.Time
import java.time.YearMonth

@Composable
fun HomeScreen(
    month: YearMonth,
    onMonth: (YearMonth) -> Unit,
    settings: AppSettings,
    padding: PaddingValues,
    onCategory: (Long?) -> Unit,
    onOpen: (String) -> Unit,
) {
    val app = LocalContext.current.app
    val (from, to) = remember(month) { Time.monthRange(month) }
    val totals by remember(month) { app.db.expenses().totals(from, to) }.collectAsState(emptyList())
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val budgets by remember { app.db.budgets().observeAll() }.collectAsState(emptyList())

    val spent = totals.filter { it.type == TxType.DEBIT }.sumOf { it.totalPaise }
    val received = totals.filter { it.type == TxType.CREDIT }.sumOf { it.totalPaise }
    val net = received - spent
    val byCat = totals.filter { it.type == TxType.DEBIT }.groupBy { it.categoryId }
        .mapValues { (_, v) -> v.sumOf { it.totalPaise } to v.sumOf { it.count } }
        .entries.sortedByDescending { it.value.first }
    val overall = budgets.firstOrNull { it.categoryId == null }

    LazyColumn(
        Modifier.fillMaxSize().background(K.background),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = padding.calculateTopPadding() + 8.dp, bottom = padding.calculateBottomPadding() + 96.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("കണക്ക്", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = K.mintStrong)
                Spacer(Modifier.weight(1f))
                MonthPicker(month, onMonth)
            }
        }
        if (!settings.hasApiKey) item {
            KCard(color = K.butter, onClick = { onOpen("apikey") }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.Key, null, tint = K.butterStrong)
                    Column {
                        Text("Add your Gemini key", style = MaterialTheme.typography.titleSmall, color = K.ink)
                        Text("Voice works offline without it, but Gemini understands Malayalam and mixed speech far better.",
                            style = MaterialTheme.typography.bodySmall, color = K.ink)
                    }
                }
            }
        }
        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Tile("Spent", Money.format(spent), K.surface, K.ink, Modifier.weight(1f))
                Tile("Received", Money.format(received), K.surface, K.ink, Modifier.weight(1f))
            }
        }
        item {
            val pos = net >= 0
            Tile("Net this month (received − spent)", Money.format(net, sign = pos && net != 0L),
                if (pos) K.positiveContainer else K.negativeContainer, if (pos) K.positive else K.negative, Modifier.fillMaxWidth(), big = true)
        }
        if (overall != null) item {
            KCard {
                Row {
                    Text("Monthly budget", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                    Text("${Money.format(spent)} of ${Money.format(overall.amountPaise)}", style = MaterialTheme.typography.bodyMedium, color = K.inkMuted)
                }
                VSpace(8.dp)
                BudgetBar(spent, overall.amountPaise)
                val left = overall.amountPaise - spent
                VSpace(6.dp)
                Text(if (left >= 0) "${Money.format(left)} left" else "${Money.format(-left)} over budget",
                    color = if (left >= 0) K.inkMuted else K.negative, style = MaterialTheme.typography.bodySmall)
            }
        }
        item {
            KCard {
                Text("Where it went", style = MaterialTheme.typography.titleMedium)
                VSpace(12.dp)
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    Donut(
                        byCat.map { (id, v) -> Slice(v.first, categories.firstOrNull { it.id == id }?.tint(K.dark) ?: K.outline) },
                        Modifier.size(180.dp),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Spent", style = MaterialTheme.typography.labelMedium, color = K.inkMuted)
                            Text(Money.format(spent), style = Amount.tile, color = K.ink)
                        }
                    }
                }
                if (byCat.isEmpty()) {
                    VSpace(12.dp)
                    Text("Nothing spent this month yet. Tap the mic and say what you spent.", color = K.inkMuted,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        items(byCat, key = { it.key ?: -1L }) { (id, v) ->
            val c = categories.firstOrNull { it.id == id }
            val budget = budgets.firstOrNull { it.categoryId != null && it.categoryId == id }
            KCard(onClick = { onCategory(id ?: -1L) }) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CategoryBadge(c)
                    Column(Modifier.weight(1f)) {
                        Text(c?.name ?: "Uncategorised", style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text("${v.second} ${if (v.second == 1) "entry" else "entries"} · ${if (spent > 0) (v.first * 100 / spent) else 0}%",
                            style = MaterialTheme.typography.bodySmall, color = K.inkMuted)
                    }
                    Text(Money.format(v.first), style = Amount.row)
                }
                if (budget != null) {
                    VSpace(10.dp)
                    BudgetBar(v.first, budget.amountPaise, color = c?.tint(K.dark) ?: K.mintStrong)
                    VSpace(4.dp)
                    Text("Budget ${Money.format(budget.amountPaise)}", style = MaterialTheme.typography.labelSmall, color = K.inkMuted)
                }
            }
        }
    }
}

@Composable
private fun Tile(label: String, value: String, bg: Color, fg: Color, modifier: Modifier, big: Boolean = false) {
    KCard(modifier, color = bg) {
        Text(label, style = MaterialTheme.typography.labelMedium, color = if (bg == K.surface) K.inkMuted else K.ink)
        Text(value, style = if (big) Amount.hero else Amount.tile, color = fg, maxLines = 1)
    }
}

/** The big mic with a small floating + above it. Long-press the mic to type instead. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun MicAndAdd(onMic: () -> Unit, onAdd: () -> Unit) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Box(
            Modifier.size(52.dp).clip(CircleShape).background(K.mint).clickable(onClick = onAdd),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Add, "Type an expense", tint = K.ink, modifier = Modifier.size(26.dp)) }
        Box(
            Modifier.size(68.dp).clip(CircleShape).background(K.mintStrong)
                .combinedClickable(onClick = onMic, onLongClick = onAdd, onLongClickLabel = "Type an expense"),
            contentAlignment = Alignment.Center,
        ) { Icon(Icons.Rounded.Mic, "Record an expense", tint = K.onMintStrong, modifier = Modifier.size(32.dp)) }
    }
}
