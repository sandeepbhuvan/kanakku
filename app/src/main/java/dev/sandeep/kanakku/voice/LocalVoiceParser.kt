package dev.sandeep.kanakku.voice

import dev.sandeep.kanakku.data.TxType
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.Month
import java.time.temporal.TemporalAdjusters

/**
 * Offline fallback: turns a transcript in English, Manglish or Malayalam into an expense.
 * Rules only, no AI. Whatever it misses, the confirm sheet asks for.
 */
object LocalVoiceParser {

    data class AccountAlias(val accountId: Long, val aliases: List<String>)

    data class Result(
        val amountPaise: Long?,
        val type: TxType,
        val payee: String,
        val category: String?,
        val accountId: Long?,
        val date: LocalDate?,
        val time: LocalTime?,
        /** The sum it worked out, e.g. "23000 ÷ 4", or "" when there was none. */
        val note: String = "",
    )

    fun parse(
        transcript: String,
        now: LocalDateTime,
        categories: List<String>,
        accounts: List<AccountAlias> = emptyList(),
        learned: (String) -> String? = { null },
    ): Result {
        val today = now.toLocalDate()
        // Sums first: "by 4" would otherwise be read as "at 4 o'clock".
        val (toks, note) = applyMath(tokenize(transcript))
        val used = BooleanArray(toks.size)

        val account = matchAccount(toks, used, accounts)
        val (date, dayPartFromTonight) = findDate(toks, used, today)
        val time = findTime(toks, used, dayPartFromTonight)
        val type = findType(toks)
        val amount = findAmount(toks, used)

        val payeeWords = toks.indices.filter { !used[it] && toks[it] !in STOP && !isNumberish(toks[it]) }.map { toks[it] }
        val payee = payeeWords.take(6).joinToString(" ") { w -> w.replaceFirstChar { c -> c.titlecase() } }

        val category = pickCategory(payee, toks, categories, learned, type)
        return Result(amount, type, payee, category, account, date, time, note)
    }

    // ---------------------------------------------------------------- arithmetic

    private val DIV = setOf("by", "divided", "÷", "/", "per")
    private val MUL = setOf("into", "x", "×", "times", "multiplied", "*")
    private val ADD = setOf("plus", "+")
    private val SPLIT = setOf("split", "share", "shared", "divide", "splitted")
    /** Words that end the list of names after "split with". */
    private val SPLIT_STOP = setOf("for", "on", "at", "in", "to", "by", "from", "via", "using", "paid", "spent", "rupees",
        "morning", "evening", "night", "afternoon", "lunch", "dinner", "breakfast", "last", "this", "today", "yesterday", "it", "was")

    /** Number (with an optional k/thousand/lakh after it) starting at i: value and how many tokens it took. */
    private fun numAt(t: List<String>, i: Int): Pair<Double, Int>? {
        val v = t.getOrNull(i)?.toDoubleOrNull() ?: return null
        val scale = SCALE[t.getOrNull(i + 1)]
        return if (scale != null) v * scale to 2 else v to 1
    }

    private fun fmt(v: Double): String =
        if (v % 1.0 == 0.0) v.toLong().toString() else String.format(java.util.Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')

    /** Replaces spoken sums with their result: "23000 by 4" → "5750". Returns the tokens and the working. */
    internal fun applyMath(input: List<String>): Pair<List<String>, String> {
        val t = input.toMutableList()
        val notes = mutableListOf<String>()
        var i = 0
        while (i < t.size) {
            val a = numAt(t, i)
            if (a == null) { i++; continue }
            var j = i + a.second
            val op = t.getOrNull(j)
            if (op != null && (op in DIV || op in MUL || op in ADD)) {
                var k = j + 1
                if (t.getOrNull(k) == "by") k++ // "divided by", "multiplied by"
                val b = numAt(t, k)
                // "500 by 4 pm" is a time, not a sum
                val isTime = op == "by" && t.getOrNull(k + b?.second.let { it ?: 1 }) in setOf("am", "pm", "oclock")
                if (b != null && !isTime) {
                    val (sym, r) = when (op) {
                        in DIV -> if (b.first == 0.0) null to a.first else "÷" to a.first / b.first
                        in MUL -> "×" to a.first * b.first
                        else -> "+" to a.first + b.first
                    }
                    if (sym != null) {
                        notes += "${fmt(a.first)} $sym ${fmt(b.first)}"
                        val end = k + b.second
                        repeat(end - i) { t.removeAt(i) }
                        t.add(i, fmt(Math.round(r * 100) / 100.0))
                        continue // the result may be the start of another sum
                    }
                }
            }
            i = j
        }
        // "split it with Sandeep, Medha and Mishal": the speaker's share = total ÷ (names + 1)
        val sw = t.indexOfFirst { it in SPLIT }
        if (sw >= 0) {
            // "with" may come a few words later: "split a biriyani with Medha" (the words between are the item)
            val k = (sw + 1..minOf(sw + 6, t.size - 1)).firstOrNull { t[it] == "with" } ?: -1
            if (k > 0) {
                val names = mutableListOf<String>()
                var e = k + 1
                while (e < t.size) {
                    val w = t[e]
                    if (w == "and" || w == "&") { e++; continue }
                    if (w.toDoubleOrNull() != null || w in SPLIT_STOP || w in YESTERDAY || w in TODAY || w in CURRENCY ||
                        CategoryKeywords.match(listOf(w), CategoryKeywords.CORE) != null) break
                    names += w; e++
                }
                val bigIdx = t.indices.filter { (it < sw || it >= e) && t[it].toDoubleOrNull() != null }.maxByOrNull { t[it].toDouble() }
                if (names.isNotEmpty() && names.size <= 20 && bigIdx != null) {
                    val n = names.size + 1
                    val big = t[bigIdx].toDouble()
                    val who = names.joinToString(", ") { it.replaceFirstChar { c -> c.titlecase() } }
                    notes += "Split $n ways with $who: ${fmt(big)} ÷ $n"
                    t[bigIdx] = fmt(Math.round(big / n * 100) / 100.0)
                    // Drop "with …names" and "split" so the people never become the payee; keep the item words between.
                    repeat(e - k) { t.removeAt(k) }
                    t.removeAt(sw)
                    if (sw > 0 && t.getOrNull(sw - 1) in setOf("i", "we")) t.removeAt(sw - 1)
                    return t to notes.joinToString(", ")
                }
            }
        }
        // "split between 3", "split 4 ways", "shared by 2 people": divide the biggest number by it
        val s = t.indexOfFirst { it in SPLIT }
        if (s >= 0) {
            var k = s + 1
            while (t.getOrNull(k) in setOf("between", "among", "by", "in", "into", "with", "equally")) k++
            val n = t.getOrNull(k)?.toIntOrNull() ?: WORD_NUM[t.getOrNull(k)]?.toInt()
            val bigIdx = t.indices.filter { it != k && t[it].toDoubleOrNull() != null }.maxByOrNull { t[it].toDouble() }
            if (n != null && n in 2..50 && bigIdx != null) {
                val big = t[bigIdx].toDouble()
                notes += "${fmt(big)} ÷ $n"
                t[bigIdx] = fmt(Math.round(big / n * 100) / 100.0)
                val drop = (s..k).toMutableSet()
                if (t.getOrNull(k + 1) in setOf("ways", "people", "persons", "of", "us")) drop += k + 1
                drop.sortedDescending().forEach { t.removeAt(it) }
            }
        }
        // "half of 500", "500 half"
        val h = t.indexOf("half")
        if (h >= 0) {
            val idx = listOf(h + 1, h + 2, h - 1).firstOrNull { t.getOrNull(it)?.toDoubleOrNull() != null }
            if (idx != null) {
                val v = t[idx].toDouble()
                notes += "${fmt(v)} ÷ 2"
                t[idx] = fmt(Math.round(v / 2 * 100) / 100.0)
                if (t.getOrNull(h + 1) == "of") t.removeAt(h + 1)
                t.removeAt(h)
            }
        }
        return t to notes.joinToString(", ")
    }

    // ---------------------------------------------------------------- tokens

    internal fun tokenize(s: String): List<String> {
        var t = s.lowercase()
            .replace("₹", " ₹ ")
            .replace(Regex("""(?<=\d),(?=\d)"""), "")
            .replace(Regex("""(?<=\d)/-"""), " rs ")
            .replace(Regex("""[!?;,"()\[\]]"""), " ")
        t = t.replace("a.m.", "am").replace("p.m.", "pm").replace("o'clock", "oclock")
        // "rs250" / "250rs" / "2k" → separate tokens
        t = t.replace(Regex("""\b(rs\.?|inr)(\d)"""), "$1 $2")
            .replace(Regex("""(\d)(rs|rupees|k)\b"""), "$1 $2")
        return t.split(Regex("""\s+""")).map { it.trim('.', '-', ':') }.filter { it.isNotEmpty() }
    }

    private fun isNumberish(w: String) = w.any { it.isDigit() } || w in CURRENCY

    // ---------------------------------------------------------------- account

    private fun matchAccount(toks: List<String>, used: BooleanArray, accounts: List<AccountAlias>): Long? {
        var best: Triple<Long, Int, Int>? = null // id, start, length
        for (a in accounts) for (alias in a.aliases) {
            val parts = tokenize(alias)
            if (parts.isEmpty()) continue
            for (i in 0..toks.size - parts.size) {
                if ((parts.indices).all { toks[i + it] == parts[it] } && (best == null || parts.size > best.third)) {
                    best = Triple(a.accountId, i, parts.size)
                }
            }
        }
        best ?: return null
        for (k in best.second until best.second + best.third) used[k] = true
        // "by / using / through / via" right before the account
        if (best.second > 0 && toks[best.second - 1] in setOf("by", "using", "through", "via", "with", "from")) used[best.second - 1] = true
        return best.first
    }

    // ---------------------------------------------------------------- date

    private enum class DayPart(val defaultHour: Int) { MORNING(9), NOON(13), EVENING(18), NIGHT(21) }

    private fun findDate(toks: List<String>, used: BooleanArray, today: LocalDate): Pair<LocalDate?, DayPart?> {
        // day before yesterday
        for (i in 0..toks.size - 3) {
            if (toks[i] == "day" && toks[i + 1] == "before" && toks[i + 2] == "yesterday") {
                mark(used, i, 3); return today.minusDays(2) to null
            }
        }
        toks.forEachIndexed { i, w ->
            when {
                w in YESTERDAY -> { used[i] = true; return today.minusDays(1) to null }
                w in DAY_BEFORE -> { used[i] = true; return today.minusDays(2) to null }
                w == "tonight" -> { used[i] = true; return today to DayPart.NIGHT }
                w in TODAY -> { used[i] = true; return today to null }
            }
        }
        // N days ago / N divasam munpu
        for (i in 0..toks.size - 3) {
            val n = toks[i].toIntOrNull() ?: WORD_NUM[toks[i]]?.toInt()
            if (n != null && n in 1..60 && toks[i + 1] in DAYS_WORD && toks[i + 2] in AGO) {
                mark(used, i, 3); return today.minusDays(n.toLong()) to null
            }
        }
        // weekday, optionally "last"
        toks.forEachIndexed { i, w ->
            val dow = weekday(w) ?: return@forEachIndexed
            used[i] = true
            val last = i > 0 && toks[i - 1] in setOf("last", "kazhinja", "കഴിഞ്ഞ")
            if (last) used[i - 1] = true
            var d = today.with(TemporalAdjusters.previousOrSame(dow))
            if (last && d == today) d = d.minusWeeks(1)
            if (i > 0 && toks[i - 1] == "on") used[i - 1] = true
            return d to null
        }
        // 05/12, 5-12-2026
        toks.forEachIndexed { i, w ->
            val m = Regex("""^(\d{1,2})[/-](\d{1,2})(?:[/-](\d{2,4}))?$""").find(w) ?: return@forEachIndexed
            val day = m.groupValues[1].toInt(); val mon = m.groupValues[2].toInt()
            val y = m.groupValues[3].takeIf { it.isNotEmpty() }?.toInt()?.let { if (it < 100) 2000 + it else it }
            val d = safeDate(y ?: today.year, mon, day) ?: return@forEachIndexed
            used[i] = true
            return (if (y == null && d.isAfter(today)) d.minusYears(1) else d) to null
        }
        // 5th december / december 5th / 5 dec
        for (i in toks.indices) {
            val month = monthOf(toks[i]) ?: continue
            val dayIdx = listOf(i - 1, i + 1).firstOrNull { it in toks.indices && ordinalDay(toks[it], allowPlain = true) != null } ?: continue
            val day = ordinalDay(toks[dayIdx], allowPlain = true)!!
            val d = safeDate(today.year, month.value, day) ?: continue
            used[i] = true; used[dayIdx] = true
            val start = minOf(i, dayIdx)
            if (start > 0 && toks[start - 1] == "on") used[start - 1] = true
            return (if (d.isAfter(today)) d.minusYears(1) else d) to null
        }
        // "on the 5th" — day of this month (or last month if still ahead)
        toks.forEachIndexed { i, w ->
            val day = ordinalDay(w, allowPlain = false) ?: return@forEachIndexed
            var d = safeDate(today.year, today.monthValue, day)
            if (d == null || d.isAfter(today)) d = safeDate(today.minusMonths(1).year, today.minusMonths(1).monthValue, day)
            d ?: return@forEachIndexed
            used[i] = true
            if (i > 0 && toks[i - 1] == "the") used[i - 1] = true
            if (i > 1 && toks[i - 2] == "on") used[i - 2] = true
            return d to null
        }
        return null to null
    }

    private fun weekday(w: String): DayOfWeek? {
        WEEKDAYS_EN[w]?.let { return it }
        for ((prefix, dow) in WEEKDAYS_ML) if (w.startsWith(prefix)) return dow
        return null
    }

    private fun monthOf(w: String): Month? {
        if (w == "sept") return Month.SEPTEMBER
        return Month.entries.firstOrNull { val n = it.name.lowercase(); n == w || (w.length == 3 && n.startsWith(w)) }
    }

    private fun ordinalDay(w: String, allowPlain: Boolean): Int? {
        val m = Regex("""^(\d{1,2})(st|nd|rd|th|aam|am|ന്)?$""").find(w) ?: return null
        if (!allowPlain && m.groupValues[2].isEmpty()) return null
        if (m.groupValues[2] == "am") return null // "5 am" is a time
        return m.groupValues[1].toInt().takeIf { it in 1..31 }
    }

    private fun safeDate(y: Int, m: Int, d: Int): LocalDate? = runCatching { LocalDate.of(y, m, d) }.getOrNull()

    // ---------------------------------------------------------------- time

    private fun findTime(toks: List<String>, used: BooleanArray, tonight: DayPart?): LocalTime? {
        var dayPart: DayPart? = tonight
        toks.forEachIndexed { i, w ->
            val p = DAY_PARTS[w] ?: DAY_PARTS_ML_PREFIX.firstOrNull { w.startsWith(it.first) }?.second
            if (p != null) { dayPart = p; used[i] = true }
        }

        var hour: Int? = null; var minute = 0; var ampm: String? = null
        for (i in toks.indices) {
            if (used[i]) continue
            val w = toks[i]
            val next = toks.getOrNull(i + 1)
            Regex("""^(\d{1,2})[:.](\d{2})(am|pm)?$""").find(w)?.let { m ->
                val h = m.groupValues[1].toInt(); val mi = m.groupValues[2].toInt()
                if (h <= 23 && mi <= 59) {
                    hour = h; minute = mi; used[i] = true
                    ampm = m.groupValues[3].ifEmpty { null } ?: next?.takeIf { it in AMPM }?.also { used[i + 1] = true }
                    if (i > 0 && toks[i - 1] in AT) used[i - 1] = true
                }
            }
            if (hour != null) break
            Regex("""^(\d{1,2})(am|pm)$""").find(w)?.let { m ->
                hour = m.groupValues[1].toInt(); ampm = m.groupValues[2]; used[i] = true
                if (i > 0 && toks[i - 1] in AT) used[i - 1] = true
            }
            if (hour != null) break
            val n = w.toIntOrNull()
            if (n != null && n in 1..12 && next != null && (next in AMPM || next in OCLOCK || OCLOCK_PREFIX.any { next.startsWith(it) })) {
                hour = n; used[i] = true; used[i + 1] = true
                if (next in AMPM) ampm = next
                if (i > 0 && toks[i - 1] in AT) used[i - 1] = true
                break
            }
            if (n != null && n in 0..23 && i > 0 && toks[i - 1] in AT && (next == null || next !in CURRENCY)) {
                hour = n; used[i] = true; used[i - 1] = true
                if (next in AMPM) { ampm = next; used[i + 1] = true }
                break
            }
        }

        val h0 = hour
        if (h0 == null) return dayPart?.let { LocalTime.of(it.defaultHour, 0) }
        var h = h0
        when {
            ampm == "pm" && h < 12 -> h += 12
            ampm == "am" && h == 12 -> h = 0
            ampm != null -> {}
            dayPart == DayPart.MORNING -> {}
            dayPart == DayPart.NOON || dayPart == DayPart.EVENING -> if (h < 12) h += 12
            dayPart == DayPart.NIGHT -> if (h in 6..11) h += 12 else if (h == 12) h = 0
            h in 1..7 -> h += 12 // "lunch at 2" means 14:00
        }
        return LocalTime.of(h % 24, minute)
    }

    // ---------------------------------------------------------------- type

    private fun findType(toks: List<String>): TxType {
        val joined = toks.joinToString(" ")
        if (toks.any { it in CREDIT_WORDS } || CREDIT_ML.any { joined.contains(it) } || joined.contains("got paid")) return TxType.CREDIT
        return TxType.DEBIT
    }

    // ---------------------------------------------------------------- amount

    private fun findAmount(toks: List<String>, used: BooleanArray): Long? {
        fun num(i: Int): Double? = toks.getOrNull(i)?.takeIf { !used[i] }?.toDoubleOrNull()

        // 1. number right after or before a currency word
        for (i in toks.indices) {
            if (used[i] || toks[i] !in CURRENCY) continue
            num(i + 1)?.let { v -> used[i] = true; used[i + 1] = true; return withScale(toks, used, i + 1, v) }
            num(i - 1)?.let { v -> used[i] = true; used[i - 1] = true; return paise(v) }
        }
        // 2. number with a scale word: 2k, 2 thousand, 2 ആയിരം
        for (i in toks.indices) {
            val v = num(i) ?: continue
            val scale = SCALE[toks.getOrNull(i + 1)]
            if (scale != null) { used[i] = true; used[i + 1] = true; markCurrencyAfter(toks, used, i + 2); return paise(v * scale) }
        }
        // 3. the largest plain number left (quantities are usually small: "2 coffee 240")
        val plain = toks.indices.filter { !used[it] && toks[it].toDoubleOrNull() != null }
        if (plain.isNotEmpty()) {
            val i = plain.maxBy { toks[it].toDouble() }
            used[i] = true; markCurrencyAfter(toks, used, i + 1)
            return paise(toks[i].toDouble())
        }
        // 4. number words: "two hundred fifty", "randu ayiram", "അഞ്ഞൂറ് രൂപ"
        return wordAmount(toks, used)
    }

    private fun withScale(toks: List<String>, used: BooleanArray, i: Int, v: Double): Long {
        val scale = SCALE[toks.getOrNull(i + 1)]
        if (scale != null) { used[i + 1] = true; return paise(v * scale) }
        return paise(v)
    }

    private fun markCurrencyAfter(toks: List<String>, used: BooleanArray, i: Int) {
        if (toks.getOrNull(i) in CURRENCY) used[i] = true
    }

    private fun wordAmount(toks: List<String>, used: BooleanArray): Long? {
        var i = 0
        while (i < toks.size) {
            if (used[i] || (WORD_NUM[toks[i]] == null && SCALE_WORDS[toks[i]] == null)) { i++; continue }
            var j = i; var total = 0L; var current = 0L; var hasScale = false
            while (j < toks.size && !used[j]) {
                val w = toks[j]
                val unit = WORD_NUM[w]; val scale = SCALE_WORDS[w]
                when {
                    scale == 100L -> { current = maxOf(current, 1) * 100; hasScale = true }
                    scale != null -> { total += maxOf(current, 1) * scale; current = 0; hasScale = true }
                    unit != null -> current += unit
                    w == "and" || w == "um" -> {}
                    else -> break
                }
                j++
            }
            val value = total + current
            val nextIsCurrency = toks.getOrNull(j) in CURRENCY
            val isEnglish = (i until j).any { toks[it] in EN_WORDS }
            // a lone "onnu" or "aaru" is often not a number; need a scale, currency or English words
            if (value > 0 && (hasScale || nextIsCurrency || isEnglish || j - i > 1)) {
                for (k in i until j) used[k] = true
                if (nextIsCurrency) used[j] = true
                return value * 100
            }
            i = j + 1
        }
        return null
    }

    private fun paise(v: Double): Long = Math.round(v * 100)

    private fun mark(used: BooleanArray, from: Int, n: Int) { for (k in from until from + n) used[k] = true }

    // ---------------------------------------------------------------- category

    /** A category named outright in [text] ("rent 15000", "put it under food"), else null. */
    fun namedCategory(text: String, categories: List<String>): String? {
        val toks = tokenize(text)
        return categories.firstOrNull { c ->
            val parts = tokenize(c)
            parts.isNotEmpty() && toks.size >= parts.size && toks.windowed(parts.size).any { it == parts }
        }
    }

    private fun pickCategory(payee: String, toks: List<String>, categories: List<String>, learned: (String) -> String?, type: TxType): String? {
        fun real(name: String?) = name?.let { n -> categories.firstOrNull { it.equals(n, ignoreCase = true) } }
        if (payee.isNotBlank()) real(learned(payee))?.let { return it }
        // a category named outright: "rent 15000", "food 200"
        for (c in categories) {
            val parts = tokenize(c)
            if (parts.isNotEmpty() && toks.windowed(parts.size).any { it == parts }) return c
        }
        CategoryKeywords.match(toks, categories)?.let { real(it) }?.let { return it }
        if (type == TxType.CREDIT) real("Income")?.let { return it }
        return null
    }

    // ---------------------------------------------------------------- vocab

    private val YESTERDAY = setOf("yesterday", "innale", "ennale", "inale", "ഇന്നലെ", "ഇന്നലെത്തെ")
    private val DAY_BEFORE = setOf("minyaannu", "minnaanu", "minyanu", "minjaannu", "minyannu", "മിനിഞ്ഞാന്ന്", "മിനിയാന്ന്")
    private val TODAY = setOf("today", "innu", "inn", "ഇന്ന്", "ഇന്നത്തെ")
    private val DAYS_WORD = setOf("days", "day", "divasam", "dhivasam", "ദിവസം")
    private val AGO = setOf("ago", "back", "munpu", "munbu", "mumbu", "munp", "മുമ്പ്", "മുൻപ്")
    private val AT = setOf("at", "@", "around", "by")
    private val AMPM = setOf("am", "pm")
    private val OCLOCK = setOf("oclock", "o'clock", "baje", "mani")
    private val OCLOCK_PREFIX = listOf("manik", "മണി")

    private val WEEKDAYS_EN = mapOf(
        "monday" to DayOfWeek.MONDAY, "tuesday" to DayOfWeek.TUESDAY, "wednesday" to DayOfWeek.WEDNESDAY,
        "thursday" to DayOfWeek.THURSDAY, "friday" to DayOfWeek.FRIDAY, "saturday" to DayOfWeek.SATURDAY, "sunday" to DayOfWeek.SUNDAY,
    )
    private val WEEKDAYS_ML = listOf(
        "thinkal" to DayOfWeek.MONDAY, "തിങ്കൾ" to DayOfWeek.MONDAY,
        "chovva" to DayOfWeek.TUESDAY, "ചൊവ്വ" to DayOfWeek.TUESDAY,
        "budhan" to DayOfWeek.WEDNESDAY, "ബുധൻ" to DayOfWeek.WEDNESDAY, "ബുധന" to DayOfWeek.WEDNESDAY,
        "vyazham" to DayOfWeek.THURSDAY, "vyaazham" to DayOfWeek.THURSDAY, "വ്യാഴ" to DayOfWeek.THURSDAY,
        "velliyazhcha" to DayOfWeek.FRIDAY, "vellyazhcha" to DayOfWeek.FRIDAY, "വെള്ളിയാഴ്ച" to DayOfWeek.FRIDAY,
        "shani" to DayOfWeek.SATURDAY, "ശനി" to DayOfWeek.SATURDAY,
        "njayar" to DayOfWeek.SUNDAY, "ഞായർ" to DayOfWeek.SUNDAY, "ഞായറാഴ്ച" to DayOfWeek.SUNDAY,
    )

    private val DAY_PARTS = mapOf(
        "morning" to DayPart.MORNING, "raavile" to DayPart.MORNING, "ravile" to DayPart.MORNING, "ravilae" to DayPart.MORNING,
        "noon" to DayPart.NOON, "afternoon" to DayPart.NOON, "ucha" to DayPart.NOON, "uchakku" to DayPart.NOON,
        "uchaykku" to DayPart.NOON, "uchakk" to DayPart.NOON, "lunchtime" to DayPart.NOON,
        "evening" to DayPart.EVENING, "vaikittu" to DayPart.EVENING, "vaikitt" to DayPart.EVENING, "vaikeettu" to DayPart.EVENING,
        "vaikunneram" to DayPart.EVENING, "vaikunnaram" to DayPart.EVENING,
        "night" to DayPart.NIGHT, "raathri" to DayPart.NIGHT, "rathri" to DayPart.NIGHT, "raatri" to DayPart.NIGHT,
    )
    private val DAY_PARTS_ML_PREFIX = listOf(
        "രാവിലെ" to DayPart.MORNING, "ഉച്ച" to DayPart.NOON, "വൈകിട്ട" to DayPart.EVENING, "വൈകീട്ട" to DayPart.EVENING,
        "വൈകുന്നേര" to DayPart.EVENING, "രാത്രി" to DayPart.NIGHT,
    )

    private val CREDIT_WORDS = setOf("received", "receive", "credited", "credit", "refund", "refunded", "cashback", "kitti", "kitty", "salary", "income")
    private val CREDIT_ML = listOf("കിട്ടി", "ശമ്പളം", "ക്രെഡിറ്റ്")

    private val CURRENCY = setOf("₹", "rs", "rs.", "inr", "rupees", "rupee", "rupaa", "rupa", "roopa", "roopaa", "roopakku", "rupakku", "രൂപ", "രൂപയ്ക്ക്", "രൂപയുടെ", "രൂപക്ക്", "bucks")
    private val SCALE = mapOf("k" to 1000.0, "thousand" to 1000.0, "ayiram" to 1000.0, "aayiram" to 1000.0, "ആയിരം" to 1000.0,
        "lakh" to 100000.0, "lakhs" to 100000.0, "lac" to 100000.0, "laksham" to 100000.0, "ലക്ഷം" to 100000.0)
    private val SCALE_WORDS = mapOf("hundred" to 100L, "nooru" to 100L, "നൂറ്" to 100L, "thousand" to 1000L, "ayiram" to 1000L,
        "aayiram" to 1000L, "ആയിരം" to 1000L, "lakh" to 100000L, "lakhs" to 100000L, "laksham" to 100000L, "ലക്ഷം" to 100000L)

    private val EN_WORDS = setOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve",
        "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen", "twenty", "thirty", "forty",
        "fifty", "sixty", "seventy", "eighty", "ninety", "hundred", "thousand")

    private val WORD_NUM: Map<String, Long> = buildMap {
        listOf("one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "eleven", "twelve", "thirteen",
            "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen").forEachIndexed { i, w -> put(w, i + 1L) }
        listOf("twenty", "thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety").forEachIndexed { i, w -> put(w, (i + 2) * 10L) }
        mapOf("onnu" to 1, "oru" to 1, "randu" to 2, "rendu" to 2, "moonnu" to 3, "munnu" to 3, "naalu" to 4, "nalu" to 4,
            "anchu" to 5, "anju" to 5, "aaru" to 6, "ezhu" to 7, "ettu" to 8, "onpathu" to 9, "ombathu" to 9, "pathu" to 10,
            "irupathu" to 20, "muppathu" to 30, "naalpathu" to 40, "nalpathu" to 40, "ambathu" to 50, "anpathu" to 50,
            "anbathu" to 50, "arupathu" to 60, "ezhupathu" to 70, "enpathu" to 80, "embathu" to 80, "thonnooru" to 90,
            "irunooru" to 200, "munnooru" to 300, "naanooru" to 400, "nanooru" to 400, "anjooru" to 500, "ananooru" to 500,
            "arunooru" to 600, "ezhunooru" to 700, "ennooru" to 800, "thollayiram" to 900).forEach { (k, v) -> put(k, v.toLong()) }
        mapOf("ഒന്ന്" to 1, "ഒരു" to 1, "രണ്ട്" to 2, "മൂന്ന്" to 3, "നാല്" to 4, "അഞ്ച്" to 5, "ആറ്" to 6, "ഏഴ്" to 7,
            "എട്ട്" to 8, "ഒമ്പത്" to 9, "ഒൻപത്" to 9, "പത്ത്" to 10, "ഇരുപത്" to 20, "മുപ്പത്" to 30, "നാല്പത്" to 40,
            "നാൽപത്" to 40, "അമ്പത്" to 50, "അൻപത്" to 50, "അറുപത്" to 60, "എഴുപത്" to 70, "എൺപത്" to 80, "തൊണ്ണൂറ്" to 90,
            "ഇരുന്നൂറ്" to 200, "മുന്നൂറ്" to 300, "നാനൂറ്" to 400, "അഞ്ഞൂറ്" to 500, "അറുന്നൂറ്" to 600, "അറുനൂറ്" to 600,
            "എഴുന്നൂറ്" to 700, "എഴുനൂറ്" to 700, "എണ്ണൂറ്" to 800, "തൊള്ളായിരം" to 900).forEach { (k, v) -> put(k, v.toLong()) }
    }

    private val STOP = setOf(
        "spent", "spend", "spending", "paid", "pay", "paying", "for", "at", "on", "in", "to", "the", "a", "an", "i", "my", "me",
        "and", "of", "from", "by", "using", "with", "via", "through", "was", "is", "it", "just", "today", "expense", "bought",
        "buy", "got", "received", "credited", "rupees", "rs", "₹", "inr", "add", "added", "record", "around", "about",
        "koduthu", "kodutthu", "koduthathu", "chilavu", "chelavu", "chilavaayi", "vaangi", "vangi", "ninnu", "kitti", "kitty",
        "aayi", "ayi", "il", "nu", "kku", "ku", "um", "oru", "ok", "okay", "it", "bill", "this", "that", "equally",
        "കൊടുത്തു", "ചെലവ്", "ചിലവ്", "വാങ്ങി", "നിന്ന്", "കിട്ടി", "ആയി", "ഒരു", "രൂപ", "രൂപയ്ക്ക്",
    )
}
