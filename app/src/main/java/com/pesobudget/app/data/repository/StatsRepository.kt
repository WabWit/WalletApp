package com.pesobudget.app.data.repository

import com.pesobudget.app.data.dao.CategoryTotal
import com.pesobudget.app.data.dao.PeriodTotals
import com.pesobudget.app.data.database.AppDatabase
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
)

class StatsRepository(private val db: AppDatabase) {
    private val dao = db.statsDao()

    fun observe(range: DateRange, zone: ZoneId, walletId: Long?): Flow<Statistics> {
        val start = range.startMillis(zone)
        val end = range.endMillisExclusive(zone)
        return combine(
            dao.observeTotals(start, end, walletId),
            dao.observeExpenseByCategory(start, end, walletId),
            dao.observeExpenses(start, end, walletId),
        ) { totals, categories, expenses ->
            val amounts = expenses.map { TimedAmount(it.dateTime, it.type, it.amount) }
            Statistics(totals, categories, StatsMath.spendingTrend(amounts, range, zone))
        }.flowOn(Dispatchers.Default)
    }
}
