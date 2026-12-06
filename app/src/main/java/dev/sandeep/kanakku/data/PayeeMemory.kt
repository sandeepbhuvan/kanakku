package dev.sandeep.kanakku.data

/** How many entries a payee has with one category and account (one row of [ExpenseDao.payeeStats]). */
data class PayeeStat(
    val key: String,
    val name: String,
    val categoryId: Long?,
    val accountId: Long?,
    val n: Int,
    val total: Long,
    val lastAt: Long,
)

/** Everything Kanakku knows about one payee: your rule, and what it learned from your entries. */
data class PayeeInfo(
    val key: String,
    val name: String,
    val count: Int,
    val totalPaise: Long,
    val lastMillis: Long,
    val rule: PayeeRule?,
    val learnedCategoryId: Long?,
    val learnedAccountId: Long?,
) {
    /** Your rule's category, else the learned one. */
    val categoryId: Long? get() = rule?.categoryId ?: learnedCategoryId
    val accountId: Long? get() = rule?.accountId ?: learnedAccountId
    val displayName: String get() = rule?.name?.takeIf { it.isNotBlank() } ?: name
}

/**
 * Remembers payees without training any model: your own rules (set on the Payees screen) come first; otherwise
 * the category or account you use most for that payee, once it's clear (at least [MIN_ENTRIES] entries and
 * [MIN_SHARE] of them).
 */
object PayeeMemory {
    const val MIN_ENTRIES = 2
    const val MIN_SHARE = 0.6

    /** Matches the database's LOWER(TRIM(payee)). */
    fun key(payee: String): String = payee.trim().lowercase()

    /** Joins the per-category/account rows into one [PayeeInfo] per payee, most used first. */
    fun summarise(stats: List<PayeeStat>, rules: List<PayeeRule>): List<PayeeInfo> {
        val byRule = rules.associateBy { it.key }
        val infos = stats.groupBy { it.key }.map { (k, rows) ->
            val n = rows.sumOf { it.n }
            PayeeInfo(
                key = k,
                // The spelling used most recently.
                name = rows.maxBy { it.lastAt }.name.trim(),
                count = n, totalPaise = rows.sumOf { it.total }, lastMillis = rows.maxOf { it.lastAt },
                rule = byRule[k],
                learnedCategoryId = learned(rows.map { it.categoryId to it.n }),
                learnedAccountId = learned(rows.map { it.accountId to it.n }),
            )
        }
        // Rules for payees with no entries left still count.
        val orphans = rules.filter { r -> infos.none { it.key == r.key } }
            .map { PayeeInfo(it.key, it.name, 0, 0, 0, it, null, null) }
        return (infos + orphans).sortedWith(compareByDescending<PayeeInfo> { it.count }.thenByDescending { it.lastMillis })
    }

    /** The id used for most entries, when it's used for at least [MIN_ENTRIES] and [MIN_SHARE] of them. */
    fun learned(counts: List<Pair<Long?, Int>>): Long? {
        val known = counts.filter { it.first != null }.groupBy { it.first }.mapValues { (_, v) -> v.sumOf { it.second } }
        val all = counts.sumOf { it.second }
        val (id, n) = known.maxByOrNull { it.value } ?: return null
        return if (n >= MIN_ENTRIES && n >= all * MIN_SHARE) id else null
    }

    /**
     * What a new entry should get from its payee's memory.
     * - Category: your rule wins unless the speech named a category; a learned one only fills in for nothing or Others.
     * - Account: what you said wins; else the payee's account. (The default account is applied after this.)
     * - Payee: your rule's spelling.
     */
    data class Applied(val categoryId: Long?, val accountId: Long?, val payee: String)

    fun apply(
        categoryId: Long?, accountId: Long?, payee: String, info: PayeeInfo?,
        namedCategory: Boolean, othersId: Long?,
    ): Applied {
        if (info == null) return Applied(categoryId, accountId, payee)
        val cat = when {
            info.rule?.categoryId != null && !namedCategory -> info.rule.categoryId
            info.learnedCategoryId != null && (categoryId == null || categoryId == othersId) -> info.learnedCategoryId
            else -> categoryId
        }
        val acc = accountId ?: info.accountId
        return Applied(cat, acc, info.rule?.name?.takeIf { it.isNotBlank() } ?: payee)
    }

    /** "KSRTC → Transport, Cash" lines for Gemini, the [limit] most used payees. */
    fun promptLines(infos: List<PayeeInfo>, categories: List<Category>, accounts: List<Account>, limit: Int = 40): List<String> =
        infos.filter { it.count > 0 || it.rule != null }.take(limit).mapNotNull { p ->
            val cat = categories.firstOrNull { it.id == p.categoryId }?.name
            val acc = accounts.firstOrNull { it.id == p.accountId }?.displayName()
            if (cat == null && acc == null) null
            else p.displayName + " → " + listOfNotNull(cat, acc).joinToString(", ")
        }
}
