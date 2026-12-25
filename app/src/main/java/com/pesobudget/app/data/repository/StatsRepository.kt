package com.pesobudget.app.data.repository

import com.pesobudget.app.data.dao.CategoryTotal
import com.pesobudget.app.data.dao.PeriodTotals
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.TransactionWithDetails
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

    /**
     * Statistics for [range]. [previous] is the window [Statistics.previousTotals] covers; it is
     * the same number of days just before [range] unless the caller says otherwise.
     */
    fun observe(
        range: DateRange,
        zone: ZoneId,
        walletId: Long?,
        previous: DateRange = StatsMath.previousRange(range),
    ): Flow<Statistics> {
        val start = range.startMillis(zone)
        val end = range.endMillisExclusive(zone)
        val spending = combine(
            dao.observeTotals(start, end, walletId),
            dao.observeExpenseByCategory(start, end, walletId),
            dao.observeExpenses(start, end, walletId),
            hiddenSplitCount(range, zone, walletId),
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
            dao.observeIncomeByCategory(start, end, walletId),
            dao.observeIncomes(start, end, walletId),
            dao.observeTotals(previous.startMillis(zone), previous.endMillisExclusive(zone), walletId),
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

    /** How many splits in the range and wallet are hidden from statistics. */
    fun hiddenSplitCount(range: DateRange, zone: ZoneId, walletId: Long?): Flow<Int> =
        dao.observeHiddenSplitCount(
            range.startMillis(zone), range.endMillisExclusive(zone), walletId,
        )

    /** The transactions with a hidden split, newest first. */
    fun hidden(
        range: DateRange,
        zone: ZoneId,
        walletId: Long?,
    ): Flow<List<TransactionWithDetails>> =
        dao.observeHidden(range.startMillis(zone), range.endMillisExclusive(zone), walletId)
}
