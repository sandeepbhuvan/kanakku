package dev.sandeep.kanakku.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import dev.sandeep.kanakku.AppContainer
import dev.sandeep.kanakku.MainActivity
import dev.sandeep.kanakku.R
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.Expense
import dev.sandeep.kanakku.data.TxType
import dev.sandeep.kanakku.split.SplitHistory
import dev.sandeep.kanakku.util.Bill
import dev.sandeep.kanakku.util.CardCycle
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.util.Time
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit

/** The morning check: card bills coming due, budgets, and splits people haven't paid you for. */
object Reminders {
    const val CH_BILLS = "bills"
    const val CH_BUDGET = "budget"
    const val CH_OWED = "owed"
    private const val REMIND_DAYS = 3L
    private val DAY = DateTimeFormatter.ofPattern("d MMM")

    fun createChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_BILLS, "Card bill reminders", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_BUDGET, "Budget alerts", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_OWED, "Split reminders", NotificationManager.IMPORTANCE_LOW))
    }

    /** Time until the next 09:00, for the daily reminder work. */
    fun delayToMorning(now: LocalDateTime = LocalDateTime.now()): Duration {
        var at = now.toLocalDate().atTime(9, 0)
        if (!at.isAfter(now)) at = at.plusDays(1)
        return Duration.between(now, at)
    }

    suspend fun runDaily(app: AppContainer) {
        runCatching { cardBills(app) }
        runCatching { Alerts.checkBudgets(app) }
        runCatching { owed(app) }
    }

    /** Spent minus refunds on [b] for one card. */
    fun billTotal(expenses: List<Expense>, accountId: Long, b: Bill): Long = expenses
        .filter { it.accountId == accountId && b.contains(Time.dateTime(it.timestamp).toLocalDate()) }
        .sumOf { if (it.type == TxType.CREDIT) -it.amountPaise else it.amountPaise }

    fun paidKey(accountId: Long, due: LocalDate) = "$accountId:${due.toEpochDay()}"

    /** Whether to remind today about a bill due on [due]: from 3 days before until the due date. */
    fun inWindow(today: LocalDate, due: LocalDate): Boolean {
        val days = ChronoUnit.DAYS.between(today, due)
        return days in 0..REMIND_DAYS
    }

    private suspend fun cardBills(app: AppContainer) {
        val today = LocalDate.now()
        val paid = app.settings.current().paidBills
        val cards = app.db.accounts().all().filter { it.isCard && it.statementDay != null }
        if (cards.isEmpty()) return
        val expenses = app.db.expenses().betweenOnce(Time.millis(today.minusDays(80).atStartOfDay()), Long.MAX_VALUE)
        for (card in cards) {
            val open = CardCycle.billFor(today, card) ?: continue
            val last = CardCycle.previous(open, card.statementDay!!, card.dueDay)
            val id = 4000 + card.id.toInt()
            if (!inWindow(today, last.due) || paidKey(card.id, last.due) in paid) { cancel(app.context, id); continue }
            val total = billTotal(expenses, card.id, last)
            if (total <= 0) continue
            val days = ChronoUnit.DAYS.between(today, last.due)
            val whenText = when (days) { 0L -> "due today"; 1L -> "due tomorrow"; else -> "due ${last.due.format(DAY)} (in $days days)" }
            val paidIntent = Intent(app.context, BillPaidReceiver::class.java)
                .putExtra(BillPaidReceiver.KEY, paidKey(card.id, last.due)).putExtra(BillPaidReceiver.NOTIFICATION, id)
            val action = NotificationCompat.Action(0, "Mark as paid",
                PendingIntent.getBroadcast(app.context, id, paidIntent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
            notify(app.context, CH_BILLS, id, "${card.displayName()}: ${last.name} ${Money.format(total)}",
                "Your ${last.name} of ${Money.format(total)} is $whenText.", route = "card/${card.id}", action = action)
        }
    }

    /** One note a day about splits from more than 3 days ago that people haven't paid you for. */
    private suspend fun owed(app: AppContainer) {
        if (!app.settings.current().keepSplitHistory) return
        val cutoff = System.currentTimeMillis() - Duration.ofDays(REMIND_DAYS).toMillis()
        val open = app.db.splits().all().filter { it.timestamp < cutoff }
            .map { it to SplitHistory.shares(it).filter { s -> s.name != dev.sandeep.kanakku.split.ME && !s.settled && s.paise > 0 } }
            .filter { it.second.isNotEmpty() }
        if (open.isEmpty()) { cancel(app.context, 5001); return }
        val total = open.sumOf { (_, s) -> s.sumOf { it.paise } }
        val names = open.flatMap { (_, s) -> s.map { it.name } }.distinct()
        val who = when (names.size) { 1 -> names[0]; 2 -> "${names[0]} and ${names[1]}"; else -> "${names[0]}, ${names[1]} and ${names.size - 2} more" }
        val text = if (open.size == 1) {
            val r = open[0].first
            "$who still ${if (names.size == 1) "owes" else "owe"} you ${Money.format(total)} (${r.title}, ${Time.dateTime(r.timestamp).format(DAY)})."
        } else "$who still ${if (names.size == 1) "owes" else "owe"} you ${Money.format(total)} across ${open.size} splits."
        notify(app.context, CH_OWED, 5001, "Not settled yet", text, route = "splits")
    }

    fun notify(c: Context, channel: String, id: Int, title: String, text: String, route: String? = null, action: NotificationCompat.Action? = null) {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val intent = Intent(c, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            route?.let { putExtra(MainActivity.EXTRA_ROUTE, it) }
        }
        val pi = PendingIntent.getActivity(c, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val b = NotificationCompat.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_stat_kanakku)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi).setAutoCancel(true)
        action?.let { b.addAction(it) }
        NotificationManagerCompat.from(c).notify(id, b.build())
    }

    fun cancel(c: Context, id: Int) = NotificationManagerCompat.from(c).cancel(id)
}

/** Budget alerts at 80% and 100%, each once a month. */
object Alerts {
    data class Crossing(val key: String, val label: String, val spent: Long, val budget: Long, val level: Int)

    /**
     * Budgets that crossed 80% or 100% this month and haven't been told yet. [spentByCategory] has null for
     * the overall total. Crossing 100% also counts as having told 80%.
     */
    fun crossings(month: YearMonth, budgets: Map<Long?, Long>, spentByCategory: Map<Long?, Long>, names: Map<Long, String>, told: Set<String>): List<Crossing> {
        val ym = month.toString().replace("-", "")
        return budgets.mapNotNull { (cat, budget) ->
            if (budget <= 0) return@mapNotNull null
            val spent = spentByCategory[cat] ?: 0
            val level = when { spent >= budget -> 100; spent * 100 >= budget * 80 -> 80; else -> return@mapNotNull null }
            val base = "${cat ?: "all"}:$ym"
            if ("$base:$level" in told || (level == 80 && "$base:100" in told)) return@mapNotNull null
            Crossing(base, if (cat == null) "Monthly budget" else names[cat] ?: "A category", spent, budget, level)
        }
    }

    suspend fun checkBudgets(app: AppContainer) {
        val month = YearMonth.now()
        val budgets = app.db.budgets().all()
        if (budgets.isEmpty()) return
        val (from, to) = Time.monthRange(month)
        val spent = app.db.expenses().betweenOnce(from, to).filter { it.type == TxType.DEBIT }
        val byCat: Map<Long?, Long> = spent.groupBy { it.categoryId }.mapValues { (_, v) -> v.sumOf { it.amountPaise } } +
            mapOf(null to spent.sumOf { it.amountPaise })
        val names = app.db.categories().all().associate { it.id to it.name }
        val told = app.settings.current().budgetAlerts
        val found = crossings(month, budgets.associate { it.categoryId to it.amountPaise }, byCat, names, told)
        if (found.isEmpty()) return
        found.forEach { c ->
            val pct = (c.spent * 100 / c.budget).toInt()
            val text = if (c.level == 100) "${Money.format(c.spent)} spent: ${Money.format(c.spent - c.budget)} over the ${Money.format(c.budget)} budget."
            else "${Money.format(c.spent)} of ${Money.format(c.budget)} spent ($pct%). ${Money.format(c.budget - c.spent)} left this month."
            Reminders.notify(app.context, Reminders.CH_BUDGET, 6000 + (c.key.hashCode() and 0xFFF),
                if (c.level == 100) "${c.label}: over budget" else "${c.label}: $pct% used", text, route = "budgets")
        }
        val ym = month.toString().replace("-", "")
        app.settings.setBudgetAlerts(told.filter { it.contains(":$ym") }.toSet() + found.map { "${it.key}:${it.level}" })
    }

    /** Checks budgets after a save without holding up the caller. */
    fun checkSoon(app: AppContainer) {
        CoroutineScope(Dispatchers.Default).launch { runCatching { checkBudgets(app) } }
    }
}

/** "Mark as paid" on a bill reminder. */
class BillPaidReceiver : BroadcastReceiver() {
    companion object {
        const val KEY = "bill"
        const val NOTIFICATION = "notification"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val key = intent.getStringExtra(KEY) ?: return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                context.app.settings.markBillPaid(key, true)
                Reminders.cancel(context, intent.getIntExtra(NOTIFICATION, 0))
            } finally {
                pending.finish()
            }
        }
    }
}

class ReminderWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result { Reminders.runDaily(applicationContext.app); return Result.success() }
}
