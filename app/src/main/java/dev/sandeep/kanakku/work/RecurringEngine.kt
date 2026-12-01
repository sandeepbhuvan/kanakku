package dev.sandeep.kanakku.work

import dev.sandeep.kanakku.data.Frequency
import java.time.LocalDate
import java.time.YearMonth

object RecurringEngine {
    /** The due date after [current], keeping the anchor day (31 → 30 Apr → 31 May). */
    fun next(current: LocalDate, frequency: Frequency, anchorDay: Int): LocalDate = when (frequency) {
        Frequency.WEEKLY -> current.plusWeeks(1)
        Frequency.MONTHLY -> clamp(YearMonth.from(current).plusMonths(1), anchorDay)
        Frequency.YEARLY -> clamp(YearMonth.from(current).plusYears(1), anchorDay)
    }

    fun clamp(month: YearMonth, day: Int): LocalDate = month.atDay(day.coerceIn(1, month.lengthOfMonth()))

    /** Every due date from [nextDue] up to and including [today]; and the next one after them. */
    fun catchUp(nextDue: LocalDate, frequency: Frequency, anchorDay: Int, today: LocalDate): Pair<List<LocalDate>, LocalDate> {
        val dates = mutableListOf<LocalDate>()
        var d = nextDue
        while (!d.isAfter(today) && dates.size < 400) {
            dates += d
            d = next(d, frequency, anchorDay)
        }
        return dates to d
    }
}
