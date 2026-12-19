package com.pesobudget.app.data

import com.pesobudget.app.data.repository.BudgetInput
import com.pesobudget.app.data.repository.Statistics
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.usecase.BudgetHealth
import com.pesobudget.app.domain.usecase.BudgetLevel
import com.pesobudget.app.domain.usecase.PeriodChange
import com.pesobudget.app.domain.usecase.StatsMath
import com.pesobudget.app.domain.usecase.TrendGranularity
import com.pesobudget.app.ui.screens.statistics.StatisticsUiState
import com.pesobudget.app.ui.screens.statistics.StatsFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** Net cash flow, savings rate, previous-period comparison and budget health of Statistics. */
@RunWith(RobolectricTestRunner::class)
class StatisticsAnalyticsTest {
    private lateinit var repo: TestRepositories
    private lateinit var stats: StatsRepository

    private val november = DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1))
    private val october = DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1))

    private var cash = 0L
    private var bank = 0L
    private var salary = 0L
    private var food = 0L

    @Before
    fun open() = runBlocking {
        repo = TestRepositories()
        stats = StatsRepository(repo.db)
        cash = repo.wallet("Cash", 100_000)
        bank = repo.wallet("Bank", 500_000, WalletType.BANK)
        salary = repo.category("Salary", CategoryType.INCOME)
        food = repo.category("Food")
    }

    @After
    fun close() = repo.db.close()

    private suspend fun statistics(
        range: DateRange = november,
        walletId: Long? = null,
    ): Statistics = stats.observe(range, repo.zone, walletId).first()

    private suspend fun add(
        type: TransactionType,
        date: String,
        wallet: Long,
        category: Long,
        amount: Long,
        hidden: Boolean = false,
    ) = repo.save(
        TransactionDraft(
            type = type,
            dateTime = repo.at(date),
            walletId = wallet,
            amount = amount,
            splits = listOf(SplitDraft(category, amount, excludedFromStatistics = hidden)),
        ),
    )

    private suspend fun income(date: String, amount: Long, wallet: Long = cash, hidden: Boolean = false) =
        add(TransactionType.INCOME, date, wallet, salary, amount, hidden)

    private suspend fun expense(date: String, amount: Long, wallet: Long = cash, hidden: Boolean = false) =
        add(TransactionType.EXPENSE, date, wallet, food, amount, hidden)

    private fun Statistics.nets() = netTrend.points.associate { it.start to it.total }.filterValues { it != 0L }

    private fun day(d: Int) = LocalDate.of(2026, 11, d)

    // Net cash flow

    @Test
    fun netCashFlowPerBucketIsIncomeMinusExpense() = runBlocking {
        income("2026-11-03T09:00", 10_000)
        expense("2026-11-03T18:00", 2_500)
        expense("2026-11-04T09:00", 4_000)
        income("2026-11-20T09:00", 1_000)
        income("2026-11-20T10:00", 500)
        expense("2026-11-20T11:00", 1_500)
        // Transfers move money and are in neither side.
        repo.save(repo.transfer(bank, cash, 9_000, fee = 25, date = "2026-11-10T09:00"))

        val result = statistics()
        assertEquals(TrendGranularity.DAY, result.netTrend.granularity)
        // A point for every day of November, so the bars line up with the other trend charts.
        assertEquals(30, result.netTrend.points.size)
        assertEquals(result.trend.points.map { it.start }, result.netTrend.points.map { it.start })
        assertEquals(mapOf(day(3) to 7_500L, day(4) to -4_000L), result.nets())
        assertEquals(result.totals.net, result.netTrend.points.sumOf { it.total })
        assertEquals(3_500, result.totals.net)

        // Over a long range the buckets are months, as in the other trend charts.
        val quarter = DateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 12, 1))
        income("2026-09-15T09:00", 6_000)
        expense("2026-10-15T09:00", 2_000)
        val monthly = statistics(quarter).netTrend
        assertEquals(TrendGranularity.MONTH, monthly.granularity)
        assertEquals(listOf(6_000L, -2_000L, 3_500L), monthly.points.map { it.total })
    }

    @Test
    fun netCashFlowRespectsHidden() = runBlocking {
        income("2026-11-05T09:00", 10_000)
        income("2026-11-05T10:00", 50_000, hidden = true)
        expense("2026-11-05T11:00", 3_000)
        expense("2026-11-06T09:00", 80_000, hidden = true)

        val result = statistics()
        assertEquals(mapOf(day(5) to 7_000L), result.nets())
        assertEquals(7_000, result.totals.net)
        // Hiding the only thing on a day empties that bucket.
        assertEquals(0L, result.netTrend.points.first { it.start == day(6) }.total)
    }

    @Test
    fun netCashFlowRespectsWalletFilter() = runBlocking {
        income("2026-11-05T09:00", 10_000, cash)
        expense("2026-11-05T10:00", 2_000, cash)
        income("2026-11-05T11:00", 4_000, bank)
        expense("2026-11-06T09:00", 9_000, bank)

        assertEquals(mapOf(day(5) to 8_000L), statistics(walletId = cash).nets())
        assertEquals(mapOf(day(5) to 4_000L, day(6) to -9_000L), statistics(walletId = bank).nets())
        assertEquals(mapOf(day(5) to 12_000L, day(6) to -9_000L), statistics().nets())
    }

    @Test
    fun netCashFlowEmptyStateWhenAllBucketsZero() = runBlocking {
        // Nothing at all: the chart has buckets, and every one of them is zero.
        val none = statistics()
        assertEquals(30, none.netTrend.points.size)
        assertTrue(none.netTrend.isEmpty)
        assertEquals(0, none.totals.net)

        // Income and expense that cancel out within every bucket, and a fully hidden day.
        income("2026-11-05T09:00", 3_000)
        expense("2026-11-05T10:00", 3_000)
        income("2026-11-07T09:00", 8_000, hidden = true)
        assertTrue(statistics().netTrend.isEmpty)

        // And anything that does not cancel out is a chart again.
        expense("2026-11-08T09:00", 1)
        assertTrue(!statistics().netTrend.isEmpty)
    }

    // Savings rate

    private suspend fun rate(range: DateRange = november): Int? {
        val totals = statistics(range).totals
        return StatsMath.savingsRate(totals.income, totals.expense)
    }

    @Test
    fun savingsRateFormulaMatchesTotals() = runBlocking {
        income("2026-11-05T09:00", 10_000)
        expense("2026-11-06T09:00", 2_500)
        assertEquals(75, rate())

        // Rounded to a whole percent, half up: (3,000 - 1,000) / 3,000 = 66.67%.
        assertEquals(67, StatsMath.savingsRate(3_000, 1_000))
        assertEquals(50, StatsMath.savingsRate(2_000, 1_000))
        assertEquals(100, StatsMath.savingsRate(2_000, 0))
        assertEquals(0, StatsMath.savingsRate(2_000, 2_000))

        // Hidden splits are in neither number.
        income("2026-11-07T09:00", 90_000, hidden = true)
        expense("2026-11-07T10:00", 90_000, hidden = true)
        assertEquals(75, rate())
    }

    @Test
    fun savingsRateIsDashWhenIncomeIsZero() = runBlocking {
        // No income and no expense, then expense only, then income that is all hidden.
        assertNull(rate())
        expense("2026-11-06T09:00", 2_500)
        assertNull(rate())
        income("2026-11-07T09:00", 5_000, hidden = true)
        assertNull(rate())
        assertNull(StatsMath.savingsRate(0, 0))
        assertNull(StatsMath.savingsRate(0, 1))
    }

    @Test
    fun savingsRateCanBeNegative() = runBlocking {
        income("2026-11-05T09:00", 10_000)
        expense("2026-11-06T09:00", 11_200)
        assertEquals(-12, rate())
        // Spending more than twice the income is a rate below -100%, not a clamped one.
        expense("2026-11-07T09:00", 10_000)
        assertEquals(-112, rate())
    }

    // Previous period

    private val tenDays = DateRange(LocalDate.of(2026, 11, 11), LocalDate.of(2026, 11, 21))

    @Test
    fun previousPeriodComparisonMatchesExactPriorWindow() = runBlocking {
        assertEquals(
            DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 11)),
            StatsMath.previousRange(tenDays),
        )
        // The window before November is as many days long as November, not "October".
        assertEquals(
            DateRange(LocalDate.of(2026, 10, 2), LocalDate.of(2026, 11, 1)),
            StatsMath.previousRange(november),
        )

        // Previous window: 1 to 10 Nov, to the minute.
        income("2026-10-31T23:59", 70_000)
        income("2026-11-01T00:00", 6_000)
        income("2026-11-10T23:59", 4_000)
        expense("2026-11-02T09:00", 5_000)
        expense("2026-11-05T09:00", 99_000, hidden = true)
        // Current window: 11 to 20 Nov.
        income("2026-11-11T00:00", 8_000)
        income("2026-11-20T23:59", 3_200)
        expense("2026-11-15T09:00", 4_600)
        income("2026-11-17T09:00", 77_000, hidden = true)
        // After the window.
        income("2026-11-21T00:00", 55_000)
        expense("2026-11-21T00:00", 55_000)

        val result = statistics(tenDays)
        assertEquals(11_200, result.totals.income)
        assertEquals(4_600, result.totals.expense)
        assertEquals(10_000, result.previousTotals.income)
        assertEquals(5_000, result.previousTotals.expense)

        assertEquals(PeriodChange.Up(12), StatsMath.change(result.totals.income, result.previousTotals.income))
        assertEquals(PeriodChange.Down(8), StatsMath.change(result.totals.expense, result.previousTotals.expense))
        assertEquals("\u2191 12% vs prev", PeriodChange.Up(12).label)
        assertEquals("\u2193 8% vs prev", PeriodChange.Down(8).label)
        assertEquals("no change", StatsMath.change(5_000, 5_000).label)
        // A change under half a percent is not shown as a rounded zero.
        assertEquals("\u2191 <1% vs prev", StatsMath.change(100_001, 100_000).label)

        // The wallet filter applies to both windows.
        income("2026-11-12T09:00", 1_000, bank)
        income("2026-11-03T09:00", 2_000, bank)
        val inBank = statistics(tenDays, bank)
        assertEquals(1_000, inBank.totals.income)
        assertEquals(2_000, inBank.previousTotals.income)
        assertEquals(0, inBank.previousTotals.expense)
    }

    @Test
    fun previousPeriodComparisonShowsNoPriorDataWhenPreviousIsEmpty() = runBlocking {
        income("2026-11-12T09:00", 8_000)
        expense("2026-11-13T09:00", 1_000)
        // The earlier window has only hidden splits, which count as nothing.
        income("2026-11-03T09:00", 20_000, hidden = true)

        val result = statistics(tenDays)
        assertEquals(0, result.previousTotals.income)
        assertEquals(0, result.previousTotals.expense)
        for ((current, previous) in listOf(result.totals.income to result.previousTotals.income,
            result.totals.expense to result.previousTotals.expense)) {
            val change = StatsMath.change(current, previous)
            assertEquals(PeriodChange.NoPriorData, change)
            assertEquals("No prior data", change.label)
        }
        // Zero against zero has no baseline either, and never a percentage.
        assertEquals(PeriodChange.NoPriorData, StatsMath.change(0, 0))
    }

    @Test
    fun previousPeriodComparisonShowsFullDropWhenCurrentIsZero() = runBlocking {
        income("2026-11-03T09:00", 6_000)
        expense("2026-11-04T09:00", 5_000)

        val result = statistics(tenDays)
        assertEquals(0, result.totals.income)
        assertEquals(0, result.totals.expense)
        val income = StatsMath.change(result.totals.income, result.previousTotals.income)
        val expense = StatsMath.change(result.totals.expense, result.previousTotals.expense)
        assertEquals(PeriodChange.Down(100), income)
        assertEquals("\u2193 100% vs prev", income.label)
        assertEquals("\u2193 100% vs prev", expense.label)
    }

    // Budget health

    private suspend fun budget(name: String, amount: Long, spent: Long, active: Boolean = true) {
        val category = repo.category(name)
        add(TransactionType.EXPENSE, "2026-11-10T09:00", cash, category, spent.coerceAtLeast(1))
        val id = repo.budgets.save(
            BudgetInput(
                categoryId = category,
                amount = amount,
                periodType = PeriodType.MONTHLY,
                startDate = LocalDate.of(2026, 11, 1),
            ),
        ).value()
        if (!active) repo.budgets.setActive(id, false)
    }

    private suspend fun uiState(range: DateRange = november): StatisticsUiState =
        StatisticsUiState(
            filter = StatsFilter(),
            range = range,
            statistics = statistics(range),
            wallets = emptyList(),
            budgets = repo.budgets.observeStatuses().first(),
        )

    @Test
    fun budgetHealthCountsUseExistingThresholds() = runBlocking {
        budget("Under", 10_000, 7_900)
        budget("Edge80", 10_000, 8_000)
        budget("Edge99", 10_000, 9_999)
        budget("Edge100", 10_000, 10_000)
        budget("Beyond", 10_000, 15_000)
        budget("Light", 10_000, 1)
        // Inactive budgets are not part of the picture.
        budget("Paused", 10_000, 20_000, active = false)

        val health = uiState().budgetHealth
        assertNotNull(health)
        assertEquals(BudgetHealth(onTrack = 2, warning = 2, over = 2), health)
        assertEquals(6, health!!.total)

        // The counts are the levels that the budget cards show.
        val levels = repo.budgets.observeStatuses().first()
            .filter { it.budget.isActive }
            .groupingBy { it.progress.level }.eachCount()
        assertEquals(2, levels[BudgetLevel.NORMAL])
        assertEquals(2, levels[BudgetLevel.WARNING])
        assertEquals(2, levels[BudgetLevel.OVER])
    }

    @Test
    fun budgetHealthHiddenWhenNoBudgetsExist() = runBlocking {
        expense("2026-11-10T09:00", 4_000)
        assertNull(uiState().budgetHealth)
        // Only an inactive budget: still nothing to show.
        budget("Paused", 10_000, 5_000, active = false)
        assertNull(uiState().budgetHealth)
        budget("Live", 10_000, 5_000)
        assertEquals(BudgetHealth(1, 0, 0), uiState().budgetHealth)
    }

    @Test
    fun budgetHealthUsesCurrentPeriodNotSelectedRange() = runBlocking {
        // "Now" is 28 Nov, so the budget's current period is November.
        val category = repo.category("Treats")
        repo.budgets.save(
            BudgetInput(
                categoryId = category, amount = 10_000, periodType = PeriodType.MONTHLY,
                startDate = LocalDate.of(2026, 11, 1),
            ),
        ).value()
        add(TransactionType.EXPENSE, "2026-10-20T09:00", cash, category, 25_000)

        // October is over budget, but it is not the budget's period: nothing spent this month.
        assertEquals(BudgetHealth(1, 0, 0), uiState(october).budgetHealth)
        assertEquals(BudgetHealth(1, 0, 0), uiState(november).budgetHealth)

        add(TransactionType.EXPENSE, "2026-11-12T09:00", cash, category, 9_000)
        // The same answer whichever range is selected.
        assertEquals(BudgetHealth(0, 1, 0), uiState(october).budgetHealth)
        assertEquals(BudgetHealth(0, 1, 0), uiState(november).budgetHealth)
        assertEquals(BudgetHealth(0, 1, 0), uiState(tenDays).budgetHealth)
    }
}
