package com.pesobudget.app.data.repository

import com.pesobudget.app.data.dao.CategoryTotal
import com.pesobudget.app.data.dao.PeriodTotals
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.usecase.StatsMath
import com.pesobudget.app.domain.usecase.TimedAmount
import com.pesobudget.app.domain.usecase.Trend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flowOn
import java.time.ZoneId

data class Statistics(
    val totals: PeriodTotals,
    val categories: List<CategoryTotal>,
    val trend: Trend,
    /** Splits of expenses and income in the period that are hidden from the figures above. */
    val hiddenSplitCount: Int = 0,
) {
    /** The period has income or expenses, and every split of every one of them is hidden. */
    val everythingHidden: Boolean
        get() = hiddenSplitCount > 0 && totals.income == 0L && totals.expense == 0L
}

class StatsRepository(private val db: AppDatabase) {
    private val dao = db.statsDao()

    fun observe(range: DateRange, zone: ZoneId, walletId: Long?): Flow<Statistics> {
        val start = range.startMillis(zone)
        val end = range.endMillisExclusive(zone)
        return combine(
            dao.observeTotals(start, end, walletId),
            dao.observeExpenseByCategory(start, end, walletId),
            dao.observeExpenses(start, end, walletId),
            hiddenSplitCount(range, zone, walletId),
        ) { totals, categories, expenses, hidden ->
            val amounts = expenses.map { TimedAmount(it.dateTime, it.type, it.amount) }
            val trend = StatsMath.spendingTrend(amounts, range, zone)
            Statistics(totals, categories, trend, hidden)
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
