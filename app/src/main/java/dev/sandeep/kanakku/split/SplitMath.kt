package dev.sandeep.kanakku.split

import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToLong

const val ME = "Me"

/** What Gemini sends back for a split. Amounts in rupees. */
@Serializable
data class AiSplit(
    val transcript: String = "",
    val merchant: String? = null,
    val category: String? = null,
    val people: List<String> = emptyList(),
    val items: List<AiItem> = emptyList(),
    val extras: List<AiExtra> = emptyList(),
    val total: Double? = null,
    val shares: List<AiShare> = emptyList(),
)

@Serializable data class AiItem(
    val name: String,
    val amount: Double = 0.0,
    val sharedBy: List<String> = emptyList(),
    /** Price of one, when they said "20 each" or the bill prints a rate. */
    val unitPrice: Double? = null,
    /** How many each person had, when they said so. */
    val quantities: List<AiQty> = emptyList(),
)
@Serializable data class AiQty(val person: String, val qty: Double)
@Serializable data class AiExtra(val name: String, val amount: Double)
@Serializable data class AiShare(val person: String, val kind: String, val value: Double)

/**
 * A line on the bill. [amountPaise] is the line total.
 * - [units]: how many each person had. Empty = everyone in the split, equally. Someone missing or at 0 had none.
 * - [byQuantity]: show + and − per person instead of ticks.
 * - [unitPaise]: set when the price is for one; then [amountPaise] is that × all the units.
 */
data class SplitItem(
    val name: String,
    val amountPaise: Long,
    val units: Map<String, Double> = emptyMap(),
    val byQuantity: Boolean = false,
    val unitPaise: Long? = null,
) {
    /** Everyone ticked on an item, each counted once. */
    constructor(name: String, amountPaise: Long, sharedBy: Set<String>) : this(name, amountPaise, sharedBy.associateWith { 1.0 })

    /** The people who had some of it; empty = everyone. */
    val sharedBy: Set<String> get() = units.filterValues { it > 0 }.keys

    val totalUnits: Double get() = units.values.sum()

    /** Sets [person]'s quantity, keeping the line total in step when the price is for one. */
    fun withUnits(person: String, qty: Double): SplitItem = copy(units = units + (person to qty.coerceAtLeast(0.0))).priced()

    /** Price for one (or null for a line total), with the line total worked out. */
    fun withUnitPrice(unit: Long?): SplitItem = copy(unitPaise = unit).priced().let { if (unit == null) it.copy(amountPaise = amountPaise) else it }

    private fun priced(): SplitItem = unitPaise?.let { copy(amountPaise = Math.round(it * totalUnits)) } ?: this
}

/** Tax, service, tip, delivery (positive) or a discount (negative); spread in proportion to what each person had. */
data class SplitExtra(val name: String, val amountPaise: Long)

enum class ShareKind(private val fixed: String?) {
    AMOUNT(null), PERCENT("%"), PARTS("parts");
    val label: String get() = fixed ?: dev.sandeep.kanakku.util.Money.symbol
}

/** An explicit share of a total when there are no items: "Medha pays 40%", "Arun pays 500", "I pay double". */
data class Share(val person: String, val kind: ShareKind, val value: Double)

data class SplitResult(
    /** Each person's share in paise, in the order of the people list. */
    val perPerson: Map<String, Long>,
    /** What makes up each person's share: item or extra name → paise. */
    val breakdown: Map<String, List<Pair<String, Long>>>,
    /** What the parts add up to. */
    val computedTotal: Long,
    /** Set when the parts don't match the bill total that was given, with the gap in paise (bill − parts). */
    val gapPaise: Long,
)

object SplitMath {

    fun compute(people: List<String>, items: List<SplitItem>, extras: List<SplitExtra>, totalPaise: Long?, shares: List<Share>): SplitResult {
        val ppl = people.distinct()
        val per = LinkedHashMap<String, Long>().apply { ppl.forEach { put(it, 0L) } }
        val parts = ppl.associateWith { mutableListOf<Pair<String, Long>>() }
        if (ppl.isEmpty()) return SplitResult(per, parts, 0, totalPaise ?: 0)

        if (items.isNotEmpty()) {
            for (item in items) {
                // By how many each person had; nobody marked means everyone equally.
                val had = item.units.filter { it.key in per && it.value > 0 }
                val sharers = if (had.isEmpty()) ppl else ppl.filter { it in had }
                val weights = if (had.isEmpty()) sharers.map { 1.0 } else sharers.map { had[it]!! }
                allocate(item.amountPaise, weights).forEachIndexed { i, p ->
                    per[sharers[i]] = per[sharers[i]]!! + p
                    if (p != 0L) parts[sharers[i]]!! += (if (item.byQuantity && had.isNotEmpty()) "${item.name} ×${trim(weights[i])}" else item.name) to p
                }
            }
            val subtotals = ppl.map { per[it]!!.toDouble().coerceAtLeast(0.0) }
            val weights = if (subtotals.sum() > 0) subtotals else ppl.map { 1.0 }
            for (e in extras) {
                allocate(e.amountPaise, weights).forEachIndexed { i, p ->
                    per[ppl[i]] = per[ppl[i]]!! + p
                    if (p != 0L) parts[ppl[i]]!! += e.name to p
                }
            }
            val sum = per.values.sum()
            return SplitResult(per, parts, sum, if (totalPaise != null) totalPaise - sum else 0)
        }

        // No items: a total, maybe with explicit shares.
        val total = (totalPaise ?: 0) + extras.sumOf { it.amountPaise }
        var rest = total
        val fixed = shares.filter { it.person in per && it.kind != ShareKind.PARTS }
        for (s in fixed) {
            val p = when (s.kind) {
                ShareKind.AMOUNT -> (s.value * 100).roundToLong()
                ShareKind.PERCENT -> (total * s.value / 100.0).roundToLong()
                ShareKind.PARTS -> 0L
            }
            per[s.person] = per[s.person]!! + p
            parts[s.person]!! += (if (s.kind == ShareKind.PERCENT) "${trim(s.value)}% of the bill" else "Fixed share") to p
            rest -= p
        }
        val fixedPeople = fixed.map { it.person }.toSet()
        val sharing = ppl.filter { it !in fixedPeople }
        val weights = sharing.map { p -> shares.firstOrNull { it.person == p && it.kind == ShareKind.PARTS }?.value?.coerceAtLeast(0.0) ?: 1.0 }
        if (sharing.isNotEmpty() && weights.sum() > 0) {
            allocate(rest, weights).forEachIndexed { i, p ->
                per[sharing[i]] = per[sharing[i]]!! + p
                if (p != 0L) parts[sharing[i]]!! += (if (weights[i] != 1.0) "${trim(weights[i])} parts of the rest" else "Equal share") to p
            }
            rest = 0
        }
        val sum = per.values.sum()
        return SplitResult(per, parts, sum, total - sum)
    }

    /**
     * Splits [total] paise by [weights] so the parts add up exactly. Leftover paise go to the largest
     * remainders, earlier people first on ties.
     */
    fun allocate(total: Long, weights: List<Double>): List<Long> {
        if (weights.isEmpty()) return emptyList()
        val w = weights.map { it.coerceAtLeast(0.0) }
        val sumW = w.sum().takeIf { it > 0 } ?: return allocate(total, weights.map { 1.0 })
        val sign = if (total < 0) -1 else 1
        val t = abs(total)
        val exact = w.map { t * it / sumW }
        val base = exact.map { floor(it).toLong() }.toMutableList()
        var left = t - base.sum()
        exact.indices.sortedWith(compareByDescending<Int> { exact[it] - floor(exact[it]) }.thenBy { it }).forEach { i ->
            if (left > 0 && w[i] > 0) { base[i]++; left-- }
        }
        return base.map { it * sign }
    }

    fun trim(v: Double) = if (v == floor(v)) v.toLong().toString() else v.toString()
}

/** Matches spoken or typed names to the people you already have. */
object Names {
    fun match(name: String, known: List<String>): String? {
        val n = clean(name)
        if (n.isBlank()) return null
        if (n in setOf("me", "i", "myself", "njan", "ഞാൻ", "ente", "self", "you")) return ME
        known.firstOrNull { clean(it) == n }?.let { return it }
        if (n.length >= 4) known.firstOrNull { k -> clean(k).length >= 4 && distance(clean(k), n) <= 1 }?.let { return it }
        known.firstOrNull { k -> clean(k).split(' ').firstOrNull() == n }?.let { return it }
        return null
    }

    fun title(s: String) = s.trim().split(Regex("\\s+")).joinToString(" ") { w -> w.lowercase().replaceFirstChar { it.titlecase() } }

    private fun clean(s: String) = s.trim().lowercase().replace(Regex("[^\\p{L}\\p{N} ]"), "").replace(Regex("\\s+"), " ")

    internal fun distance(a: String, b: String): Int {
        if (abs(a.length - b.length) > 1) return 2
        val d = Array(a.length + 1) { IntArray(b.length + 1) }
        for (i in 0..a.length) d[i][0] = i
        for (j in 0..b.length) d[0][j] = j
        for (i in 1..a.length) for (j in 1..b.length) {
            d[i][j] = minOf(d[i - 1][j] + 1, d[i][j - 1] + 1, d[i - 1][j - 1] + if (a[i - 1] == b[j - 1]) 0 else 1)
            if (i > 1 && j > 1 && a[i - 1] == b[j - 2] && a[i - 2] == b[j - 1]) d[i][j] = minOf(d[i][j], d[i - 2][j - 2] + 1)
        }
        return d[a.length][b.length]
    }
}
