package dev.sandeep.kanakku.work

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import dev.sandeep.kanakku.AppContainer
import dev.sandeep.kanakku.MainActivity
import dev.sandeep.kanakku.R
import dev.sandeep.kanakku.ai.GeminiClient
import dev.sandeep.kanakku.app
import dev.sandeep.kanakku.data.Expense
import dev.sandeep.kanakku.data.Source
import dev.sandeep.kanakku.util.Money
import dev.sandeep.kanakku.util.Time
import dev.sandeep.kanakku.widget.Widgets
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.util.concurrent.TimeUnit

object Jobs {
    private const val CH_RECURRING = "recurring"
    private const val CH_SUGGEST = "suggest"
    private const val CH_BACKUP = "backup"

    fun createChannels(c: Context) {
        val nm = c.getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_RECURRING, "Recurring expenses added", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_SUGGEST, "AI corrections", NotificationManager.IMPORTANCE_DEFAULT))
        nm.createNotificationChannel(NotificationChannel(CH_BACKUP, "Backup problems", NotificationManager.IMPORTANCE_DEFAULT))
        Reminders.createChannels(c)
    }

    fun schedule(c: Context) {
        val wm = WorkManager.getInstance(c)
        wm.enqueueUniquePeriodicWork("daily", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<DailyWorker>(1, TimeUnit.DAYS).build())
        wm.enqueueUniquePeriodicWork("reminders", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ReminderWorker>(1, TimeUnit.DAYS)
                .setInitialDelay(Reminders.delayToMorning().toMinutes(), TimeUnit.MINUTES).build())
        wm.enqueueUniquePeriodicWork("improve", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<ImproveWorker>(6, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    /** Ask for an "improve" run as soon as there's a network, after an offline save. */
    fun improveSoon(c: Context) {
        WorkManager.getInstance(c).enqueueUniqueWork("improve-now", ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<ImproveWorker>()
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).build())
    }

    suspend fun runRecurring(app: AppContainer) {
        val today = LocalDate.now()
        val added = mutableListOf<String>()
        for (rule in app.db.recurring().due(today.toEpochDay())) {
            val (all, after) = RecurringEngine.catchUp(LocalDate.ofEpochDay(rule.nextDueEpochDay), rule.frequency, rule.anchorDay, today)
            // An EMI stops after its last instalment.
            val dates = rule.remaining?.let { all.take(it.coerceAtLeast(0)) } ?: all
            val next = if (dates.size < all.size) all[dates.size] else after
            val keys = app.db.expenses().dedupeKeys().toHashSet()
            for (d in dates) {
                if ("rec|${rule.id}|$d" in keys) continue
                app.db.expenses().insert(Expense(
                    amountPaise = rule.amountPaise, type = rule.type, payee = rule.payee, categoryId = rule.categoryId,
                    accountId = rule.accountId, timestamp = Time.millis(LocalDateTime.of(d, LocalTime.of(9, 0))),
                    source = Source.RECURRING, dedupeKey = "rec|${rule.id}|$d",
                ))
                added += "${rule.payee} ${Money.format(rule.amountPaise)}"
            }
            val left = rule.remaining?.let { it - dates.size }
            app.db.recurring().upsert(rule.copy(nextDueEpochDay = next.toEpochDay(), remaining = left, active = rule.active && (left == null || left > 0)))
        }
        if (added.isNotEmpty()) {
            notify(app.context, CH_RECURRING, 1001, "Recurring added",
                if (added.size == 1) added[0] else "${added.size} items: ${added.take(3).joinToString(", ")}")
            Widgets.refresh(app.context)
        }
    }

    suspend fun cleanupClips(app: AppContainer) {
        val cutoff = Time.millis(LocalDateTime.now().minusDays(7))
        for (e in app.db.expenses().withOldClips(cutoff)) {
            e.clipPath?.let { File(it).delete() }
            app.db.expenses().upsert(e.copy(clipPath = null))
        }
        // clips from voice notes that were never saved
        File(app.context.filesDir, "clips").listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.delete() }
        // Photos no entry uses any more (deleted entries, removed or replaced photos, restores). Kept a day so Undo works.
        val dayAgo = System.currentTimeMillis() - 86_400_000L
        val used = app.db.expenses().photoPaths().toSet()
        File(app.context.filesDir, "photos").listFiles()?.filter { it.path !in used && it.lastModified() < dayAgo }?.forEach { it.delete() }
        File(app.context.cacheDir, "bills").listFiles()?.filter { it.lastModified() < dayAgo }?.forEach { it.delete() }
    }

    /** Re-parse offline saves with Gemini; keep a suggestion only when it disagrees. */
    suspend fun improve(app: AppContainer) {
        if (!app.settings.current().improveLater) return
        val client = app.gemini() ?: return
        val (ctx, cats, accs) = app.promptContext()
        for (e in app.db.expenses().awaitingImprove()) {
            val wav = e.clipPath?.let { File(it) }?.takeIf { it.exists() } ?: continue
            val p = runCatching { client.parseVoice(wav, ctx.copy(now = Time.dateTime(e.timestamp))) }.getOrNull() ?: return
            val ai = app.withPayeeMemory(app.fromAi(p, cats, accs, Time.dateTime(e.timestamp)), p.transcript.orEmpty(), cats)
            val differs = (ai.amountPaise != null && ai.amountPaise != e.amountPaise) ||
                (ai.categoryId != null && ai.categoryId != e.categoryId) ||
                (Time.millis(ai.dateTime) / 60000 != e.timestamp / 60000 && (p.date != null || p.time != null))
            if (differs) {
                app.db.expenses().upsert(e.copy(aiSuggestion = GeminiClient.json.encodeToString(dev.sandeep.kanakku.ai.ParsedExpense.serializer(), p)))
                notify(app.context, CH_SUGGEST, (2000 + e.id).toInt(), "Gemini has a correction",
                    "${e.payee.ifBlank { "Voice expense" }}: you saved ${Money.format(e.amountPaise)}. Tap to review.", e.id)
            } else {
                wav.delete()
                app.db.expenses().upsert(e.copy(clipPath = null))
            }
        }
    }

    fun notifyBackup(c: Context, title: String, text: String) = notify(c, CH_BACKUP, 3001, title, text)

    private fun notify(c: Context, channel: String, id: Int, title: String, text: String, expenseId: Long? = null) {
        if (ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED &&
            android.os.Build.VERSION.SDK_INT >= 33) return
        val intent = Intent(c, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            expenseId?.let { putExtra(MainActivity.EXTRA_EXPENSE_ID, it) }
        }
        val pi = PendingIntent.getActivity(c, id, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_stat_kanakku)
            .setContentTitle(title).setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pi).setAutoCancel(true).build()
        NotificationManagerCompat.from(c).notify(id, n)
    }
}

class DailyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result { applicationContext.app.catchUp(); Widgets.refresh(applicationContext); return Result.success() }
}

class ImproveWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result { Jobs.improve(applicationContext.app); return Result.success() }
}
