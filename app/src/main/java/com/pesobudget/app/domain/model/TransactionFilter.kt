package com.pesobudget.app.domain.model

import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import java.net.URLDecoder
import java.net.URLEncoder
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/** Whether the list is narrowed by the "hide from statistics" flag. */
enum class HiddenFilter { ANY, ONLY_HIDDEN, ONLY_SHOWN }

/** Which kind of splits Statistics adds up: the three states its Type chip offers. */
enum class StatsTypeFilter { ALL, INCOME_ONLY, EXPENSE_ONLY }

/** Start inclusive, end exclusive, both in epoch milliseconds. */
data class EffectiveRange(val startMillis: Long, val endMillisExclusive: Long)

/**
 * The dates a filter allows. Three ways to say it, plus "any time", which is History's default:
 * a [Preset] (relative, like This month, or a picked month or year), a [Custom] pair of days,
 * or an [Anchor], which runs from a transaction until now.
 */
sealed interface FilterDateRange {
    /** No date restriction. */
    object AnyTime : FilterDateRange {
        override fun toString() = "AnyTime"
    }

    /** A named period; [day] is the picked day inside a month or year picked from a picker. */
    data class Preset(val preset: RangePreset, val day: LocalDate? = null) : FilterDateRange

    /** Both days inclusive; a missing day means today, as for the period pickers. */
    data class Custom(val start: LocalDate? = null, val end: LocalDate? = null) : FilterDateRange

    /**
     * From the date and time of [transactionId] until now, or until [pinnedEnd] (epoch
     * milliseconds) when one is set. The range derives from the transaction, so it follows
     * edits to its date. [fallback] is what applies when the anchor is taken off or its
     * transaction no longer exists.
     */
    data class Anchor(
        val transactionId: Long,
        val pinnedEnd: Long? = null,
        val fallback: FilterDateRange = AnyTime,
    ) : FilterDateRange

    /** The period picker's choice behind this range, ignoring an anchor; null for any time. */
    fun selection(): RangeSelection? = when (this) {
        AnyTime -> null
        is Preset -> RangeSelection(preset, day, null)
        is Custom -> RangeSelection(RangePreset.CUSTOM, start, end)
        is Anchor -> fallback.selection()
    }

    /** This range without an anchor on top of it. */
    fun withoutAnchor(): FilterDateRange = if (this is Anchor) fallback.withoutAnchor() else this

    /**
     * Start and end in milliseconds, as of [now]; null for any time. An anchor whose
     * transaction [anchorLookup] cannot find (it was deleted) gives way to its [Anchor.fallback].
     * The anchor transaction itself is inside: its start is inclusive, and the end is the later
     * of now (or the pinned end) and the start, plus one millisecond.
     */
    fun resolve(
        now: Long,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
        anchorLookup: (Long) -> Long?,
    ): EffectiveRange? = when (this) {
        AnyTime -> null
        is Preset, is Custom -> {
            val today = Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
            val days = checkNotNull(selection()).resolve(today, firstDayOfWeek)
            EffectiveRange(days.startMillis(zone), days.endMillisExclusive(zone))
        }
        is Anchor -> anchorLookup(transactionId)
            ?.let { start -> EffectiveRange(start, maxOf(pinnedEnd ?: now, start) + 1) }
            ?: fallback.resolve(now, zone, firstDayOfWeek, anchorLookup)
    }

    companion object {
        /** The range a picker's [selection] stands for; null is any time. */
        fun of(selection: RangeSelection?): FilterDateRange = when {
            selection == null -> AnyTime
            selection.preset == RangePreset.CUSTOM ->
                Custom(selection.customStart, selection.customEnd)
            else -> Preset(
                selection.preset,
                selection.customStart.takeIf {
                    selection.preset == RangePreset.MONTH_PICKER ||
                        selection.preset == RangePreset.YEAR_PICKER
                },
            )
        }
    }
}

/** What Statistics shows until another period is chosen. */
val STATS_DEFAULT_RANGE: FilterDateRange = FilterDateRange.of(RangeSelection.DEFAULT)

/**
 * What History and Statistics narrow their figures to: one model, one meaning, in both. Each tab
 * keeps an instance of its own. Different kinds of filter are combined with AND, values within
 * one kind with OR; empty sets, null bounds and [FilterDateRange.AnyTime] mean "no restriction".
 */
data class TransactionFilter(
    /** Text a transaction (or split) must contain; blank means no search. */
    val searchQuery: String = "",
    /** Empty means every type; Statistics only ever has income and expense in it. */
    val types: Set<TransactionType> = emptySet(),
    val walletIds: Set<Long> = emptySet(),
    val categoryIds: Set<Long> = emptySet(),
    /** Empty means every tag; otherwise at least one of these tags is needed. */
    val tagIds: Set<Long> = emptySet(),
    /** Smallest amount in centavos, inclusive; null means no lower bound. */
    val amountMin: Long? = null,
    /** Largest amount in centavos, inclusive; null means no upper bound. */
    val amountMax: Long? = null,
    val dateRange: FilterDateRange = FilterDateRange.AnyTime,
    /** Only History offers this one; Statistics always leaves hidden splits out. */
    val hidden: HiddenFilter = HiddenFilter.ANY,
) {
    /** What is searched for: the text without the spaces around it. */
    val searchText: String get() = searchQuery.trim()

    /** True when any search text or filter narrows the list, a date range included. */
    val isActive: Boolean get() = isActiveAgainst(FilterDateRange.AnyTime)

    /**
     * [isActive] for a tab whose default date range is [defaultRange]: choosing that range
     * narrows nothing.
     */
    fun isActiveAgainst(defaultRange: FilterDateRange): Boolean =
        searchText.isNotEmpty() || types.isNotEmpty() || walletIds.isNotEmpty() ||
            categoryIds.isNotEmpty() || tagIds.isNotEmpty() || amountMin != null ||
            amountMax != null || hidden != HiddenFilter.ANY || dateRange != defaultRange

    /**
     * True when something besides the period picker narrows: a filter, search text, or an anchor
     * in place of the period. Choosing another period alone does not.
     */
    val isActiveBesidesPeriod: Boolean get() = isActiveAgainst(dateRange.withoutAnchor())

    /** The one wallet Statistics' Wallet chip chooses; null when none or several are set. */
    val walletId: Long? get() = walletIds.singleOrNull()

    /** The state of Statistics' Type chip. */
    val type: StatsTypeFilter
        get() = when (types) {
            setOf(TransactionType.INCOME) -> StatsTypeFilter.INCOME_ONLY
            setOf(TransactionType.EXPENSE) -> StatsTypeFilter.EXPENSE_ONLY
            else -> StatsTypeFilter.ALL
        }

    /** The transaction the date range starts at, when it is an anchor. */
    val dateAnchorTransactionId: Long? get() = (dateRange as? FilterDateRange.Anchor)?.transactionId

    val includesIncome: Boolean get() = types.isEmpty() || TransactionType.INCOME in types
    val includesExpense: Boolean get() = types.isEmpty() || TransactionType.EXPENSE in types

    /**
     * Transfer fees have no category, tag, type, search text or split amount, so they are part
     * of Statistics' totals only while none of those narrows them.
     */
    val includesFees: Boolean
        get() = categoryIds.isEmpty() && tagIds.isEmpty() && types.isEmpty() &&
            searchText.isEmpty() && amountMin == null && amountMax == null

    /** The date range as resolved for [now]; see [FilterDateRange.resolve]. */
    fun effectiveRange(
        now: Long,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
        anchorLookup: (Long) -> Long?,
    ): EffectiveRange? = dateRange.resolve(now, zone, firstDayOfWeek, anchorLookup)

    fun withWallet(id: Long?): TransactionFilter = copy(walletIds = setOfNotNull(id))

    fun withType(type: StatsTypeFilter): TransactionFilter = copy(
        types = when (type) {
            StatsTypeFilter.ALL -> emptySet()
            StatsTypeFilter.INCOME_ONLY -> setOf(TransactionType.INCOME)
            StatsTypeFilter.EXPENSE_ONLY -> setOf(TransactionType.EXPENSE)
        },
    )

    /** Puts the date range on a transaction; null takes the anchor off, back to the range below. */
    fun withAnchor(transactionId: Long?): TransactionFilter {
        val base = dateRange.withoutAnchor()
        return copy(
            dateRange = if (transactionId == null) base else FilterDateRange.Anchor(transactionId, null, base),
        )
    }

    /** Sets the period picker's range, keeping an anchor in force if there is one. */
    fun withRange(range: FilterDateRange): TransactionFilter = copy(
        dateRange = when (val current = dateRange) {
            is FilterDateRange.Anchor -> current.copy(fallback = range.withoutAnchor())
            else -> range
        },
    )

    /** The same filter without the wallets, categories or tags that no longer exist. */
    fun keeping(
        walletIds: Set<Long>,
        categories: Set<Long>,
        tags: Set<Long>,
    ): TransactionFilter = copy(
        walletIds = this.walletIds.intersect(walletIds),
        categoryIds = categoryIds.intersect(categories),
        tagIds = tagIds.intersect(tags),
    )

    /**
     * One line for DataStore: `w=3,4;c=1,2;t=4;ty=INCOME,TRANSFER;q=lunch;min=100;max=900;`
     * `h=ONLY_HIDDEN;r=THIS_WEEK;a=7;pe=1700000000000`, leaving out what is not set. The search
     * text is URL-encoded so it cannot break the line. The date range is written only when it
     * is not [defaultRange]; an anchor writes the range below it as `r` and itself as `a`.
     */
    fun encode(defaultRange: FilterDateRange = FilterDateRange.AnyTime): String = buildList {
        if (walletIds.isNotEmpty()) add("w=" + walletIds.sorted().joinToString(","))
        if (categoryIds.isNotEmpty()) add("c=" + categoryIds.sorted().joinToString(","))
        if (tagIds.isNotEmpty()) add("t=" + tagIds.sorted().joinToString(","))
        if (types.isNotEmpty()) add("ty=" + types.map { it.name }.sorted().joinToString(","))
        if (searchText.isNotEmpty()) add("q=" + URLEncoder.encode(searchText, "UTF-8"))
        amountMin?.let { add("min=$it") }
        amountMax?.let { add("max=$it") }
        if (hidden != HiddenFilter.ANY) add("h=${hidden.name}")
        val base = dateRange.withoutAnchor()
        if (base != defaultRange) add("r=" + (base.selection()?.encode() ?: ANY_TIME))
        (dateRange as? FilterDateRange.Anchor)?.let {
            add("a=${it.transactionId}")
            it.pinnedEnd?.let { end -> add("pe=$end") }
        }
    }.joinToString(";")

    companion object {
        private const val ANY_TIME = "ANY"

        /**
         * Reads what [encode] wrote, and the older Statistics line (`w=3;c=1;t=4;type=INCOME_ONLY;
         * q=;min=;max=;a=7`), which names a single wallet and has no date range. Without an `r`
         * the date range is [defaultRange]. Anything unreadable is left out; a damaged value
         * never stops a screen opening.
         */
        fun decode(
            text: String?,
            defaultRange: FilterDateRange = FilterDateRange.AnyTime,
        ): TransactionFilter {
            var filter = TransactionFilter(dateRange = defaultRange)
            if (text.isNullOrBlank()) return filter
            var base: FilterDateRange = defaultRange
            var anchor: Long? = null
            var pinnedEnd: Long? = null
            for (part in text.split(';')) {
                val key = part.substringBefore('=', "")
                val value = part.substringAfter('=', "")
                when (key) {
                    "w" -> filter = filter.copy(walletIds = ids(value))
                    "c" -> filter = filter.copy(categoryIds = ids(value))
                    "t" -> filter = filter.copy(tagIds = ids(value))
                    "ty" -> filter = filter.copy(types = types(value))
                    // Statistics' older single type.
                    "type" -> StatsTypeFilter.entries.find { it.name == value }
                        ?.let { filter = filter.withType(it) }
                    "q" -> filter = filter.copy(searchQuery = decodeText(value))
                    "min" -> value.toLongOrNull()?.let { filter = filter.copy(amountMin = it) }
                    "max" -> value.toLongOrNull()?.let { filter = filter.copy(amountMax = it) }
                    "h" -> HiddenFilter.entries.find { it.name == value }
                        ?.let { filter = filter.copy(hidden = it) }
                    "r" -> base = if (value == ANY_TIME) {
                        FilterDateRange.AnyTime
                    } else {
                        FilterDateRange.of(RangeSelection.decode(value))
                    }
                    "a" -> anchor = value.toLongOrNull()
                    "pe" -> pinnedEnd = value.toLongOrNull()
                }
            }
            val range = anchor?.let { FilterDateRange.Anchor(it, pinnedEnd, base) } ?: base
            return filter.copy(dateRange = range)
        }

        private fun decodeText(value: String): String =
            try {
                URLDecoder.decode(value, "UTF-8")
            } catch (e: IllegalArgumentException) {
                ""
            }

        private fun ids(value: String): Set<Long> =
            value.split(',').mapNotNull { it.toLongOrNull() }.toSet()

        private fun types(value: String): Set<TransactionType> =
            value.split(',').mapNotNull { name -> TransactionType.entries.find { it.name == name } }.toSet()
    }
}

/**
 * Statistics' filter as its screen thinks of it: one wallet, one of three types, and an anchor
 * transaction in place of the period. The period itself is [STATS_DEFAULT_RANGE] unless set.
 */
fun statisticsFilter(
    walletId: Long? = null,
    categoryIds: Set<Long> = emptySet(),
    tagIds: Set<Long> = emptySet(),
    type: StatsTypeFilter = StatsTypeFilter.ALL,
    searchQuery: String = "",
    amountMin: Long? = null,
    amountMax: Long? = null,
    dateAnchorTransactionId: Long? = null,
): TransactionFilter = TransactionFilter(
    searchQuery = searchQuery,
    walletIds = setOfNotNull(walletId),
    categoryIds = categoryIds,
    tagIds = tagIds,
    amountMin = amountMin,
    amountMax = amountMax,
    dateRange = STATS_DEFAULT_RANGE,
).withType(type).withAnchor(dateAnchorTransactionId)
