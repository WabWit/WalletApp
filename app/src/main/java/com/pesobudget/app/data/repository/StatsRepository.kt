package com.pesobudget.app.data.repository

import com.pesobudget.app.data.dao.CategoryTotal
import com.pesobudget.app.data.dao.PeriodTotals
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.domain.model.StatisticsFilter
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.usecase.SplitSummary
import com.pesobudget.app.domain.usecase.StatsMath
import com.pesobudget.app.domain.usecase.TimedAmount
import com.pesobudget.app.domain.usecase.Trend
import com.pesobudget.app.domain.usecase.TrendGranularity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.time.ZoneId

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
    ): Flow<Statistics> = observe(range, zone, StatisticsFilter(walletId = walletId), previous)

    /**
     * Statistics for [range], narrowed by [filter]. [previous] is the window
     * [Statistics.previousTotals] covers; it is the same number of days just before [range]
     * unless the caller says otherwise, and the same filter applies to both windows.
     */
    fun observe(
        range: DateRange,
        zone: ZoneId,
        filter: StatisticsFilter,
        previous: DateRange = StatsMath.previousRange(range),
    ): Flow<Statistics> {
        val start = range.startMillis(zone)
        val end = range.endMillisExclusive(zone)
        val spending = combine(
            totals(start, end, filter),
            dao.observeExpenseByCategory(
                start, end, filter.walletId, filter.categoryIds.size, filter.categoryIds.toList(),
                filter.tagIds.size, filter.tagIds.toList(), filter.expense(),
            ),
            dao.observeExpenses(
                start, end, filter.walletId, filter.categoryIds.size, filter.categoryIds.toList(),
                filter.tagIds.size, filter.tagIds.toList(), filter.expense(),
            ),
            hiddenSplitCount(range, zone, filter),
        ) { totals, categories, expenses, hidden ->
            val amounts = expenses.map { TimedAmount(it.dateTime, it.type, it.amount) }
            Statistics(
                totals, categories, StatsMath.spendingTrend(amounts, range, zone),
                expenseSummary = StatsMath.summarize(expenses.map { it.amount }, range),
                hiddenSplitCount = hidden,
            )
        }
        return combine(
            spending,
            dao.observeIncomeByCategory(
                start, end, filter.walletId, filter.categoryIds.size, filter.categoryIds.toList(),
                filter.tagIds.size, filter.tagIds.toList(), filter.income(),
            ),
            dao.observeIncomes(
                start, end, filter.walletId, filter.categoryIds.size, filter.categoryIds.toList(),
                filter.tagIds.size, filter.tagIds.toList(), filter.income(),
            ),
            totals(previous.startMillis(zone), previous.endMillisExclusive(zone), filter),
        ) { stats, incomeCategories, incomes, previousTotals ->
            val amounts = incomes.map { TimedAmount(it.dateTime, it.type, it.amount) }
            stats.copy(
                previousTotals = previousTotals,
                incomeCategories = incomeCategories,
                incomeTrend = StatsMath.incomeTrend(amounts, range, zone),
                incomeSummary = StatsMath.summarize(incomes.map { it.amount }, range),
            )
        }.flowOn(Dispatchers.Default)
    }

    private fun totals(start: Long, end: Long, filter: StatisticsFilter): Flow<PeriodTotals> =
        dao.observeTotals(
            start, end, filter.walletId, filter.categoryIds.size, filter.categoryIds.toList(),
            filter.tagIds.size, filter.tagIds.toList(), filter.income(), filter.expense(),
            if (filter.includesFees) 1 else 0,
        )

    /** How many splits in the range and wallet are hidden from statistics. */
    fun hiddenSplitCount(range: DateRange, zone: ZoneId, walletId: Long?): Flow<Int> =
        hiddenSplitCount(range, zone, StatisticsFilter(walletId = walletId))

    /** How many splits that pass [filter] in the range are hidden from statistics. */
    fun hiddenSplitCount(range: DateRange, zone: ZoneId, filter: StatisticsFilter): Flow<Int> =
        dao.observeHiddenSplitCount(
            range.startMillis(zone), range.endMillisExclusive(zone), filter.walletId,
            filter.categoryIds.size, filter.categoryIds.toList(), filter.tagIds.size,
            filter.tagIds.toList(), filter.income(), filter.expense(),
        )

    /** The transactions with a hidden split, newest first. */
    fun hidden(
        range: DateRange,
        zone: ZoneId,
        walletId: Long?,
    ): Flow<List<TransactionWithDetails>> =
        hidden(range, zone, StatisticsFilter(walletId = walletId))

    /** The transactions with a hidden split that passes [filter], newest first. */
    fun hidden(
        range: DateRange,
        zone: ZoneId,
        filter: StatisticsFilter,
    ): Flow<List<TransactionWithDetails>> =
        dao.observeHidden(
            range.startMillis(zone), range.endMillisExclusive(zone), filter.walletId,
            filter.categoryIds.size, filter.categoryIds.toList(), filter.tagIds.size,
            filter.tagIds.toList(), filter.income(), filter.expense(),
        )

    private fun StatisticsFilter.income() = if (includesIncome) 1 else 0

    private fun StatisticsFilter.expense() = if (includesExpense) 1 else 0
}
