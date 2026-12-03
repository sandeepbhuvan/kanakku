package dev.sandeep.kanakku.util

import dev.sandeep.kanakku.data.Account
import dev.sandeep.kanakku.work.RecurringEngine
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

/**
 * One credit card bill: everything spent from [start] to [statement] (both included), due on [due].
 * A bill is named by the month it's paid in: a purchase the day after the statement goes on the
 * next statement, so it's paid the month after.
 */
data class Bill(val start: LocalDate, val statement: LocalDate, val due: LocalDate) {
    val name: String get() = due.format(DateTimeFormatter.ofPattern("MMMM")) + " bill"
    fun contains(d: LocalDate) = !d.isBefore(start) && !d.isAfter(statement)
    /** Epoch millis range [from, to) for queries. */
    val fromMillis: Long get() = Time.millis(start.atStartOfDay())
    val toMillis: Long get() = Time.millis(statement.plusDays(1).atStartOfDay())
}

object CardCycle {
    private fun clamp(ym: YearMonth, day: Int) = RecurringEngine.clamp(ym, day)

    /** The bill a purchase on [date] goes on. */
    fun billFor(date: LocalDate, statementDay: Int, dueDay: Int? = null): Bill {
        val ym = YearMonth.from(date)
        val thisMonth = clamp(ym, statementDay)
        val statement = if (!date.isAfter(thisMonth)) thisMonth else clamp(ym.plusMonths(1), statementDay)
        val previous = clamp(YearMonth.from(statement).minusMonths(1), statementDay)
        return Bill(previous.plusDays(1), statement, dueAfter(statement, dueDay))
    }

    /** The first [dueDay] after the statement; without one, 20 days after it. */
    fun dueAfter(statement: LocalDate, dueDay: Int?): LocalDate {
        if (dueDay == null) return statement.plusDays(20)
        val same = clamp(YearMonth.from(statement), dueDay)
        return if (same.isAfter(statement)) same else clamp(YearMonth.from(statement).plusMonths(1), dueDay)
    }

    /** The bill before [b]. */
    fun previous(b: Bill, statementDay: Int, dueDay: Int?): Bill = billFor(b.start.minusDays(1), statementDay, dueDay)

    fun billFor(date: LocalDate, card: Account): Bill? = card.statementDay?.let { billFor(date, it, card.dueDay) }

    /** Card limits must add up to no more than the total. Returns how much over, or 0. */
    fun overTotal(cardLimits: List<Long>, total: Long?): Long =
        if (total == null) 0 else (cardLimits.sum() - total).coerceAtLeast(0)
}
