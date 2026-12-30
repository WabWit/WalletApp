package com.pesobudget.app.data.repository

import com.pesobudget.app.data.dao.CategoryTotal
import com.pesobudget.app.data.dao.PeriodTotals
import com.pesobudget.app.data.dao.SplitCounts
import com.pesobudget.app.data.dao.StatsQuery
import com.pesobudget.app.data.dao.TagTotal
import com.pesobudget.app.data.dao.UntaggedTotal
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.domain.model.EffectiveRange
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.money.DatedLedgerEntry
import com.pesobudget.app.domain.money.LedgerEntry
import com.pesobudget.app.domain.money.WalletAmount
import com.pesobudget.app.domain.money.WalletOpening
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.period.StatsWindow
import com.pesobudget.app.domain.usecase.NetWorth
import com.pesobudget.app.domain.usecase.NetWorthTrend
import com.pesobudget.app.domain.usecase.SplitSummary
import com.pesobudget.app.domain.usecase.StatsMath
import com.pesobudget.app.domain.usecase.TimedAmount
import com.pesobudget.app.domain.usecase.Trend
import com.pesobudget.app.domain.usecase.TrendGranularity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.flowOn
import java.time.ZoneId

/** Wallets' opening balances and dated entries: all that balances at any date come from. */
data class Ledger(val wallets: List<WalletOpening>, val entries: List<DatedLedgerEntry>)

/**
 * The visible income and expense splits of the window that a filter does not let through: all of
 * them, minus the ones that pass.
 */
data class ExcludedTotals(val income: Long, val expense: Long, val count: Int) {
    val net: Long get() = income - expense

    companion object {
        val NONE = ExcludedTotals(0, 0, 0)
    }
}

/** One line of the by-tag breakdown: a tag, or (with a null [tagId]) the splits with none. */
data class TagLine(val tagId: Long?, val name: String, val total: Long)

/** What the splits of the filtered set add up to per tag, biggest first. */
data class TagBreakdown(val lines: List<TagLine>) {
    /** At least one tag (not just "Untagged") is on a split of the filtered set. */
    val hasTags: Boolean get() = lines.any { it.tagId != null }

    companion object {
        const val UNTAGGED = "Untagged"

        /** [untagged] only gets a line when some split has no tag. */
        fun of(tags: List<TagTotal>, untagged: UntaggedTotal): TagBreakdown {
            val all = tags.map { TagLine(it.tagId, it.name, it.total) } +
                listOfNotNull(
                    if (untagged.count > 0) TagLine(null, UNTAGGED, untagged.total) else null,
                )
            return TagBreakdown(
                all.sortedWith(
                    compareByDescending<TagLine> { it.total }
                        .thenBy { it.tagId == null }
                        .thenBy(String.CASE_INSENSITIVE_ORDER) { it.name },
                ),
            )
        }
    }
}

data class Statistics(
    val totals: PeriodTotals,
    val categories: List<CategoryTotal>,
    val trend: Trend,
    /** The same for income: visible splits only, in the same range and wallet. */
    val incomeCategories: List<CategoryTotal> = emptyList(),
    val incomeTrend: Trend = Trend(TrendGranularity.DAY, emptyList()),
    /** Average per day, largest split and split count of the income and of the expenses. */
    val incomeSummary: SplitSummary = SplitSummary.EMPTY,
    val expenseSummary: SplitSummary = SplitSummary.EMPTY,
    /**
     * Totals of the window just before the range, with the same wallet filter and the same
     * hidden splits left out.
     */
    val previousTotals: PeriodTotals = PeriodTotals(0, 0, 0),
    /** Splits of expenses and income in the period that are hidden from the figures above. */
    val hiddenSplitCount: Int = 0,
    /** What the filter leaves out of the same window; nothing when it leaves nothing out. */
    val excluded: ExcludedTotals = ExcludedTotals.NONE,
    /** Per tag, only while a category filter is on; null otherwise. */
    val tagBreakdown: TagBreakdown? = null,
) {
    /** The period has income or expenses, and every split of every one of them is hidden. */
    val everythingHidden: Boolean
        get() = hiddenSplitCount > 0 && totals.income == 0L && totals.expense == 0L

    /** Income minus expense in every bucket of the trend charts. */
    val netTrend: Trend get() = StatsMath.netTrend(incomeTrend, trend)
}

class StatsRepository(private val db: AppDatabase) {
    private val dao = db.statsDao()

    /** Statistics for one wallet, or every wallet when [walletId] is null. */
    fun observe(
        range: DateRange,
        zone: ZoneId,
        walletId: Long?,
        previous: DateRange = StatsMath.previousRange(range),
    ): Flow<Statistics> = observe(range, zone, TransactionFilter().withWallet(walletId), previous)

    /**
     * Statistics for [range], narrowed by [filter]. [previous] is the window
     * [Statistics.previousTotals] covers; it is the same number of days just before [range]
     * unless the caller says otherwise, and the same filter applies to both windows.
     */
    fun observe(
        range: DateRange,
        zone: ZoneId,
        filter: TransactionFilter,
        previous: DateRange = StatsMath.previousRange(range),
    ): Flow<Statistics> = observe(StatsWindow.ofDays(range, previous, zone), zone, filter)

    /**
     * Statistics for [window], narrowed by [filter]; the filter applies to both its stretches.
     * The window sets the dates: the filter's own date range is not read here.
     */
    fun observe(window: StatsWindow, zone: ZoneId, filter: TransactionFilter): Flow<Statistics> {
        val range = window.range
        val current = EffectiveRange(window.startMillis, window.endMillisExclusive)
        val previous = EffectiveRange(window.previousStartMillis, window.previousEndMillisExclusive)
        val spending = combine(
            dao.observeTotals(StatsQuery.totals(filter, current)),
            dao.observeCategoryTotals(StatsQuery.categoryTotals(filter, current, TransactionType.EXPENSE)),
            dao.observeAmounts(StatsQuery.amounts(filter, current, TransactionType.EXPENSE)),
            hiddenSplitCount(window, filter),
        ) { totals, categories, expenses, hidden ->
            val amounts = expenses.map { TimedAmount(it.dateTime, it.type, it.amount) }
            Statistics(
                totals, categories, StatsMath.spendingTrend(amounts, range, zone),
                expenseSummary = StatsMath.summarize(expenses.map { it.amount }, range),
                hiddenSplitCount = hidden,
            )
        }
        // By tag is only for a view narrowed to categories; otherwise nothing is read for it.
        val tags: Flow<TagBreakdown?> = if (filter.categoryIds.isEmpty()) {
            flowOf(null)
        } else {
            combine(
                dao.observeTagTotals(StatsQuery.tagTotals(filter, current)),
                dao.observeUntagged(StatsQuery.untagged(filter, current)),
            ) { tagTotals, untagged -> TagBreakdown.of(tagTotals, untagged) }
        }
        val everything = combine(
            dao.observeTotals(StatsQuery.totals(TransactionFilter(), current)),
            dao.observeSplitCounts(window.startMillis, window.endMillisExclusive),
            tags,
        ) { totals, counts, breakdown -> Triple(totals, counts, breakdown) }
        return combine(
            spending,
            dao.observeCategoryTotals(StatsQuery.categoryTotals(filter, current, TransactionType.INCOME)),
            dao.observeAmounts(StatsQuery.amounts(filter, current, TransactionType.INCOME)),
            dao.observeTotals(StatsQuery.totals(filter, previous)),
            everything,
        ) { stats, incomeCategories, incomes, previousTotals, (all, counts, breakdown) ->
            val amounts = incomes.map { TimedAmount(it.dateTime, it.type, it.amount) }
            val incomeSummary = StatsMath.summarize(incomes.map { it.amount }, range)
            stats.copy(
                previousTotals = previousTotals,
                incomeCategories = incomeCategories,
                incomeTrend = StatsMath.incomeTrend(amounts, range, zone),
                incomeSummary = incomeSummary,
                excluded = excluded(all, counts, stats, incomeSummary),
                tagBreakdown = breakdown,
            )
        }.flowOn(Dispatchers.Default)
    }

    /** Every wallet's opening balance and every transaction, as of now and changing. */
    fun observeLedger(): Flow<Ledger> = combine(
        db.walletDao().observeEntities(),
        dao.observeLedgerTransactions(),
        dao.observeLedgerSplits(),
    ) { wallets, transactions, splits ->
        val legs = splits.groupBy { it.transactionId }
        Ledger(
            wallets.map { WalletOpening(it.id, it.initialBalance) },
            transactions.map { t ->
                DatedLedgerEntry(
                    t.dateTime,
                    LedgerEntry(
                        type = t.type,
                        walletId = t.walletId,
                        toWalletId = t.toWalletId,
                        amount = t.amount,
                        fee = t.feeAmount,
                        feePayer = t.feePayer,
                        legs = legs[t.id].orEmpty().map { WalletAmount(it.walletId, it.amount) },
                    ),
                )
            },
        )
    }

    /**
     * Net worth over [range], from every wallet and every transaction. No filter applies: it is
     * about the whole ledger, and only the range chooses the points.
     */
    fun observeNetWorth(range: DateRange, zone: ZoneId, nowMillis: Long): Flow<NetWorthTrend> =
        observeLedger()
            .map { NetWorth.trend(it.wallets, it.entries, range, zone, nowMillis) }
            .flowOn(Dispatchers.Default)

    private fun excluded(
        all: PeriodTotals,
        counts: SplitCounts,
        stats: Statistics,
        incomeSummary: SplitSummary,
    ) = ExcludedTotals(
        income = all.income - stats.totals.income,
        expense = all.expense - stats.totals.expense,
        count = counts.total - (incomeSummary.count + stats.expenseSummary.count),
    )

    /** How many splits in the range and wallet are hidden from statistics. */
    fun hiddenSplitCount(range: DateRange, zone: ZoneId, walletId: Long?): Flow<Int> =
        hiddenSplitCount(range, zone, TransactionFilter().withWallet(walletId))

    /** How many splits that pass [filter] in the range are hidden from statistics. */
    fun hiddenSplitCount(range: DateRange, zone: ZoneId, filter: TransactionFilter): Flow<Int> =
        hiddenSplitCount(StatsWindow.ofDays(range, StatsMath.previousRange(range), zone), filter)

    /** How many splits that pass [filter] in [window] are hidden from statistics. */
    fun hiddenSplitCount(window: StatsWindow, filter: TransactionFilter): Flow<Int> =
        dao.observeHiddenSplitCount(
            StatsQuery.hiddenCount(
                filter, EffectiveRange(window.startMillis, window.endMillisExclusive),
            ),
        )

    /** The transactions with a hidden split, newest first. */
    fun hidden(
        range: DateRange,
        zone: ZoneId,
        walletId: Long?,
    ): Flow<List<TransactionWithDetails>> =
        hidden(range, zone, TransactionFilter().withWallet(walletId))

    /** The transactions with a hidden split that passes [filter], newest first. */
    fun hidden(
        range: DateRange,
        zone: ZoneId,
        filter: TransactionFilter,
    ): Flow<List<TransactionWithDetails>> =
        hidden(StatsWindow.ofDays(range, StatsMath.previousRange(range), zone), filter)

    /** The transactions with a hidden split that passes [filter] in [window], newest first. */
    fun hidden(window: StatsWindow, filter: TransactionFilter): Flow<List<TransactionWithDetails>> =
        dao.observeHidden(
            StatsQuery.hidden(filter, EffectiveRange(window.startMillis, window.endMillisExclusive)),
        )
}
