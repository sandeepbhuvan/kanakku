package dev.sandeep.kanakku.util

import dev.sandeep.kanakku.data.Expense
import dev.sandeep.kanakku.data.TxType
import java.time.YearMonth

/** This month against last month, both counted up to the same day of the month so it's fair. */
object Compare {
    /** A category that moved the most: [percent] is positive when it went up. */
    data class Mover(val categoryId: Long?, val percent: Int)

    data class Result(
        /** This month minus last month, up to the same day. */
        val diff: Long,
        val lastTotal: Long,
        val mover: Mover?,
    )

    /** Spent (debits) up to [uptoDay] of [month], in total and per category. */
    fun spentUpTo(entries: List<Expense>, month: YearMonth, uptoDay: Int): Pair<Long, Map<Long?, Long>> {
        val last = minOf(uptoDay, month.lengthOfMonth())
        val rows = entries.filter { e ->
            e.type == TxType.DEBIT && Time.dateTime(e.timestamp).toLocalDate().let { YearMonth.from(it) == month && it.dayOfMonth <= last }
        }
        return rows.sumOf { it.amountPaise } to rows.groupBy { it.categoryId }.mapValues { (_, v) -> v.sumOf { it.amountPaise } }
    }

    /**
     * The category with the biggest change, among ones with at least [minLast] last month and a change of 10% or more.
     * A category new this month isn't a "% up", so it's left out.
     */
    fun topMover(now: Map<Long?, Long>, last: Map<Long?, Long>, minLast: Long = 50_000): Mover? =
        last.filter { it.value >= minLast }
            .map { (cat, before) -> Mover(cat, (((now[cat] ?: 0) - before) * 100 / before).toInt()) }
            .filter { kotlin.math.abs(it.percent) >= 10 }
            .maxByOrNull { kotlin.math.abs(it.percent) }

    /** Null when last month has nothing to compare with. */
    fun of(thisMonth: List<Expense>, lastMonth: List<Expense>, month: YearMonth, day: Int): Result? {
        val (lastTotal, lastCats) = spentUpTo(lastMonth, month.minusMonths(1), day)
        if (lastMonth.none { it.type == TxType.DEBIT }) return null
        val (nowTotal, nowCats) = spentUpTo(thisMonth, month, day)
        return Result(nowTotal - lastTotal, lastTotal, topMover(nowCats, lastCats))
    }
}
