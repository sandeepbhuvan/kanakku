package dev.sandeep.kanakku.importer

import dev.sandeep.kanakku.data.TxType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.time.LocalDate
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

/** What a column holds. */
enum class Field(val label: String) {
    DATE("Date"), TIME("Time"), PAYEE("Description / payee"), AMOUNT("Amount"), DEBIT("Debit (spent)"),
    CREDIT("Credit (received)"), TYPE("Debit/credit marker"), CATEGORY("Category"), ACCOUNT("Account"), NOTE("Note"),
}

/** One entry read from a file, before it is matched to your categories and accounts. */
data class ImportRow(
    val date: LocalDate?,
    val time: LocalTime?,
    val amountPaise: Long?,
    val type: TxType,
    val payee: String,
    val note: String = "",
    val category: String? = null,
    val account: String? = null,
)

object Columns {
    private val KEYS: List<Pair<Field, List<String>>> = listOf(
        Field.DEBIT to listOf("debit", "withdrawal", "withdrawals", "dr", "debit amount", "withdrawal amt", "paid out", "money out", "spent", "expense"),
        Field.CREDIT to listOf("credit", "deposit", "deposits", "cr", "credit amount", "deposit amt", "paid in", "money in", "received", "income"),
        Field.TYPE to listOf("type", "dr/cr", "cr/dr", "debit/credit", "txn type", "transaction type"),
        Field.DATE to listOf("date", "txn date", "transaction date", "tran date", "posting date", "value date", "day"),
        Field.TIME to listOf("time"),
        Field.AMOUNT to listOf("amount", "amt", "amount (inr)", "amount(inr)", "inr", "rs", "price", "cost", "total", "value", "transaction amount"),
        Field.PAYEE to listOf("description", "narration", "particulars", "details", "payee", "merchant", "remarks", "name", "item", "to", "paid to", "transaction details", "where"),
        Field.CATEGORY to listOf("category", "categories", "head"),
        Field.ACCOUNT to listOf("account", "mode", "bank", "payment mode", "payment method", "paid via", "card"),
        Field.NOTE to listOf("note", "notes", "comment", "comments", "memo"),
    )

    private fun norm(s: String) = s.lowercase().replace(Regex("[^a-z/() ]"), " ").replace(Regex("\\s+"), " ").trim()

    private fun fieldFor(header: String): Field? {
        val h = norm(header)
        if (h.isBlank() || "balance" in h || h.startsWith("ref") || "cheque" in h || "chq" in h) return null
        KEYS.forEach { (f, words) -> if (h in words) return f }
        // Partial matches, e.g. "Withdrawal Amt (INR)" or "Transaction Remarks".
        KEYS.forEach { (f, words) -> if (words.any { w -> w.length > 3 && h.contains(w) }) return f }
        return null
    }

    /** The header row: the first of the top 30 rows that names at least two known columns. */
    fun findHeader(t: Table): Int =
        t.take(30).indexOfFirst { r -> r.mapNotNull(::fieldFor).toSet().size >= 2 }.coerceAtLeast(0)

    /** Guessed mapping: field → column index. Each column and each field is used at most once. */
    fun guess(header: List<String>): Map<Field, Int> {
        val out = linkedMapOf<Field, Int>()
        header.forEachIndexed { i, h ->
            val f = fieldFor(h) ?: return@forEachIndexed
            if (f == Field.DATE && "value" in norm(h) && Field.DATE in out) return@forEachIndexed
            if (f !in out) out[f] = i
        }
        // An amount column plus debit/credit columns: the split columns are more precise.
        if (Field.DEBIT in out && Field.AMOUNT in out) out.remove(Field.AMOUNT)
        return out
    }

    /** Turns data rows into entries using [map]. Rows without an amount or a date come back with nulls. */
    fun rows(data: Table, map: Map<Field, Int>): List<ImportRow> {
        fun cell(r: List<String>, f: Field) = map[f]?.let { r.getOrNull(it) }?.trim().orEmpty()
        val dates = Dates.pick(data.map { cell(it, Field.DATE) })
        val amounts = data.map { Amounts.parse(cell(it, Field.AMOUNT)) }
        val mixedSigns = amounts.any { it != null && it.first < 0 } && amounts.any { it != null && it.first > 0 }
        return data.mapIndexed { i, r ->
            val (date, timeInDate) = dates.parse(cell(r, Field.DATE))
            val time = Dates.time(cell(r, Field.TIME)) ?: timeInDate
            val marker = cell(r, Field.TYPE).lowercase()
            val cat = cell(r, Field.CATEGORY).ifBlank { null }
            var amount: Long?
            var type = TxType.DEBIT
            val debit = Amounts.parse(cell(r, Field.DEBIT))?.first?.let(::abs)?.takeIf { it > 0 }
            val credit = Amounts.parse(cell(r, Field.CREDIT))?.first?.let(::abs)?.takeIf { it > 0 }
            if (debit != null || credit != null) {
                amount = debit ?: credit
                if (debit == null) type = TxType.CREDIT
            } else {
                val a = amounts[i]
                amount = a?.first?.let(::abs)
                type = when {
                    marker.startsWith("cr") || "credit" in marker || "income" in marker || "received" in marker || "deposit" in marker -> TxType.CREDIT
                    marker.isNotBlank() -> TxType.DEBIT
                    a?.second != null -> a.second!!
                    mixedSigns && a != null && a.first > 0 -> TxType.CREDIT
                    cat.equals("income", true) || cat.equals("salary", true) -> TxType.CREDIT
                    else -> TxType.DEBIT
                }
            }
            ImportRow(date, time, amount?.takeIf { it > 0 }, type, cell(r, Field.PAYEE), cell(r, Field.NOTE), cat, cell(r, Field.ACCOUNT).ifBlank { null })
        }
    }
}

object Amounts {
    /** "₹1,234.50", "-500", "(500)", "1,200 Dr" → paise with sign, plus a Dr/Cr marker if written. */
    fun parse(raw: String): Pair<Long, TxType?>? {
        var s = raw.trim().lowercase()
        if (s.isBlank() || s == "-") return null
        var marker: TxType? = null
        if (Regex("\\bdr\\.?$").containsMatchIn(s)) { marker = TxType.DEBIT; s = s.replace(Regex("\\bdr\\.?$"), "") }
        if (Regex("\\bcr\\.?$").containsMatchIn(s)) { marker = TxType.CREDIT; s = s.replace(Regex("\\bcr\\.?$"), "") }
        var negative = s.startsWith("(") && s.endsWith(")")
        s = s.replace(Regex("(₹|rs\\.?|inr|[(),\\s])"), "")
        if (s.startsWith("-")) { negative = true; s = s.drop(1) }
        if (s.startsWith("+")) s = s.drop(1)
        val v = s.toDoubleOrNull() ?: return null
        val paise = (v * 100).roundToLong()
        return (if (negative) -paise else paise) to marker
    }
}

/** Date reading that settles day-first vs month-first once for the whole column. */
object Dates {
    private val PATTERNS = listOf(
        "d/M/yyyy", "d/M/yy", "d-M-yyyy", "d-M-yy", "d.M.yyyy", "d.M.yy", "yyyy-M-d", "yyyy/M/d",
        "d MMM yyyy", "d-MMM-yyyy", "d-MMM-yy", "d MMM yy", "d MMMM yyyy", "d-MMMM-yyyy", "d/MMM/yyyy", "d/MMM/yy",
        "MMM d, yyyy", "MMM d yyyy", "MMMM d, yyyy", "EEE, d MMM yyyy",
        "M/d/yyyy", "M/d/yy", "M-d-yyyy",
    )
    private val FORMATTERS = PATTERNS.map { p ->
        DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(p.replace("yy", "uu").replace("uuuu", "uuuu"))
            .toFormatter(Locale.ENGLISH).withResolverStyle(java.time.format.ResolverStyle.SMART) to p
    }
    private val TIME_RE = Regex("(?:[T ]|^)(\\d{1,2}):(\\d{2})(?::(\\d{2}))?(?:\\.\\d+)?\\s*([ap]\\.?m\\.?)?", RegexOption.IGNORE_CASE)
    private val EXCEL_EPOCH = LocalDate.of(1899, 12, 30)

    class Picked(private val f: DateTimeFormatter?) {
        fun parse(raw: String): Pair<LocalDate?, LocalTime?> {
            val s = raw.trim()
            if (s.isBlank()) return null to null
            s.toDoubleOrNull()?.let { n -> if (n in 20000.0..80000.0) return serial(n) }
            val (datePart, time) = split(s)
            return (f?.let { runCatching { LocalDate.parse(datePart, it) }.getOrNull() }) to time
        }
    }

    /** Chooses the pattern that reads the most values; ties go to the earlier (day-first) one. */
    fun pick(values: List<String>): Picked {
        val texts = values.map { it.trim() }.filter { it.isNotBlank() && it.toDoubleOrNull() == null }.map { split(it).first }
        if (texts.isEmpty()) return Picked(null)
        val best = FORMATTERS.maxByOrNull { (f, _) -> texts.count { t -> runCatching { LocalDate.parse(t, f) }.isSuccess } }
        return Picked(best?.first)
    }

    fun time(raw: String): LocalTime? {
        if (raw.isBlank()) return null
        raw.trim().toDoubleOrNull()?.let { n -> if (n in 0.0..1.0) return fraction(n) }
        return split(" " + raw.trim()).second
    }

    private fun split(s: String): Pair<String, LocalTime?> {
        val m = TIME_RE.find(s) ?: return s to null
        var h = m.groupValues[1].toInt()
        val min = m.groupValues[2].toInt()
        val ap = m.groupValues[4].lowercase().replace(".", "")
        if (ap == "pm" && h < 12) h += 12
        if (ap == "am" && h == 12) h = 0
        val t = if (h in 0..23 && min in 0..59) LocalTime.of(h, min) else null
        return s.removeRange(m.range).trim().trimEnd(',') to t
    }

    private fun serial(n: Double): Pair<LocalDate, LocalTime?> {
        val day = EXCEL_EPOCH.plusDays(n.toLong())
        val frac = n - n.toLong()
        return day to (if (frac > 0.0001) fraction(frac) else null)
    }

    private fun fraction(f: Double): LocalTime = LocalTime.ofSecondOfDay(((f * 86400).roundToLong()).coerceIn(0, 86399)).withSecond(0)
}

/** JSON files: a Kanakku backup, or any list of objects (read like a sheet, keys as columns). */
object JsonRows {
    private val json = Json { ignoreUnknownKeys = true }

    fun isKanakkuBackup(text: String): Boolean = runCatching {
        (json.parseToJsonElement(text) as? JsonObject)?.get("app")?.let { (it as JsonPrimitive).content } == "kanakku"
    }.getOrDefault(false)

    fun table(text: String): Table {
        val root = json.parseToJsonElement(text.removePrefix("﻿"))
        val list: JsonArray = when (root) {
            is JsonArray -> root
            is JsonObject -> root.values.filterIsInstance<JsonArray>().maxByOrNull { it.size }
                ?: throw IllegalArgumentException("No list of entries found in this JSON")
            else -> throw IllegalArgumentException("No list of entries found in this JSON")
        }
        val objs = list.filterIsInstance<JsonObject>()
        require(objs.isNotEmpty()) { "The JSON list has no entries" }
        val keys = objs.flatMap { it.keys }.distinct()
        return listOf(keys) + objs.map { o -> keys.map { k -> text(o[k]) } }
    }

    private fun text(e: kotlinx.serialization.json.JsonElement?): String = when (e) {
        null, JsonNull -> ""
        is JsonPrimitive -> e.contentOrNull.orEmpty()
        else -> e.toString()
    }
}
