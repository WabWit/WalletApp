package com.pesobudget.app.data

import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.statisticsFilter
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** The Statistics amount range: each split's own amount, both ends included. */
@RunWith(RobolectricTestRunner::class)
class StatFilterAmountTest {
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

    private fun range(min: Long?, max: Long?) = statisticsFilter(amountMin = min, amountMax = max)

    @Test
    fun amountMinAndMaxApplyToSplitAmount() = runBlocking {
        // The expenses are 3,000, 1,500, 5,000, 1,234 and 2,500; the income is 10,000.
        val result = f.statistics(range(1_500, 3_000))
        assertEquals(0, result.totals.income)
        assertEquals(3_000 + 1_500 + 2_500, result.totals.expense)

        // A transaction of 4,000 in two splits: the range is about the splits, not the 4,000.
        repo.save(
            TransactionDraft(
                type = TransactionType.EXPENSE,
                dateTime = repo.at("2026-11-10T09:00"),
                walletId = f.cash,
                amount = 4_000,
                note = "Mixed",
                splits = listOf(SplitDraft(f.food, 1_000), SplitDraft(f.fun_, 3_000)),
            ),
        )
        val splits = f.statistics(range(2_500, 3_500))
        // The 3,000 of the sandwich, the 2,500 concert and the 3,000 split of the mixed one.
        assertEquals(3_000 + 2_500 + 3_000, splits.totals.expense)
        assertEquals(3, splits.expenseSummary.count)
        assertEquals(0, f.statistics(range(4_000, 4_000)).totals.expense)
        // Nothing is left of a range that ends before it starts.
        assertEquals(0, f.statistics(range(3_000, 1_000)).totals.expense)
    }

    @Test
    fun amountMinOnly() = runBlocking {
        val result = f.statistics(range(5_000, null))
        assertEquals(10_000, result.totals.income)
        assertEquals(5_000, result.totals.expense)
        assertTrue(range(5_000, null).isActiveBesidesPeriod)
    }

    @Test
    fun amountMaxOnly() = runBlocking {
        val result = f.statistics(range(null, 1_500))
        assertEquals(0, result.totals.income)
        assertEquals(1_500 + 1_234, result.totals.expense)
        assertTrue(range(null, 1_500).isActiveBesidesPeriod)
        assertFalse(range(null, null).isActiveBesidesPeriod)
    }

    @Test
    fun amountRangeIsInclusive() = runBlocking {
        assertEquals(1_500, f.statistics(range(1_500, 1_500)).totals.expense)
        assertEquals(3_000, f.statistics(range(3_000, 3_000)).totals.expense)
        // One centavo either way leaves the split out.
        assertEquals(0, f.statistics(range(1_501, 1_999)).totals.expense)
        assertEquals(1_234, f.statistics(range(1_000, 1_499)).totals.expense)
        assertEquals(0, f.statistics(range(1_501, 1_501)).totals.expense)
        // Zero is a bound like any other.
        assertEquals(f.statistics().totals, f.statistics(range(0, null)).totals)
        assertTrue(range(0, null).isActiveBesidesPeriod)
    }

    @Test
    fun amountRangeAppliesToAllAggregations() = runBlocking {
        val result = f.statistics(range(2_000, 5_000))

        assertEquals(0, result.totals.income)
        assertEquals(3_000 + 5_000 + 2_500, result.totals.expense)
        assertEquals(
            listOf("Rent" to 5_000L, "Food" to 3_000L, "Fun" to 2_500L),
            result.categories.map { it.name to it.total },
        )
        assertEquals(emptyList<Any>(), result.incomeCategories)
        assertEquals(10_500, result.trend.points.sumOf { it.total })
        assertEquals(0, result.incomeTrend.points.sumOf { it.total })
        with(f) {
            assertEquals(
                mapOf(day(5) to -3_000L, day(7) to -5_000L, day(20) to -2_500L),
                result.nets(),
            )
        }
        assertEquals(3, result.expenseSummary.count)
        // The window before is read with the same range: last month's pizza is 2,000, the
        // payday of 8,000 is above it.
        assertEquals(2_000, result.previousTotals.expense)
        assertEquals(0, result.previousTotals.income)

        // An income-sized range finds the income and its donut.
        val income = f.statistics(range(9_000, null))
        assertEquals(10_000, income.totals.income)
        assertEquals(listOf("Salary" to 10_000L), income.incomeCategories.map { it.name to it.total })
        assertEquals(10_000, income.incomeTrend.points.sumOf { it.total })
        assertEquals(0, income.previousTotals.income)
    }
}
