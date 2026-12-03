package dev.sandeep.kanakku.ai

import kotlinx.serialization.Serializable
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

/** What Gemini (or the offline parser) understood. All fields optional: the confirm sheet fills gaps. */
@Serializable
data class ParsedExpense(
    val type: String = "DEBIT",
    val amount: Double? = null,
    /** The spoken sum, e.g. "23000/4"; the app works it out with [Calc]. */
    val calc: String? = null,
    val payee: String? = null,
    val note: String? = null,
    val category: String? = null,
    val account: String? = null,
    /** YYYY-MM-DD, only when a date or day was said. */
    val date: String? = null,
    /** HH:mm 24h, only when a time or part of day was said. */
    val time: String? = null,
    val transcript: String? = null,
    val confidence: Double? = null,
    /** ISO code when they named a currency other than their own ("20 dollars" → USD); the app converts. */
    val currency: String? = null,
)

/**
 * The date/time rule:
 * - time only → today at that time
 * - date only → that date at 12:00
 * - nothing → now
 * A result later than now is flagged so the confirm sheet can warn.
 */
object DateResolver {
    data class Resolved(val dateTime: LocalDateTime, val inFuture: Boolean, val dateSaid: Boolean, val timeSaid: Boolean)

    private val noon: LocalTime = LocalTime.NOON

    fun resolve(date: String?, time: String?, now: LocalDateTime): Resolved {
        val d = date?.let { parseDate(it) }
        val t = time?.let { parseTime(it) }
        val dt = when {
            d != null && t != null -> LocalDateTime.of(d, t)
            d != null -> LocalDateTime.of(d, noon)
            t != null -> LocalDateTime.of(now.toLocalDate(), t)
            else -> now.withSecond(0).withNano(0)
        }
        return Resolved(dt, dt.isAfter(now.plusMinutes(5)), d != null, t != null)
    }

    fun resolveLocal(date: LocalDate?, time: LocalTime?, now: LocalDateTime): Resolved =
        resolve(date?.toString(), time?.format(DateTimeFormatter.ofPattern("HH:mm")), now)

    private fun parseDate(s: String): LocalDate? = runCatching { LocalDate.parse(s.trim().take(10)) }.getOrNull()

    private fun parseTime(s: String): LocalTime? {
        val m = Regex("""^(\d{1,2}):(\d{2})""").find(s.trim()) ?: return null
        val h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        return if (h in 0..23 && min in 0..59) LocalTime.of(h, min) else null
    }
}
