package dev.sandeep.kanakku.util

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.YearMonth
import java.time.ZoneId

object Money {
    /** The currency your accounts are kept in, from Settings. Amounts are stored in its minor unit (paise, cents). */
    @Volatile var currency: Currency = Currencies.INR
    val symbol: String get() = currency.symbol.trim()

    /** ₹1,23,456.50 (Indian grouping for rupees, $123,456.50 otherwise); whole amounts drop the paise. */
    fun format(paise: Long, sign: Boolean = false, cur: Currency = currency): String {
        val neg = paise < 0
        val abs = kotlin.math.abs(paise)
        val rupees = abs / 100
        val p = abs % 100
        val grouped = if (cur.indian) indianGroup(rupees) else westernGroup(rupees)
        val body = if (p == 0L) grouped else "$grouped.${p.toString().padStart(2, '0')}"
        val prefix = when {
            neg -> "−" + cur.symbol
            sign -> "+" + cur.symbol
            else -> cur.symbol
        }
        return prefix + body
    }

    fun westernGroup(n: Long): String = n.toString().reversed().chunked(3).joinToString(",").reversed()

    fun indianGroup(n: Long): String {
        val s = n.toString()
        if (s.length <= 3) return s
        val last3 = s.takeLast(3)
        val rest = s.dropLast(3)
        return rest.reversed().chunked(2).joinToString(",").reversed() + "," + last3
    }

    fun toPaise(rupees: Double): Long =
        BigDecimal.valueOf(rupees).setScale(2, RoundingMode.HALF_UP).movePointRight(2).toLong()

    /** Parses what a person types: "1,250.5" → 125050. */
    fun parseInput(text: String): Long? {
        val clean = text.replace(",", "").replace("₹", "").replace(currency.symbol.trim(), "").trim()
        if (clean.isEmpty()) return null
        return clean.toBigDecimalOrNull()?.takeIf { it.signum() > 0 }
            ?.setScale(2, RoundingMode.HALF_UP)?.movePointRight(2)?.toLong()
    }

    fun inputText(paise: Long): String =
        if (paise % 100 == 0L) (paise / 100).toString() else BigDecimal.valueOf(paise, 2).toPlainString()
}

object Time {
    val zone: ZoneId get() = ZoneId.systemDefault()
    fun millis(dt: LocalDateTime): Long = dt.atZone(zone).toInstant().toEpochMilli()
    fun dateTime(millis: Long): LocalDateTime = LocalDateTime.ofInstant(java.time.Instant.ofEpochMilli(millis), zone)
    fun monthRange(m: YearMonth): Pair<Long, Long> =
        millis(m.atDay(1).atStartOfDay()) to millis(m.plusMonths(1).atDay(1).atStartOfDay())
    fun dayRange(d: LocalDate): Pair<Long, Long> = millis(d.atStartOfDay()) to millis(d.plusDays(1).atStartOfDay())
}
