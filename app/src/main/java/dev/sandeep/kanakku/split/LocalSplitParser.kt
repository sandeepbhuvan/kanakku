package dev.sandeep.kanakku.split

import dev.sandeep.kanakku.voice.LocalVoiceParser
import java.time.LocalDateTime
import kotlin.math.roundToLong

/** What the offline readers make of a split; the same shape the screen gets from Gemini. */
data class SplitGuess(
    val people: List<String>,
    val items: List<SplitItem> = emptyList(),
    val extras: List<SplitExtra> = emptyList(),
    val totalPaise: Long? = null,
    val merchant: String? = null,
)

/** No-AI reading of typed or spoken splits and of bill text from the phone's text reader. */
object LocalSplitParser {
    private val NUM = Regex("(?<![\\p{L}\\d])(\\d{1,3}(?:,\\d{2,3})+|\\d+)(?:\\.(\\d{1,2}))?\\s*(k)?(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
    private val STOP = setOf(
        "and", "with", "between", "among", "split", "share", "shared", "for", "the", "a", "at", "of", "to", "i", "me", "my", "we", "us",
        "rs", "rupees", "total", "bill", "paid", "pay", "pays", "each", "equally", "dinner", "lunch", "breakfast", "yesterday", "today",
        "um", "umm", "aayi", "koode", "kude", "ottu",
    )

    fun amounts(s: String): List<Long> = NUM.findAll(s).map { m ->
        val whole = m.groupValues[1].replace(",", "").toLong()
        val dec = m.groupValues[2].padEnd(2, '0').ifBlank { "00" }.toLong()
        val paise = whole * 100 + dec
        if (m.groupValues[3].isNotEmpty()) paise * 1000 else paise
    }.toList()

    /** "dinner at Paragon 2400 with Medha, Arun and Sandeep" or "biryani 300, juice 120 with Medha". */
    fun parseText(text: String, known: List<String>): SplitGuess {
        val people = linkedSetOf(ME)
        // Names after "with"/"between": "with Medha, Arun and Sandeep"
        Regex("(?:with|between|among|koode|kude)\\s+(.+)", RegexOption.IGNORE_CASE).find(text)?.groupValues?.get(1)?.let { tail ->
            tail.split(Regex("\\s*(?:,|&|\\band\\b|\\bum\\b|\\.)\\s*", RegexOption.IGNORE_CASE)).forEach { chunk ->
                val words = chunk.trim().split(Regex("\\s+")).takeWhile { w -> w.isNotBlank() && w.lowercase() !in STOP && NUM.find(w) == null }
                val name = words.take(2).joinToString(" ")
                if (name.isNotBlank()) people += Names.match(name, known) ?: Names.title(name)
            }
        }
        // Known people named anywhere.
        val toks = text.split(Regex("[^\\p{L}]+")).filter { it.isNotBlank() }
        toks.forEach { t -> if (t.lowercase() !in STOP) Names.match(t, known)?.let { people += it } }

        val merchant = Regex("\\bat\\s+([\\p{L}][\\p{L}'&]*(?:\\s+[\\p{L}][\\p{L}'&]*)?)", RegexOption.IGNORE_CASE).find(text)
            ?.groupValues?.get(1)?.split(Regex("\\s+"))?.takeWhile { it.lowercase() !in STOP && Names.match(it, known) == null }
            ?.joinToString(" ")?.ifBlank { null }?.let(Names::title)

        // Items: two or more "thing price" pieces.
        val pieces = text.split(Regex("[,;\\n]|\\band\\b", RegexOption.IGNORE_CASE)).mapNotNull { seg ->
            val nums = amounts(seg)
            val words = seg.replace(NUM, " ").split(Regex("[^\\p{L}]+")).filter { w ->
                w.length > 1 && w.lowercase() !in STOP && Names.match(w, known) == null && !people.any { it.equals(w, true) }
            }
            if (nums.size == 1 && words.isNotEmpty()) SplitItem(Names.title(words.joinToString(" ")), nums[0]) else null
        }
        if (pieces.size >= 2) return SplitGuess(people.toList(), items = pieces, merchant = merchant)

        val total = amounts(text).maxOrNull()
            ?: LocalVoiceParser.parse(text.replace(Regex("\\b(split|share|with|between)\\b", RegexOption.IGNORE_CASE), " "), LocalDateTime.now(), emptyList(), emptyList()).amountPaise
        return SplitGuess(people.toList(), totalPaise = total, merchant = merchant)
    }

    private val TOTAL = Regex("\\b(grand\\s*total|net\\s*(amount|total|payable)|total\\s*(amount|payable|due)?|amount\\s*payable|bill\\s*amount|to\\s*pay)\\b", RegexOption.IGNORE_CASE)
    private val SUBTOTAL = Regex("\\b(sub\\s*-?\\s*total|item\\s*total|taxable)\\b", RegexOption.IGNORE_CASE)
    private val TAX = Regex("\\b(c?gst|sgst|igst|vat|tax|service\\s*(charge|tax)?|s\\.?\\s*c\\.?|tip|delivery|packing|packaging|round(ed)?\\s*(off)?|r\\.?\\s*off)\\b", RegexOption.IGNORE_CASE)
    private val DISCOUNT = Regex("\\b(discount|disc|offer|coupon|savings?|less)\\b", RegexOption.IGNORE_CASE)
    private val NOISE = Regex("\\b(gstin|fssai|invoice|bill\\s*no|order\\s*no|table|cashier|phone|ph|mob|tel|date|time|thank|visit|www|cin|pan|kot|guest|pax|qty|rate|amount\\s*$)\\b", RegexOption.IGNORE_CASE)

    /** Bill text read by the phone, one line per row. Lines ending in an amount become items. */
    fun parseBill(text: String, known: List<String>): SplitGuess {
        val items = mutableListOf<SplitItem>()
        val extras = mutableListOf<SplitExtra>()
        var total: Long? = null
        val lines = text.lines().map { it.trim() }.filter { it.isNotBlank() }
        val merchant = lines.firstOrNull { l -> l.count { it.isLetter() } >= 3 && amounts(l).isEmpty() && !NOISE.containsMatchIn(l) }?.let(Names::title)
        for (line in lines) {
            val nums = amounts(line)
            if (nums.isEmpty()) continue
            val last = nums.last()
            val name = line.replace(NUM, " ").replace(Regex("[₹:*xX@|]|\\brs\\.?", RegexOption.IGNORE_CASE), " ").replace(Regex("\\s+"), " ").trim()
            when {
                SUBTOTAL.containsMatchIn(line) -> {}
                TOTAL.containsMatchIn(line) -> total = last
                DISCOUNT.containsMatchIn(line) -> extras += SplitExtra(Names.title(name).ifBlank { "Discount" }, -last)
                TAX.containsMatchIn(line) -> {
                    // "CGST 2.5% 12.50": the last number is the amount, not the rate.
                    if (!line.trim().endsWith("%")) extras += SplitExtra(Names.title(name.replace(Regex("\\d+(\\.\\d+)?\\s*%"), "").trim()).ifBlank { "Tax" }, last)
                }
                NOISE.containsMatchIn(line) -> {}
                name.count { it.isLetter() } >= 2 && last in 100..100_000_00 -> items += SplitItem(Names.title(name), last)
            }
        }
        return SplitGuess(listOf(ME), items, extras, total, merchant)
    }

    /** Converts Gemini's answer, matching names to your people. */
    fun fromAi(a: AiSplit, known: List<String>): Pair<SplitGuess, List<Share>> {
        fun person(n: String) = Names.match(n, known) ?: Names.title(n)
        val people = linkedSetOf<String>().apply { a.people.forEach { add(person(it)) } }
        if (people.isEmpty()) people += ME
        fun paise(r: Double) = (r * 100).roundToLong()
        val items = a.items.filter { it.name.isNotBlank() }.map { i ->
            val qty = i.quantities.filter { it.qty > 0 }.groupBy { person(it.person) }.mapValues { (_, v) -> v.sumOf { it.qty } }
            when {
                // "Roti 20 each, I had 2 and Medha 1": the app multiplies, not Gemini.
                qty.isNotEmpty() && i.unitPrice != null ->
                    SplitItem(i.name.trim(), 0, qty, byQuantity = true).withUnitPrice(paise(i.unitPrice))
                qty.isNotEmpty() -> SplitItem(i.name.trim(), paise(i.amount), qty, byQuantity = qty.values.any { it != 1.0 })
                else -> SplitItem(i.name.trim(), paise(i.amount), i.sharedBy.map(::person).toSet())
            }
        }
        items.flatMap { it.units.keys }.forEach { people += it }
        val shares = a.shares.mapNotNull { s ->
            val kind = runCatching { ShareKind.valueOf(s.kind.uppercase()) }.getOrNull() ?: return@mapNotNull null
            Share(person(s.person).also { people += it }, kind, s.value)
        }
        return SplitGuess(people.toList(), items, a.extras.map { SplitExtra(it.name.trim(), paise(it.amount)) }, a.total?.let(::paise), a.merchant?.trim()?.ifBlank { null }) to shares
    }
}
