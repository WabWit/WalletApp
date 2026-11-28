package com.pesobudget.app.domain.period

import com.pesobudget.app.domain.model.PeriodType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class BudgetPeriodsTest {
    private fun date(text: String) = LocalDate.parse(text)

    private fun range(start: String, end: String) = DateRange(date(start), date(end))

    private fun check(
        type: PeriodType,
        anchor: String,
        today: String,
        start: String,
        end: String,
        days: Int? = null,
    ) {
        assertEquals(
            "$type anchor=$anchor today=$today",
            range(start, end),
            BudgetPeriods.containing(type, date(anchor), date(today), days),
        )
    }

    @Test
    fun weekly() {
        check(PeriodType.WEEKLY, "2026-01-07", "2026-01-07", "2026-01-07", "2026-01-14")
        check(PeriodType.WEEKLY, "2026-01-07", "2026-01-13", "2026-01-07", "2026-01-14")
        check(PeriodType.WEEKLY, "2026-01-07", "2026-01-14", "2026-01-14", "2026-01-21")
        check(PeriodType.WEEKLY, "2026-01-07", "2026-01-06", "2025-12-31", "2026-01-07")
    }

    @Test
    fun biweekly() {
        check(PeriodType.BIWEEKLY, "2026-03-01", "2026-03-14", "2026-03-01", "2026-03-15")
        check(PeriodType.BIWEEKLY, "2026-03-01", "2026-03-15", "2026-03-15", "2026-03-29")
        check(PeriodType.BIWEEKLY, "2026-03-01", "2026-02-28", "2026-02-15", "2026-03-01")
    }

    @Test
    fun custom() {
        check(PeriodType.CUSTOM, "2026-05-01", "2026-05-10", "2026-05-01", "2026-05-11", days = 10)
        check(PeriodType.CUSTOM, "2026-05-01", "2026-05-11", "2026-05-11", "2026-05-21", days = 10)
        check(PeriodType.CUSTOM, "2026-05-01", "2026-04-30", "2026-04-21", "2026-05-01", days = 10)
        check(PeriodType.CUSTOM, "2026-05-01", "2026-05-03", "2026-05-03", "2026-05-04", days = 1)
    }

    @Test(expected = IllegalArgumentException::class)
    fun customNeedsPositiveLength() {
        BudgetPeriods.containing(PeriodType.CUSTOM, date("2026-01-01"), date("2026-01-01"), 0)
    }

    @Test
    fun monthly() {
        check(PeriodType.MONTHLY, "2026-01-15", "2026-01-15", "2026-01-15", "2026-02-15")
        check(PeriodType.MONTHLY, "2026-01-15", "2026-02-14", "2026-01-15", "2026-02-15")
        check(PeriodType.MONTHLY, "2026-01-15", "2026-02-15", "2026-02-15", "2026-03-15")
        check(PeriodType.MONTHLY, "2026-01-15", "2027-01-01", "2026-12-15", "2027-01-15")
        check(PeriodType.MONTHLY, "2026-03-10", "2026-03-09", "2026-02-10", "2026-03-10")
    }

    @Test
    fun monthlyClampsShortMonthsAndRecovers() {
        check(PeriodType.MONTHLY, "2026-01-31", "2026-02-27", "2026-01-31", "2026-02-28")
        check(PeriodType.MONTHLY, "2026-01-31", "2026-02-28", "2026-02-28", "2026-03-31")
        check(PeriodType.MONTHLY, "2026-01-31", "2026-03-30", "2026-02-28", "2026-03-31")
        check(PeriodType.MONTHLY, "2026-01-31", "2026-03-31", "2026-03-31", "2026-04-30")
        check(PeriodType.MONTHLY, "2026-01-31", "2026-04-30", "2026-04-30", "2026-05-31")
    }

    @Test
    fun monthlyClampsInLeapYears() {
        check(PeriodType.MONTHLY, "2028-01-30", "2028-02-29", "2028-02-29", "2028-03-30")
        check(PeriodType.MONTHLY, "2028-02-29", "2029-02-28", "2029-02-28", "2029-03-29")
    }

    @Test
    fun everyDayFallsInExactlyOneContiguousPeriod() {
        for (type in PeriodType.entries) {
            for (anchor in listOf("2026-01-31", "2026-02-28", "2028-02-29", "2026-06-15")) {
                var day = date("2025-11-01")
                var previous: DateRange? = null
                while (day < date("2029-04-01")) {
                    val period = BudgetPeriods.containing(type, date(anchor), day, 9)
                    assertTrue("$type $anchor $day -> $period", day in period)
                    previous?.let {
                        if (period != it) assertEquals(it.endExclusive, period.start)
                    }
                    previous = period
                    day = day.plusDays(1)
                }
            }
        }
    }

    @Test
    fun boundariesAreLocalMidnight() {
        val period = range("2026-11-01", "2026-12-01")
        val manila = ZoneId.of("Asia/Manila")
        assertEquals(
            date("2026-10-31").atTime(16, 0).toInstant(java.time.ZoneOffset.UTC).toEpochMilli(),
            period.startMillis(manila),
        )
        assertEquals(30L * 24 * 60 * 60 * 1000, period.endMillisExclusive(manila) - period.startMillis(manila))
    }
}
