package com.pesobudget.app.domain.usecase

import com.pesobudget.app.domain.model.TransactionType.EXPENSE
import com.pesobudget.app.domain.model.TransactionType.INCOME
import com.pesobudget.app.domain.model.TransactionType.TRANSFER
import com.pesobudget.app.domain.period.DateRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class StatsMathTest {
    private val zone = ZoneId.of("Asia/Manila")

    private fun at(date: String, hour: Int = 12) =
        LocalDate.parse(date).atTime(hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun dailyNetUsesLocalDaysAndIgnoresTransfers() {
        val net = StatsMath.dailyNet(
            listOf(
                TimedAmount(at("2026-01-02", 0), INCOME, 500),
                TimedAmount(at("2026-01-02", 23), EXPENSE, 200),
                TimedAmount(at("2026-01-02"), TRANSFER, 9_999),
                TimedAmount(at("2026-01-01", 23), EXPENSE, 50),
                TimedAmount(at("2026-01-03"), TRANSFER, 1),
            ),
            zone,
        )
        assertEquals(300L, net[LocalDate.parse("2026-01-02")])
        assertEquals(-50L, net[LocalDate.parse("2026-01-01")])
        assertEquals(0L, net[LocalDate.parse("2026-01-03")])
    }

    @Test
    fun shortRangeTrendIsDailyWithEveryDay() {
        val range = DateRange(LocalDate.parse("2026-02-01"), LocalDate.parse("2026-03-01"))
        val trend = StatsMath.spendingTrend(
            listOf(
                TimedAmount(at("2026-02-03"), EXPENSE, 10),
                TimedAmount(at("2026-02-03"), EXPENSE, 5),
                TimedAmount(at("2026-02-03"), INCOME, 99),
                TimedAmount(at("2026-03-01"), EXPENSE, 77),
            ),
            range,
            zone,
        )
        assertEquals(TrendGranularity.DAY, trend.granularity)
        assertEquals(28, trend.points.size)
        assertEquals(15L, trend.points[2].total)
        assertEquals(15L, trend.points.sumOf { it.total })
    }

    @Test
    fun longRangeTrendIsMonthly() {
        val range = DateRange(LocalDate.parse("2026-01-15"), LocalDate.parse("2026-04-01"))
        val trend = StatsMath.spendingTrend(
            listOf(TimedAmount(at("2026-03-31"), EXPENSE, 4)), range, zone,
        )
        assertEquals(TrendGranularity.MONTH, trend.granularity)
        assertEquals(listOf(0L, 0L, 4L), trend.points.map { it.total })
        assertEquals(LocalDate.parse("2026-01-01"), trend.points.first().start)
    }

    @Test
    fun emptyTrendIsReportedEmpty() {
        val range = DateRange(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-02-01"))
        assertTrue(StatsMath.spendingTrend(emptyList(), range, zone).isEmpty)
    }

    @Test
    fun sharesAlwaysTotalOneHundredPercent() {
        assertEquals(listOf(334, 333, 333), StatsMath.permilleShares(listOf(1, 1, 1)))
        assertEquals(listOf(1000), StatsMath.permilleShares(listOf(5)))
        assertEquals(1000, StatsMath.permilleShares(listOf(7, 11, 13, 17, 19, 23)).sum())
        assertEquals(listOf(0, 0), StatsMath.permilleShares(listOf(0, 0)))
        assertEquals("33.4%", StatsMath.formatPermille(334))
    }
}
