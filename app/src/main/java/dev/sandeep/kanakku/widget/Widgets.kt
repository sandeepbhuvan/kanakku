package dev.sandeep.kanakku.widget

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.datastore.preferences.core.Preferences
import androidx.glance.ColorFilter
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.appwidget.state.updateAppWidgetState
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.currentState
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.ContentScale
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import androidx.compose.ui.graphics.Color
import dev.sandeep.kanakku.MainActivity
import dev.sandeep.kanakku.R
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.Category
import dev.sandeep.kanakku.data.Expense
import dev.sandeep.kanakku.data.Frequent
import dev.sandeep.kanakku.data.Source
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.util.Time
import dev.sandeep.kanakku.voice.VoiceCaptureActivity
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import androidx.glance.appwidget.action.actionStartActivity as startIntent

// ------------------------------------------------------------------ shared pieces

private val green = ColorProvider(day = Color(0xFF23774A), night = Color(0xFF7FD3A0))
private val red = ColorProvider(day = Color(0xFFB23838), night = Color(0xFFF2A3A3))

private fun money(paise: Long, hidden: Boolean, sign: Boolean = false) = if (hidden) "${Money.symbol}•••" else Money.format(paise, sign)

private fun openApp(c: Context, action: String, block: Intent.() -> Unit = {}) =
    Intent(c, MainActivity::class.java).setAction(action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK).apply(block)

@Composable
private fun MicDisc(p: WPalette, size: Int) {
    Box(
        GlanceModifier.size(size.dp).cornerRadius((size / 2).dp).background(p.disc).clickable(actionStartActivity<VoiceCaptureActivity>()),
        contentAlignment = Alignment.Center,
    ) {
        Image(ImageProvider(R.drawable.ic_mic), "Record an expense", GlanceModifier.size((size * 0.48).toInt().dp), colorFilter = ColorFilter.tint(p.onDisc))
    }
}

@Composable
private fun AddDisc(context: Context, p: WPalette, size: Int) {
    Box(
        GlanceModifier.size(size.dp).cornerRadius((size / 2).dp).background(p.soft)
            .clickable(startIntent(openApp(context, "kanakku.add") { putExtra(MainActivity.EXTRA_ADD, true) })),
        contentAlignment = Alignment.Center,
    ) {
        Image(ImageProvider(R.drawable.ic_add), "Type an expense", GlanceModifier.size((size * 0.46).toInt().dp), colorFilter = ColorFilter.tint(p.text))
    }
}

@Composable
private fun Eye(p: WPalette, hidden: Boolean) {
    Box(GlanceModifier.size(36.dp).clickable(actionRunCallback<ToggleHidden>()), contentAlignment = Alignment.Center) {
        Image(ImageProvider(if (hidden) R.drawable.ic_eye_off else R.drawable.ic_eye), if (hidden) "Show amounts" else "Hide amounts",
            GlanceModifier.size(20.dp), colorFilter = ColorFilter.tint(p.muted))
    }
}

@Composable
private fun state(): Pair<WPalette, Boolean> {
    val prefs = currentState<Preferences>()
    return styleOf(prefs[WKeys.style]).palette() to (prefs[WKeys.hidden] ?: false)
}

// ------------------------------------------------------------------ 1×1 mic

class MicWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        provideContent {
            val (p, _) = state()
            Box(GlanceModifier.fillMaxSize().cornerRadius(28.dp).background(p.bg).clickable(actionStartActivity<VoiceCaptureActivity>()),
                contentAlignment = Alignment.Center) { MicDisc(p, 52) }
        }
    }
}

// ------------------------------------------------------------------ 2×1 today + add + mic

class TodayWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val (from, to) = Time.dayRange(LocalDate.now())
        val dao = context.app.db.expenses()
        val first = dao.betweenOnce(from, to)
        // The daily budget needs the month so far and the monthly budget.
        val (mFrom, _) = Time.monthRange(java.time.YearMonth.now())
        val before = dao.betweenOnce(mFrom, from).filter { it.type == TxType.DEBIT }.sumOf { it.amountPaise }
        val budget = context.app.db.budgets().all().firstOrNull { it.categoryId == null }?.amountPaise
        provideContent {
            // Watching the database keeps the widget current while Glance keeps it running.
            val today by remember { dao.between(from, to) }.collectAsState(first)
            val spent = today.filter { it.type == TxType.DEBIT }.sumOf { it.amountPaise }
            val daily = dev.sandeep.kanakku.util.DailyBudget.of(LocalDate.now(), budget, before, spent)
            val dailyText = daily.todayLeft?.let { if (it >= 0) "${money(it, false)} left today" else "${money(-it, false)} over today" }
                ?: if (before + spent > 0) "Avg ${money(daily.average, false)} a day" else null
            val (p, hidden) = state()
            Row(GlanceModifier.fillMaxSize().cornerRadius(28.dp).background(p.bg).padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Column(GlanceModifier.defaultWeight().clickable(startIntent(openApp(context, "kanakku.home")))) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Today", style = TextStyle(color = p.muted, fontSize = 12.sp))
                    }
                    Text(money(spent, hidden), style = TextStyle(color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                    if (dailyText != null && !hidden) Text(dailyText, style = TextStyle(color = p.muted, fontSize = 11.sp), maxLines = 1)
                }
                Eye(p, hidden)
                AddDisc(context, p, 40)
                Spacer(GlanceModifier.width(8.dp))
                MicDisc(p, 48)
            }
        }
    }
}

// ------------------------------------------------------------------ recent expenses (4×2 / 4×3)

class RecentWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(250.dp, 110.dp), DpSize(250.dp, 180.dp), DpSize(250.dp, 260.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val db = context.app.db
        val month = YearMonth.now()
        val (from, to) = Time.monthRange(month)
        val firstRows = db.expenses().recent(5, System.currentTimeMillis() + 60_000)
        val firstMonth = db.expenses().betweenOnce(from, to)
        val firstCats = db.categories().all()
        val monthName = month.format(DateTimeFormatter.ofPattern("MMMM"))
        provideContent {
            val rows by remember { db.expenses().recentFlow(5) }.collectAsState(firstRows)
            val monthRows by remember { db.expenses().between(from, to) }.collectAsState(firstMonth)
            val catList by remember { db.categories().observeAll() }.collectAsState(firstCats)
            val cats = catList.associateBy { it.id }
            val spent = monthRows.filter { it.type == TxType.DEBIT }.sumOf { it.amountPaise }
            val net = monthRows.filter { it.type == TxType.CREDIT }.sumOf { it.amountPaise } - spent
            val (p, hidden) = state()
            val h = LocalSize.current.height
            val n = when { h < 150.dp -> 2; h < 230.dp -> 3; else -> 5 }
            Column(GlanceModifier.fillMaxSize().cornerRadius(28.dp).background(p.bg).padding(14.dp)) {
                Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(GlanceModifier.defaultWeight().clickable(startIntent(openApp(context, "kanakku.home")))) {
                        Text("$monthName · spent", style = TextStyle(color = p.muted, fontSize = 12.sp))
                        Text(money(spent, hidden), style = TextStyle(color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                        if (n >= 5) Text("Net " + money(net, hidden, sign = net >= 0),
                            style = TextStyle(color = if (net >= 0) green else red, fontSize = 12.sp, fontWeight = FontWeight.Medium))
                    }
                    Eye(p, hidden)
                    AddDisc(context, p, 40)
                    Spacer(GlanceModifier.width(8.dp))
                    MicDisc(p, 46)
                }
                Spacer(GlanceModifier.height(6.dp))
                if (rows.isEmpty()) Text("Nothing yet. Tap the mic and say what you spent.", style = TextStyle(color = p.muted, fontSize = 13.sp))
                rows.take(n).forEach { e -> RecentRow(context, e, cats[e.categoryId], p, hidden) }
            }
        }
    }
}

@Composable
private fun RecentRow(context: Context, e: Expense, c: Category?, p: WPalette, hidden: Boolean) {
    val dt = Time.dateTime(e.timestamp)
    val day = when (dt.toLocalDate()) {
        LocalDate.now() -> "Today"; LocalDate.now().minusDays(1) -> "Yesterday"
        else -> dt.format(DateTimeFormatter.ofPattern("d MMM"))
    }
    Row(
        GlanceModifier.fillMaxWidth().padding(vertical = 5.dp)
            .clickable(startIntent(openApp(context, "kanakku.expense.${e.id}") { putExtra(MainActivity.EXTRA_EXPENSE_ID, e.id) })),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(GlanceModifier.size(26.dp).cornerRadius(13.dp)
            .background(ColorProvider(day = Color(c?.color ?: 0xFFDCDCDC), night = Color(c?.colorDark ?: 0xFF9A9A9A)))) {}
        Spacer(GlanceModifier.width(10.dp))
        Column(GlanceModifier.defaultWeight()) {
            Text(e.payee.ifBlank { c?.name ?: "Expense" }, style = TextStyle(color = p.text, fontSize = 14.sp, fontWeight = FontWeight.Medium), maxLines = 1)
            Text("$day, ${dt.format(DateTimeFormatter.ofPattern("h:mm a"))}", style = TextStyle(color = p.muted, fontSize = 11.sp), maxLines = 1)
        }
        Text(money(e.amountPaise, hidden, sign = e.type == TxType.CREDIT),
            style = TextStyle(color = if (e.type == TxType.CREDIT) green else p.text, fontSize = 14.sp, fontWeight = FontWeight.Bold))
    }
}

// ------------------------------------------------------------------ category donut (2×2 / 4×2)

class DonutWidget : GlanceAppWidget() {
    override val sizeMode = SizeMode.Responsive(setOf(DpSize(110.dp, 110.dp), DpSize(250.dp, 110.dp)))

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val db = context.app.db
        val (from, to) = Time.monthRange(YearMonth.now())
        val firstMonth = db.expenses().betweenOnce(from, to)
        val firstCats = db.categories().all()
        val firstBudgets = db.budgets().all()
        provideContent {
            val totals by remember { db.expenses().between(from, to) }.collectAsState(firstMonth)
            val catList by remember { db.categories().observeAll() }.collectAsState(firstCats)
            val budgets by remember { db.budgets().observeAll() }.collectAsState(firstBudgets)
            val cats = catList.associateBy { it.id }
            val spent = totals.filter { it.type == TxType.DEBIT }.sumOf { it.amountPaise }
            val received = totals.filter { it.type == TxType.CREDIT }.sumOf { it.amountPaise }
            val byCat = totals.filter { it.type == TxType.DEBIT }.groupBy { it.categoryId }
                .map { (cid, v) -> cats[cid] to v.sumOf { it.amountPaise } }.sortedByDescending { it.second }
            val budget = budgets.firstOrNull { it.categoryId == null }?.amountPaise
            val donut = remember(byCat, spent, budget) { donutBitmap(byCat.map { (c, v) -> (c?.color ?: 0xFFDCDCDC) to v }, spent, budget) }
            val (p, hidden) = state()
            val wide = LocalSize.current.width >= 230.dp
            val open = startIntent(openApp(context, "kanakku.home"))
            Row(GlanceModifier.fillMaxSize().cornerRadius(28.dp).background(p.bg).padding(12.dp).clickable(open),
                verticalAlignment = Alignment.CenterVertically) {
                Box(GlanceModifier.size(if (wide) 120.dp else 130.dp), contentAlignment = Alignment.Center) {
                    Image(ImageProvider(donut), "Spending by category", GlanceModifier.fillMaxSize(), contentScale = ContentScale.Fit)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Spent", style = TextStyle(color = p.muted, fontSize = 11.sp))
                        Text(money(spent, hidden), style = TextStyle(color = p.text, fontSize = 15.sp, fontWeight = FontWeight.Bold), maxLines = 1)
                        if (budget != null && !wide) Text("${spent * 100 / budget}% of budget", style = TextStyle(color = p.muted, fontSize = 10.sp))
                    }
                }
                if (wide) {
                    Spacer(GlanceModifier.width(12.dp))
                    Column(GlanceModifier.defaultWeight()) {
                        Row(GlanceModifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Column(GlanceModifier.defaultWeight()) {
                                Text("Received", style = TextStyle(color = p.muted, fontSize = 11.sp))
                                Text(money(received, hidden), style = TextStyle(color = p.text, fontSize = 14.sp, fontWeight = FontWeight.Bold))
                            }
                            Column(GlanceModifier.defaultWeight()) {
                                val net = received - spent
                                Text("Net", style = TextStyle(color = p.muted, fontSize = 11.sp))
                                Text(money(net, hidden, sign = net >= 0), style = TextStyle(color = if (net >= 0) green else red, fontSize = 14.sp, fontWeight = FontWeight.Bold))
                            }
                            Eye(p, hidden)
                        }
                        Spacer(GlanceModifier.height(6.dp))
                        byCat.take(4).forEach { (c, v) ->
                            Row(GlanceModifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(GlanceModifier.size(9.dp).cornerRadius(5.dp)
                                    .background(ColorProvider(day = Color(c?.color ?: 0xFFDCDCDC), night = Color(c?.colorDark ?: 0xFF9A9A9A)))) {}
                                Spacer(GlanceModifier.width(6.dp))
                                Text(c?.name ?: "Uncategorised", GlanceModifier.defaultWeight(), style = TextStyle(color = p.text, fontSize = 12.sp), maxLines = 1)
                                Text(money(v, hidden), style = TextStyle(color = p.text, fontSize = 12.sp, fontWeight = FontWeight.Medium))
                            }
                        }
                        if (byCat.isEmpty()) Text("Nothing spent this month yet.", style = TextStyle(color = p.muted, fontSize = 12.sp))
                    }
                }
            }
        }
    }
}

/** Glance can't draw arcs, so the donut is a bitmap. Pastel slices read on light and dark grounds. */
private fun donutBitmap(slices: List<Pair<Long, Long>>, spent: Long, budget: Long?): Bitmap {
    val s = 360
    val bmp = Bitmap.createBitmap(s, s, Bitmap.Config.ARGB_8888)
    val c = Canvas(bmp)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.BUTT }
    val ringW = if (budget != null) 34f else 44f
    val inset = if (budget != null) 40f else 26f
    val r = RectF(inset, inset, s - inset, s - inset)
    paint.strokeWidth = ringW
    val total = slices.sumOf { it.second }
    if (total <= 0) {
        paint.color = 0x55999999; c.drawArc(r, 0f, 360f, false, paint)
    } else {
        var start = -90f
        for ((color, v) in slices) {
            val sweep = 360f * v / total
            paint.color = color.toInt()
            c.drawArc(r, start + 1f, (sweep - 2f).coerceAtLeast(0.8f), false, paint)
            start += sweep
        }
    }
    if (budget != null && budget > 0) {
        val outer = RectF(10f, 10f, s - 10f, s - 10f)
        paint.strokeWidth = 10f; paint.strokeCap = Paint.Cap.ROUND
        paint.color = 0x44999999; c.drawArc(outer, 0f, 360f, false, paint)
        val frac = (spent.toFloat() / budget).coerceAtMost(1f)
        paint.color = if (spent > budget) 0xFFE06666.toInt() else 0xFF5FB08A.toInt()
        if (frac > 0) c.drawArc(outer, -90f, 360f * frac, false, paint)
    }
    return bmp
}

// ------------------------------------------------------------------ quick add (4×1)

class QuickAddWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val since = Time.millis(LocalDateTime.now().minusDays(90))
        val dao = context.app.db.expenses()
        val firstItems = dao.frequent(since)
        val settingsFlow = context.app.settings.flow
        val firstSettings = context.app.settings.current()
        provideContent {
            val frequent by remember { dao.frequentFlow(since) }.collectAsState(firstItems)
            val s by remember { settingsFlow }.collectAsState(firstSettings)
            // Your own 3 chips, or the entries you repeat most.
            val custom = s.quickMode == dev.sandeep.kanakku.data.QuickMode.CUSTOM
            val items = if (custom) s.quickChips.filterNotNull().map { Frequent(it.name, it.amountPaise, it.categoryId, it.accountId, 0) } else frequent
            val (p, hidden) = state()
            Row(GlanceModifier.fillMaxSize().cornerRadius(28.dp).background(p.bg).padding(horizontal = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                if (items.isEmpty()) {
                    Text(if (custom) "Set your chips in Kanakku › Settings › Quick add widget." else "Your most frequent entries show up here once you repeat one.",
                        GlanceModifier.defaultWeight().padding(horizontal = 6.dp), style = TextStyle(color = p.muted, fontSize = 12.sp), maxLines = 2)
                }
                items.forEach { f -> QuickChip(f, p, hidden); Spacer(GlanceModifier.width(6.dp)) }
                MicDisc(p, 48)
            }
        }
    }
}

@Composable
private fun androidx.glance.layout.RowScope.QuickChip(f: Frequent, p: WPalette, hidden: Boolean) {
    Column(
        GlanceModifier.defaultWeight().height(56.dp).cornerRadius(18.dp).background(p.soft)
            .clickable(actionRunCallback<QuickAdd>(actionParametersOf(
                QuickAdd.payee to f.payee, QuickAdd.amount to f.amountPaise,
                QuickAdd.category to (f.categoryId ?: -1L), QuickAdd.account to (f.accountId ?: -1L),
            ))),
        horizontalAlignment = Alignment.CenterHorizontally, verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(f.payee, style = TextStyle(color = p.text, fontSize = 13.sp, fontWeight = FontWeight.Medium), maxLines = 1)
        Text(money(f.amountPaise, hidden), style = TextStyle(color = p.text, fontSize = 13.sp, fontWeight = FontWeight.Bold), maxLines = 1)
    }
}

class QuickAdd : ActionCallback {
    companion object {
        val payee = ActionParameters.Key<String>("payee")
        val amount = ActionParameters.Key<Long>("amount")
        val category = ActionParameters.Key<Long>("category")
        val account = ActionParameters.Key<Long>("account")
    }

    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        val name = parameters[payee] ?: return
        val paise = parameters[amount] ?: return
        context.app.db.expenses().insert(Expense(
            amountPaise = paise, payee = name,
            // Older entries can have no category: those go to Others like everything else.
            categoryId = parameters[category]?.takeIf { it > 0 } ?: context.app.others(context.app.db.categories().all())?.id,
            accountId = parameters[account]?.takeIf { it > 0 }
                ?: context.app.settings.current().defaultAccountId?.takeIf { id -> context.app.db.accounts().all().any { it.id == id } },
            timestamp = System.currentTimeMillis(), source = Source.MANUAL,
        ))
        Handler(Looper.getMainLooper()).post { Toast.makeText(context, "Saved $name ${Money.format(paise)}", Toast.LENGTH_SHORT).show() }
        dev.sandeep.kanakku.work.Alerts.checkSoon(context.app)
        Widgets.updateAllNow(context)
    }
}

class ToggleHidden : ActionCallback {
    override suspend fun onAction(context: Context, glanceId: GlanceId, parameters: ActionParameters) {
        updateAppWidgetState(context, glanceId) { it[WKeys.hidden] = !(it[WKeys.hidden] ?: false) }
        Widgets.updateAllNow(context)
    }
}

// ------------------------------------------------------------------ receivers + refresh

class MicWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = MicWidget() }
class TodayWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = TodayWidget() }
class RecentWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = RecentWidget() }
class DonutWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = DonutWidget() }
class QuickAddWidgetReceiver : GlanceAppWidgetReceiver() { override val glanceAppWidget: GlanceAppWidget = QuickAddWidget() }

object Widgets {
    fun refresh(context: Context) {
        context.app.scope.launch { updateAllNow(context) }
    }

    /** Receiver class (as Android registered it) → the widget that draws it. */
    private val kinds: List<Pair<Class<*>, () -> GlanceAppWidget>> = listOf(
        MicWidgetReceiver::class.java to { MicWidget() },
        TodayWidgetReceiver::class.java to { TodayWidget() },
        RecentWidgetReceiver::class.java to { RecentWidget() },
        DonutWidgetReceiver::class.java to { DonutWidget() },
        QuickAddWidgetReceiver::class.java to { QuickAddWidget() },
    )

    /**
     * Redraws every placed widget with the right widget class, looked up from the system's own
     * receiver → widget-id list rather than Glance's saved mapping.
     */
    suspend fun updateAllNow(context: Context) {
        val awm = android.appwidget.AppWidgetManager.getInstance(context)
        val glance = androidx.glance.appwidget.GlanceAppWidgetManager(context)
        for ((receiver, make) in kinds) {
            val ids = awm.getAppWidgetIds(android.content.ComponentName(context, receiver))
            if (ids.isEmpty()) continue
            val widget = make()
            for (id in ids) runCatching { widget.update(context, glance.getGlanceIdBy(id)) }
        }
    }

    /** Redraws one widget (after its style changes) with the widget class its receiver belongs to. */
    suspend fun updateOne(context: Context, appWidgetId: Int) {
        val info = android.appwidget.AppWidgetManager.getInstance(context).getAppWidgetInfo(appWidgetId) ?: return
        val make = kinds.firstOrNull { it.first.name == info.provider.className }?.second ?: return
        runCatching { make().update(context, androidx.glance.appwidget.GlanceAppWidgetManager(context).getGlanceIdBy(appWidgetId)) }
    }
}
