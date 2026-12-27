package com.pesobudget.app.data

import com.pesobudget.app.data.repository.ExcludedTotals
import com.pesobudget.app.domain.model.StatisticsFilter
import com.pesobudget.app.domain.model.StatsTypeFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.period.StatsWindow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** The "Excluded by filter" figures: everything visible in the window minus what passes. */
@RunWith(RobolectricTestRunner::class)
class StatFilterExcludedTest {
    private lateinit var repo: TestRepositories
    private lateinit var f: StatFilterFixture

    @Before
    fun open() = runBlocking {
        repo = TestRepositories()
        f = StatFilterFixture(repo)
        f.seed()
    }

    @After
    fun close() = repo.db.close()

    @Test
    fun excludedTotalsEqualRangeTotalMinusFilteredTotal() = runBlocking {
        val all = f.statistics()
        assertEquals(10_000, all.totals.income)
        assertEquals(13_234, all.totals.expense)

        for (filter in listOf(
            StatisticsFilter(categoryIds = setOf(f.food)),
            StatisticsFilter(walletId = f.bank),
            StatisticsFilter(tagIds = setOf(f.monthly)),
            StatisticsFilter(type = StatsTypeFilter.INCOME_ONLY),
            StatisticsFilter(searchQuery = "movie"),
            StatisticsFilter(amountMin = 2_000),
            StatisticsFilter(walletId = f.cash, categoryIds = setOf(f.fun_), amountMax = 2_000),
            StatisticsFilter(searchQuery = "nothing matches"),
        )) {
            val kept = f.statistics(filter)
            val expected = ExcludedTotals(
                income = all.totals.income - kept.totals.income,
                expense = all.totals.expense - kept.totals.expense,
                count = (all.incomeSummary.count + all.expenseSummary.count) -
                    (kept.incomeSummary.count + kept.expenseSummary.count),
            )
            assertEquals("$filter", expected, kept.excluded)
            assertEquals(expected.income - expected.expense, kept.excluded.net)
        }

        // A concrete one: food leaves out the payday, rent and fun.
        val food = f.statistics(StatisticsFilter(categoryIds = setOf(f.food)))
        assertEquals(10_000, food.excluded.income)
        assertEquals(5_000 + 1_234 + 2_500, food.excluded.expense)
        assertEquals(10_000 - 8_734, food.excluded.net)
        assertEquals(4, food.excluded.count)

        // No filter leaves nothing out; a filter that lets everything through neither.
        assertEquals(ExcludedTotals.NONE, all.excluded)
        assertEquals(
            ExcludedTotals.NONE,
            f.statistics(StatisticsFilter(amountMin = 0)).excluded,
        )
    }

    @Test
    fun excludedTotalsRespectDateRange() = runBlocking {
        // October has a payday of 8,000 and a pizza of 2,000; November's splits are not in it.
        val filter = StatisticsFilter(categoryIds = setOf(f.food))
        val october = f.stats.observe(f.october, repo.zone, filter, DateRange(
            LocalDate.of(2026, 9, 1), LocalDate.of(2026, 10, 1),
        )).first()
        assertEquals(2_000, october.totals.expense)
        assertEquals(ExcludedTotals(income = 8_000, expense = 0, count = 1), october.excluded)

        // A day of November with one split in it.
        val day = DateRange(LocalDate.of(2026, 11, 9), LocalDate.of(2026, 11, 10))
        val one = f.stats.observe(day, repo.zone, filter).first()
        assertEquals(0, one.totals.expense)
        assertEquals(ExcludedTotals(0, 1_234, 1), one.excluded)

        // Hidden splits are in neither side: they are never visible.
        f.add(TransactionType.EXPENSE, "2026-11-09T10:00", f.food, 777, f.cash, "Secret", hidden = true)
        val again = f.stats.observe(day, repo.zone, filter).first()
        assertEquals(ExcludedTotals(0, 1_234, 1), again.excluded)
        assertEquals(1, again.hiddenSplitCount)
    }

    @Test
    fun excludedTotalsRespectAnchor() = runBlocking {
        // From the landlord's payment on the 7th to now: it, the movie and the concert.
        val window = StatsWindow.anchored(repo.at("2026-11-07T09:00"), repo.time.nowMillis(), repo.zone)
        val filter = StatisticsFilter(categoryIds = setOf(f.fun_), dateAnchorTransactionId = f.landlord)
        val result = f.statistics(window, filter)

        assertEquals(1_234 + 2_500, result.totals.expense)
        assertEquals(ExcludedTotals(income = 0, expense = 5_000, count = 1), result.excluded)

        // Both sides use the anchor's range: the earlier sandwich and payday are in neither.
        val everything = f.statistics(window, StatisticsFilter(dateAnchorTransactionId = f.landlord))
        assertEquals(ExcludedTotals.NONE, everything.excluded)
        assertEquals(5_000 + 1_234 + 2_500, everything.totals.expense)
        assertEquals(0, everything.totals.income)
    }

    @Test
    fun cardShownWhenAnyFilterIncludingSearchAmountAnchorIsActive() {
        assertFalse(StatisticsFilter().isActive)
        assertTrue(StatisticsFilter(searchQuery = "x").isActive)
        assertTrue(StatisticsFilter(amountMin = 1).isActive)
        assertTrue(StatisticsFilter(amountMax = 1).isActive)
        assertTrue(StatisticsFilter(dateAnchorTransactionId = 4).isActive)
        assertTrue(StatisticsFilter(walletId = 1).isActive)
        assertTrue(StatisticsFilter(categoryIds = setOf(1)).isActive)
        assertTrue(StatisticsFilter(tagIds = setOf(1)).isActive)
        assertTrue(StatisticsFilter(type = StatsTypeFilter.INCOME_ONLY).isActive)
    }

    @Test
    fun cardHiddenWhenNoFilterAndDefaultRange() {
        // The screen shows the card on hasActiveFilter; see StatFilterAnchorUiTest for the screen.
        val none = StatisticsFilter()
        assertFalse(none.isActive)
        assertEquals("", none.encode())
        assertEquals(none, StatisticsFilter.decode(""))
    }

    @Test
    fun clearFiltersResetsSearchAmountAnchorAndDate() {
        val everything = StatisticsFilter(
            walletId = 1, categoryIds = setOf(2), tagIds = setOf(3), type = StatsTypeFilter.EXPENSE_ONLY,
            searchQuery = "a; b=c %", amountMin = 100, amountMax = 900, dateAnchorTransactionId = 8,
        )
        // All of it survives being saved...
        assertEquals(everything, StatisticsFilter.decode(everything.encode()))
        // ...and cleared it is nothing, in the saved text too. The date is cleared on the screen.
        assertFalse(StatisticsFilter.NONE.isActive)
        assertEquals("", StatisticsFilter.NONE.encode())
    }
}
