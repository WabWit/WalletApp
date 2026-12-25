package com.pesobudget.app.data

import com.pesobudget.app.data.repository.Statistics
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.LocalDate

/** What Statistics compares a picked period with, down to the totals it reads. */
@RunWith(RobolectricTestRunner::class)
class PeriodPickerComparisonTest {
    private lateinit var repo: TestRepositories
    private lateinit var stats: StatsRepository
    private var cash = 0L
    private var salary = 0L

    private val today = LocalDate.of(2026, 12, 19)

    @Before
    fun open() = runBlocking {
        repo = TestRepositories()
        stats = StatsRepository(repo.db)
        cash = repo.wallet("Cash", 100_000)
        salary = repo.category("Salary", CategoryType.INCOME)
    }

    @After
    fun close() = repo.db.close()

    private suspend fun income(date: String, amount: Long) = repo.save(
        TransactionDraft(
            type = TransactionType.INCOME,
            dateTime = repo.at(date),
            walletId = cash,
            amount = amount,
            splits = listOf(SplitDraft(salary, amount)),
        ),
    )

    /** Statistics the way the screen reads them: the range and the window it is compared with. */
    private suspend fun statistics(selection: RangeSelection): Triple<DateRange, DateRange, Statistics> {
        val range = selection.resolve(today, DayOfWeek.MONDAY)
        val previous = selection.previousRange(today, DayOfWeek.MONDAY)
        return Triple(range, previous, stats.observe(range, repo.zone, null, previous).first())
    }

    @Test
    fun previousPeriodComparisonUsesCalendarPriorForFixedPicks() = runBlocking {
        income("2026-10-30T12:00", 90_000)
        // The last day of October: inside a 31-day window before December, outside November.
        income("2026-10-31T23:59", 7_000)
        income("2026-11-01T00:00", 1_000)
        income("2026-11-30T23:59", 2_000)
        income("2026-12-01T00:00", 6_000)

        val december = RangeSelection(RangePreset.MONTH_PICKER, LocalDate.of(2026, 12, 1))
        val (range, previous, result) = statistics(december)
        assertEquals(DateRange(LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1)), range)
        assertEquals(DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1)), previous)
        assertEquals(6_000, result.totals.income)
        assertEquals(3_000, result.previousTotals.income)

        // A whole calendar quarter or year is compared with the one before it too.
        val q4 = RangeSelection(RangePreset.CUSTOM, LocalDate.of(2026, 10, 1), LocalDate.of(2026, 12, 31))
        assertEquals(
            DateRange(LocalDate.of(2026, 7, 1), LocalDate.of(2026, 10, 1)),
            q4.previousRange(today, DayOfWeek.MONDAY),
        )
        val year = RangeSelection(RangePreset.YEAR_PICKER, LocalDate.of(2026, 1, 1))
        assertEquals(
            DateRange(LocalDate.of(2025, 1, 1), LocalDate.of(2026, 1, 1)),
            year.previousRange(today, DayOfWeek.MONDAY),
        )
        // January's calendar prior is December of the year before.
        val january = RangeSelection(RangePreset.MONTH_PICKER, LocalDate.of(2026, 1, 1))
        assertEquals(
            DateRange(LocalDate.of(2025, 12, 1), LocalDate.of(2026, 1, 1)),
            january.previousRange(today, DayOfWeek.MONDAY),
        )
        // A custom range that is not a whole period keeps the length-matched window.
        val odd = RangeSelection(RangePreset.CUSTOM, LocalDate.of(2026, 3, 3), LocalDate.of(2026, 3, 9))
        assertEquals(
            DateRange(LocalDate.of(2026, 2, 24), LocalDate.of(2026, 3, 3)),
            odd.previousRange(today, DayOfWeek.MONDAY),
        )
    }

    @Test
    fun previousPeriodComparisonUsesLengthMatchForRelativePicks() = runBlocking {
        // Current: 13 to 19 Dec. Previous, the seven days before: 6 to 12 Dec.
        income("2026-12-05T23:59", 70_000)
        income("2026-12-06T00:00", 1_000)
        income("2026-12-12T23:59", 2_000)
        income("2026-12-13T00:00", 5_000)
        income("2026-12-19T23:59", 4_000)
        income("2026-12-20T00:00", 60_000)

        val (range, previous, result) = statistics(RangeSelection(RangePreset.LAST_7_DAYS))
        assertEquals(DateRange(LocalDate.of(2026, 12, 13), LocalDate.of(2026, 12, 20)), range)
        assertEquals(DateRange(LocalDate.of(2026, 12, 6), LocalDate.of(2026, 12, 13)), previous)
        assertEquals(9_000, result.totals.income)
        assertEquals(3_000, result.previousTotals.income)

        // Last 30 days, This week and Yesterday are length-matched in the same way.
        val last30 = RangeSelection(RangePreset.LAST_30_DAYS)
        assertEquals(
            DateRange(LocalDate.of(2026, 10, 21), LocalDate.of(2026, 11, 20)),
            last30.previousRange(today, DayOfWeek.MONDAY),
        )
        assertEquals(
            DateRange(LocalDate.of(2026, 12, 7), LocalDate.of(2026, 12, 14)),
            RangeSelection(RangePreset.THIS_WEEK).previousRange(today, DayOfWeek.MONDAY),
        )
        assertEquals(
            DateRange(LocalDate.of(2026, 12, 17), LocalDate.of(2026, 12, 18)),
            RangeSelection(RangePreset.YESTERDAY).previousRange(today, DayOfWeek.MONDAY),
        )
        // Without a window of its own, the repository still compares with the days just before.
        val plain = stats.observe(
            DateRange(LocalDate.of(2026, 12, 13), LocalDate.of(2026, 12, 20)), repo.zone, null,
        ).first()
        assertEquals(3_000, plain.previousTotals.income)
    }
}
