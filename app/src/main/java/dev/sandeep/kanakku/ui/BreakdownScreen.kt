package dev.sandeep.kanakku.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitTouchSlopOrCancellation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.ui.theme.Amount
import dev.sandeep.kanakku.ui.theme.K
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.util.Time
import java.time.YearMonth
import kotlin.math.cos
import kotlin.math.sin

/** Every category this month: the full donut, each category with its budget, and the unallocated part of the budget. */
@Composable
fun BreakdownScreen(month: YearMonth, onMonth: (YearMonth) -> Unit, onBack: () -> Unit, onCategory: (Long?) -> Unit) {
    val app = LocalContext.current.app
    val (from, to) = remember(month) { Time.monthRange(month) }
    val totals by remember(month) { app.db.expenses().totals(from, to) }.collectAsState(emptyList())
    val categories by remember { app.db.categories().observeAll() }.collectAsState(emptyList())
    val budgets by remember { app.db.budgets().observeAll() }.collectAsState(emptyList())

    val spent = totals.filter { it.type == TxType.DEBIT }.sumOf { it.totalPaise }
    val byCat = totals.filter { it.type == TxType.DEBIT }.groupBy { it.categoryId }
        .mapValues { (_, v) -> v.sumOf { it.totalPaise } to v.sumOf { it.count } }
        .entries.sortedByDescending { it.value.first }
    val overall = budgets.firstOrNull { it.categoryId == null }
    var hover by remember(month) { mutableStateOf<Int?>(null) }
    if (hover != null && hover!! !in byCat.indices) hover = null

    Scaffold(containerColor = K.background, topBar = { KTopBar("Categories", onBack = onBack) }) { pad ->
        LazyColumn(
            Modifier.fillMaxSize().padding(pad).pointerInput(Unit) { detectTapGestures { hover = null } },
            contentPadding = PaddingValues(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item { MonthHeader(month, onMonth) }
            item {
                val slices = byCat.map { (id, v) -> Slice(v.first, categories.firstOrNull { it.id == id }?.tint(K.dark) ?: K.outline) }
                val density = LocalDensity.current
                val ringPx = with(density) { 22.dp.toPx() }
                val donutPx = with(density) { 180.dp.toPx() }
                var bubble by remember { mutableStateOf(IntSize.Zero) }
                BoxWithConstraints(Modifier.fillMaxWidth().height(232.dp)) {
                    val w = constraints.maxWidth
                    val h = constraints.maxHeight
                    Donut(
                        slices,
                        Modifier.size(180.dp).align(Alignment.Center)
                            .pointerInput(slices) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    if (sliceAt(down.position, size, ringPx, slices) == null) return@awaitEachGesture
                                    val start = awaitTouchSlopOrCancellation(down.id) { c, _ -> c.consume() } ?: return@awaitEachGesture
                                    hover = sliceAt(start.position, size, ringPx, slices, anyRadius = true)
                                    drag(start.id) { c ->
                                        c.consume()
                                        hover = sliceAt(c.position, size, ringPx, slices, anyRadius = true) ?: hover
                                    }
                                }
                            }
                            .pointerInput(slices) { detectTapGestures { p -> hover = sliceAt(p, size, ringPx, slices) } },
                        selected = hover,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Spent", style = MaterialTheme.typography.labelMedium, color = K.inkMuted)
                            Text(Money.format(spent), style = Amount.tile, color = K.ink)
                        }
                    }
                    hover?.let { i ->
                        val (id, v) = byCat[i]
                        val name = categories.firstOrNull { it.id == id }?.name ?: "Uncategorised"
                        val theta = Math.toRadians(sliceMidAngle(i, slices).toDouble())
                        val rOut = (donutPx - ringPx * 1.4f) / 2f + ringPx
                        val ax = w / 2f + (sin(theta) * rOut).toFloat()
                        val ay = h / 2f - (cos(theta) * rOut).toFloat()
                        val x = (ax - bubble.width / 2f + sin(theta).toFloat() * bubble.width / 2f).toInt().coerceIn(0, (w - bubble.width).coerceAtLeast(0))
                        val y = (ay - bubble.height / 2f - cos(theta).toFloat() * bubble.height / 2f).toInt().coerceIn(0, (h - bubble.height).coerceAtLeast(0))
                        Row(
                            Modifier.offset { IntOffset(x, y) }.onSizeChanged { bubble = it }
                                .clip(RoundedCornerShape(12.dp)).background(K.ink)
                                .pointerInput(Unit) { detectTapGestures { } }
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Box(Modifier.size(10.dp).clip(CircleShape).background(slices[i].color))
                            Column {
                                Text(name, style = MaterialTheme.typography.labelLarge, color = K.background, fontWeight = FontWeight.SemiBold)
                                Text("${Money.format(v.first)} · ${if (spent > 0) v.first * 100 / spent else 0}% · ${v.second} ${if (v.second == 1) "entry" else "entries"}",
                                    style = MaterialTheme.typography.labelSmall, color = K.background)
                            }
                        }
                    }
                }
                Text(
                    if (byCat.isEmpty()) "Nothing spent this month yet." else "Tap or drag around the ring for details. Tap a category for its entries.",
                    color = K.inkMuted, style = MaterialTheme.typography.labelSmall, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
                )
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
            // The part of the monthly budget not given to any category, and how much of it the
            // categories without their own budget have used.
            if (overall != null) item {
                val spendCats = categories.filter { it.name != "Income" }
                val catBudgets = budgets.filter { b -> b.categoryId != null && spendCats.any { it.id == b.categoryId } }
                val unallocated = overall.amountPaise - catBudgets.sumOf { it.amountPaise }
                val budgeted = catBudgets.map { it.categoryId }.toSet()
                val usedFromPool = byCat.filter { it.key == null || it.key !in budgeted }.sumOf { it.value.first }
                val left = unallocated - usedFromPool
                KCard(color = K.surfaceSunk) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Not allocated to a category", style = MaterialTheme.typography.titleSmall)
                            Text(
                                if (unallocated <= 0) "All of the monthly budget is given to categories."
                                else "Spending in categories without their own budget comes out of this.",
                                style = MaterialTheme.typography.bodySmall, color = K.inkMuted,
                            )
                        }
                        Text(Money.format(unallocated.coerceAtLeast(0)), style = Amount.row)
                    }
                    if (unallocated > 0) {
                        VSpace(10.dp)
                        BudgetBar(usedFromPool, unallocated)
                        VSpace(4.dp)
                        Text(
                            if (left >= 0) "${Money.format(usedFromPool)} used · ${Money.format(left)} left"
                            else "${Money.format(usedFromPool)} used · ${Money.format(-left)} over",
                            style = MaterialTheme.typography.labelSmall, color = if (left >= 0) K.inkMuted else K.negative,
                        )
                    }
                }
            }
        }
    }
}
