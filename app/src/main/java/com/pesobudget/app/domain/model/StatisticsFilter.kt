package com.pesobudget.app.domain.model

import java.net.URLDecoder
import java.net.URLEncoder

/** Which kind of splits Statistics adds up. */
enum class StatsTypeFilter { ALL, INCOME_ONLY, EXPENSE_ONLY }

/**
 * What Statistics narrows its figures to, besides the date range. Every dimension that is set
 * must match the same split: a split counts only when its wallet, its category, one of its tags
 * and its type all pass. Empty sets and [StatsTypeFilter.ALL] mean "no restriction".
 */
data class StatisticsFilter(
    /** Null means every wallet. */
    val walletId: Long? = null,
    /** Empty means every category. */
    val categoryIds: Set<Long> = emptySet(),
    /** Empty means every tag; otherwise a split needs at least one of these tags. */
    val tagIds: Set<Long> = emptySet(),
    val type: StatsTypeFilter = StatsTypeFilter.ALL,
    /** Text a split must contain, as in History's search; blank means no search. */
    val searchQuery: String = "",
    /** Smallest split amount in centavos, inclusive; null means no lower bound. */
    val amountMin: Long? = null,
    /** Largest split amount in centavos, inclusive; null means no upper bound. */
    val amountMax: Long? = null,
    /**
     * A transaction whose date starts the period: from its date and time until now, in place of
     * the period picker. Null means the picker's period is used.
     */
    val dateAnchorTransactionId: Long? = null,
) {
    /** What is searched for: the text without the spaces around it. */
    val searchText: String get() = searchQuery.trim()

    val isActive: Boolean
        get() = walletId != null || categoryIds.isNotEmpty() || tagIds.isNotEmpty() ||
            type != StatsTypeFilter.ALL || searchText.isNotEmpty() || amountMin != null ||
            amountMax != null || dateAnchorTransactionId != null

    val includesIncome: Boolean get() = type != StatsTypeFilter.EXPENSE_ONLY
    val includesExpense: Boolean get() = type != StatsTypeFilter.INCOME_ONLY

    /**
     * Transfer fees have no category, tag, type, search text or split amount, so they are part
     * of the totals only while none of those narrows them.
     */
    val includesFees: Boolean
        get() = categoryIds.isEmpty() && tagIds.isEmpty() && type == StatsTypeFilter.ALL &&
            searchText.isEmpty() && amountMin == null && amountMax == null

    /** The same filter without the wallet, categories or tags that no longer exist. */
    fun keeping(
        walletIds: Set<Long>,
        categories: Set<Long>,
        tags: Set<Long>,
    ): StatisticsFilter = copy(
        walletId = walletId?.takeIf { it in walletIds },
        categoryIds = categoryIds.intersect(categories),
        tagIds = tagIds.intersect(tags),
    )

    /**
     * One line for DataStore: `w=3;c=1,2;t=4;type=INCOME_ONLY;q=lunch;min=100;max=900;a=7`,
     * leaving out what is not set. The search text is URL-encoded so it cannot break the line.
     */
    fun encode(): String = buildList {
        walletId?.let { add("w=$it") }
        if (categoryIds.isNotEmpty()) add("c=" + categoryIds.sorted().joinToString(","))
        if (tagIds.isNotEmpty()) add("t=" + tagIds.sorted().joinToString(","))
        if (type != StatsTypeFilter.ALL) add("type=${type.name}")
        if (searchText.isNotEmpty()) add("q=" + URLEncoder.encode(searchText, "UTF-8"))
        amountMin?.let { add("min=$it") }
        amountMax?.let { add("max=$it") }
        dateAnchorTransactionId?.let { add("a=$it") }
    }.joinToString(";")

    companion object {
        val NONE = StatisticsFilter()

        /** Anything unreadable gives [NONE]; a damaged value never stops Statistics opening. */
        fun decode(text: String?): StatisticsFilter {
            if (text.isNullOrBlank()) return NONE
            var filter = NONE
            for (part in text.split(';')) {
                val key = part.substringBefore('=', "")
                val value = part.substringAfter('=', "")
                filter = when (key) {
                    "w" -> value.toLongOrNull()?.let { filter.copy(walletId = it) } ?: filter
                    "c" -> filter.copy(categoryIds = ids(value))
                    "t" -> filter.copy(tagIds = ids(value))
                    "type" -> StatsTypeFilter.entries.find { it.name == value }
                        ?.let { filter.copy(type = it) } ?: filter
                    "q" -> filter.copy(searchQuery = decodeText(value))
                    "min" -> value.toLongOrNull()?.let { filter.copy(amountMin = it) } ?: filter
                    "max" -> value.toLongOrNull()?.let { filter.copy(amountMax = it) } ?: filter
                    "a" -> value.toLongOrNull()
                        ?.let { filter.copy(dateAnchorTransactionId = it) } ?: filter
                    else -> filter
                }
            }
            return filter
        }

        private fun decodeText(value: String): String =
            try {
                URLDecoder.decode(value, "UTF-8")
            } catch (e: IllegalArgumentException) {
                ""
            }

        private fun ids(value: String): Set<Long> =
            value.split(',').mapNotNull { it.toLongOrNull() }.toSet()
    }
}
