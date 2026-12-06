package dev.sandeep.kanakku.util

import dev.sandeep.kanakku.data.Expense
import dev.sandeep.kanakku.data.TxType
import java.time.LocalDate

/**
 * What you can spend per day for the rest of the month. With a monthly budget: what's left before today, spread over
 * the days left (today included). Without one, only the average so far.
 */
data class DailyBudget(
    /** Allowed per day from today on; null without a budget. 0 once the budget is used up. */
    val perDay: Long?,
    /** [perDay] minus what you spent today; negative when today is over. */
    val todayLeft: Long?,
    /** Average spent per day this month so far, today included. */
    val average: Long,
    val daysLeft: Int,
) {
    companion object {
        fun of(today: LocalDate, budget: Long?, spentBeforeToday: Long, spentToday: Long): DailyBudget {
            val daysLeft = today.lengthOfMonth() - today.dayOfMonth + 1
            val perDay = budget?.let { ((it - spentBeforeToday).coerceAtLeast(0)) / daysLeft }
            return DailyBudget(
                perDay = perDay,
                todayLeft = perDay?.let { it - spentToday },
                average = (spentBeforeToday + spentToday) / today.dayOfMonth,
                daysLeft = daysLeft,
            )
        }

        /** From this month's entries. */
        fun of(today: LocalDate, budget: Long?, monthEntries: List<Expense>): DailyBudget {
            val spent = monthEntries.filter { it.type == TxType.DEBIT }
            val (before, on) = spent.partition { Time.dateTime(it.timestamp).toLocalDate().isBefore(today) }
            return of(today, budget, before.sumOf { it.amountPaise }, on.filter { Time.dateTime(it.timestamp).toLocalDate() == today }.sumOf { it.amountPaise })
        }
    }
}
