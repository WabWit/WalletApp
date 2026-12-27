package com.pesobudget.app.data

import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.STATS_DEFAULT_RANGE
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.pesobudget.app.data.repository.PreferencesRepository
import com.pesobudget.app.data.repository.Statistics
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.statisticsFilter
import com.pesobudget.app.domain.model.StatsTypeFilter
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.usecase.PeriodChange
import com.pesobudget.app.domain.usecase.StatsMath
import com.pesobudget.app.data.repository.BudgetInput
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.usecase.BudgetHealth
import com.pesobudget.app.ui.screens.statistics.StatisticsUiState
import com.pesobudget.app.ui.screens.statistics.StatsFilter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/**
 * The Statistics wallet, category, tag and type filters against every aggregation. November 2026
 * is the range and October the window before it.
 */
@RunWith(RobolectricTestRunner::class)
class StatFilterTest {
    @get:Rule
    val folder = TemporaryFolder()

    private lateinit var repo: TestRepositories
    private lateinit var stats: StatsRepository

    private val november = DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1))
    private val october = DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1))

    private var cash = 0L
    private var bank = 0L
    private var salary = 0L
    private var bonus = 0L
    private var food = 0L
    private var rent = 0L
    private var payroll = 0L
    private var lunch = 0L
    private var monthly = 0L

    @Before
    fun open() = runBlocking {
        repo = TestRepositories()
        stats = StatsRepository(repo.db)
        cash = repo.wallet("Cash", 100_000)
        bank = repo.wallet("Bank", 500_000, WalletType.BANK)
        salary = repo.category("Salary", CategoryType.INCOME)
        bonus = repo.category("Bonus", CategoryType.INCOME)
        food = repo.category("Food")
        rent = repo.category("Rent")
        payroll = repo.categories.addTag(salary, "payroll").value()
        lunch = repo.categories.addTag(food, "lunch").value()
        monthly = repo.categories.addTag(rent, "monthly").value()

        // November: income 12,000 and expenses 9,500.
        income("2026-11-03T09:00", salary, 10_000, cash, setOf(payroll))
        income("2026-11-04T09:00", bonus, 2_000, bank)
        expense("2026-11-05T09:00", food, 3_000, cash, setOf(lunch))
        expense("2026-11-06T09:00", food, 1_500, bank)
        expense("2026-11-07T09:00", rent, 5_000, bank, setOf(monthly))
        // October, the window before: income 8,000 and expenses 6,000.
        income("2026-10-03T09:00", salary, 8_000, cash, setOf(payroll))
        expense("2026-10-05T09:00", food, 2_000, cash, setOf(lunch))
        expense("2026-10-06T09:00", rent, 4_000, bank)
        Unit
    }

    @After
    fun close() = repo.db.close()

    private suspend fun add(
        type: TransactionType,
        date: String,
        category: Long,
        amount: Long,
        wallet: Long,
        tags: Set<Long>,
        hidden: Boolean,
    ) = repo.save(
        TransactionDraft(
            type = type,
            dateTime = repo.at(date),
            walletId = wallet,
            amount = amount,
            splits = listOf(SplitDraft(category, amount, tagIds = tags, excludedFromStatistics = hidden)),
        ),
    )

    private suspend fun income(
        date: String, category: Long, amount: Long, wallet: Long,
        tags: Set<Long> = emptySet(), hidden: Boolean = false,
    ) = add(TransactionType.INCOME, date, category, amount, wallet, tags, hidden)

    private suspend fun expense(
        date: String, category: Long, amount: Long, wallet: Long,
        tags: Set<Long> = emptySet(), hidden: Boolean = false,
    ) = add(TransactionType.EXPENSE, date, category, amount, wallet, tags, hidden)

    private suspend fun statistics(filter: TransactionFilter = statisticsFilter()): Statistics =
        stats.observe(november, repo.zone, filter, october).first()

    private fun Statistics.nets() = netTrend.points.associate { it.start to it.total }.filterValues { it != 0L }

    private fun day(d: Int) = LocalDate.of(2026, 11, d)

    private fun uiState(filter: TransactionFilter, statistics: Statistics) = StatisticsUiState(
        filter = StatsFilter(walletId = filter.walletId),
        range = november,
        statistics = statistics,
        wallets = emptyList(),
        statFilter = filter,
    )

    @Test
    fun categoryFilterAppliesToAllAggregations() = runBlocking {
        val everything = statistics()
        assertEquals(12_000, everything.totals.income)
        assertEquals(9_500, everything.totals.expense)

        val result = statistics(statisticsFilter(categoryIds = setOf(salary, food)))

        // Summary totals, and the figures derived from them.
        assertEquals(10_000, result.totals.income)
        assertEquals(4_500, result.totals.expense)
        assertEquals(5_500, result.totals.net)
        assertEquals(55, StatsMath.savingsRate(result.totals.income, result.totals.expense))
        // Income and expense donuts hold only the chosen categories.
        assertEquals(listOf("Salary" to 10_000L), result.incomeCategories.map { it.name to it.total })
        assertEquals(listOf("Food" to 4_500L), result.categories.map { it.name to it.total })
        // Both trends, and the net cash flow made from them.
        assertEquals(10_000, result.incomeTrend.points.sumOf { it.total })
        assertEquals(4_500, result.trend.points.sumOf { it.total })
        assertEquals(mapOf(day(3) to 10_000L, day(5) to -3_000L, day(6) to -1_500L), result.nets())
        assertEquals(5_500, result.netTrend.points.sumOf { it.total })
        // The summary figures count only what passed.
        assertEquals(1, result.incomeSummary.count)
        assertEquals(2, result.expenseSummary.count)
    }

    @Test
    fun tagFilterAppliesToAllAggregations() = runBlocking {
        val result = statistics(statisticsFilter(tagIds = setOf(payroll, lunch)))

        assertEquals(10_000, result.totals.income)
        assertEquals(3_000, result.totals.expense)
        assertEquals(7_000, result.totals.net)
        assertEquals(70, StatsMath.savingsRate(result.totals.income, result.totals.expense))
        assertEquals(listOf("Salary" to 10_000L), result.incomeCategories.map { it.name to it.total })
        assertEquals(listOf("Food" to 3_000L), result.categories.map { it.name to it.total })
        assertEquals(10_000, result.incomeTrend.points.sumOf { it.total })
        assertEquals(3_000, result.trend.points.sumOf { it.total })
        assertEquals(mapOf(day(3) to 10_000L, day(5) to -3_000L), result.nets())
        assertEquals(1, result.incomeSummary.count)
        assertEquals(1, result.expenseSummary.count)

        // A split with two tags passes when either one is chosen, and counts once.
        val both = repo.categories.addTag(food, "treat").value()
        repo.save(
            repo.draft(cash, food, 700, date = "2026-11-08T09:00", tagIds = setOf(lunch, both)),
        )
        val either = statistics(statisticsFilter(tagIds = setOf(lunch, both)))
        assertEquals(3_000 + 700, either.totals.expense)
        assertEquals(listOf(3_700L), either.categories.map { it.total })
    }

    @Test
    fun typeFilterExcludesTheOtherType() = runBlocking {
        repo.save(repo.transfer(bank, cash, 1_000, fee = 25, date = "2026-11-10T09:00"))
        assertEquals(25, statistics().totals.fees)

        val incomeOnly = statistics(statisticsFilter(type = StatsTypeFilter.INCOME_ONLY))
        assertEquals(12_000, incomeOnly.totals.income)
        assertEquals(0, incomeOnly.totals.expense)
        assertEquals(emptyList<Any>(), incomeOnly.categories)
        assertEquals(0, incomeOnly.trend.points.sumOf { it.total })
        assertEquals(0, incomeOnly.expenseSummary.count)
        assertEquals(2, incomeOnly.incomeCategories.size)
        // Net cash flow has only income in it, so no bar is below zero.
        assertTrue(incomeOnly.netTrend.points.all { it.total >= 0 })
        assertEquals(mapOf(day(3) to 10_000L, day(4) to 2_000L), incomeOnly.nets())
        // A transfer fee is neither income nor expense.
        assertEquals(0, incomeOnly.totals.fees)
        assertEquals(0, incomeOnly.previousTotals.expense)
        assertEquals(8_000, incomeOnly.previousTotals.income)

        val expenseOnly = statistics(statisticsFilter(type = StatsTypeFilter.EXPENSE_ONLY))
        assertEquals(0, expenseOnly.totals.income)
        assertEquals(9_500, expenseOnly.totals.expense)
        assertEquals(emptyList<Any>(), expenseOnly.incomeCategories)
        assertEquals(0, expenseOnly.incomeTrend.points.sumOf { it.total })
        assertTrue(expenseOnly.netTrend.points.all { it.total <= 0 })
        assertEquals(null, StatsMath.savingsRate(expenseOnly.totals.income, expenseOnly.totals.expense))
    }

    @Test
    fun combinedFiltersAreAndedNotOred() = runBlocking {
        // Food is paid from cash (3,000, tagged lunch) and from the bank (1,500, untagged); this
        // one is from the bank and tagged lunch, so only it passes all three.
        repo.save(repo.draft(bank, food, 700, date = "2026-11-08T09:00", tagIds = setOf(lunch)))

        val all = statisticsFilter(walletId = bank, categoryIds = setOf(food), tagIds = setOf(lunch))
        val result = statistics(all)
        assertEquals(700, result.totals.expense)
        assertEquals(0, result.totals.income)
        assertEquals(1, result.expenseSummary.count)
        assertEquals(listOf(700L), result.categories.map { it.total })

        // Two of the three would let more through, and any one of them still more.
        assertEquals(3_000 + 700, statistics(statisticsFilter(categoryIds = setOf(food), tagIds = setOf(lunch))).totals.expense)
        assertEquals(1_500 + 700, statistics(statisticsFilter(walletId = bank, categoryIds = setOf(food))).totals.expense)
        assertEquals(700, statistics(statisticsFilter(walletId = bank, tagIds = setOf(lunch))).totals.expense)
        assertEquals(700 + 1_500 + 5_000, statistics(statisticsFilter(walletId = bank, type = StatsTypeFilter.EXPENSE_ONLY)).totals.expense)

        // Right wallet and category but a tag the split does not have: nothing.
        val none = statistics(
            statisticsFilter(walletId = cash, categoryIds = setOf(rent), tagIds = setOf(monthly)),
        )
        assertEquals(0, none.totals.expense)
        assertEquals(0, none.expenseSummary.count)
        // Right category and tag, wrong type.
        val wrongType = statistics(
            statisticsFilter(categoryIds = setOf(food), type = StatsTypeFilter.INCOME_ONLY),
        )
        assertEquals(0, wrongType.totals.expense)
        assertEquals(0, wrongType.totals.income)
    }

    @Test
    fun filteredTotalCardShownOnlyWhenAnyFilterIsActive() {
        assertFalse(statisticsFilter().isActiveBesidesPeriod)
        assertTrue(statisticsFilter(walletId = 1).isActiveBesidesPeriod)
        assertTrue(statisticsFilter(categoryIds = setOf(2)).isActiveBesidesPeriod)
        assertTrue(statisticsFilter(tagIds = setOf(3)).isActiveBesidesPeriod)
        assertTrue(statisticsFilter(type = StatsTypeFilter.INCOME_ONLY).isActiveBesidesPeriod)
        assertTrue(statisticsFilter(type = StatsTypeFilter.EXPENSE_ONLY).isActiveBesidesPeriod)
        assertFalse(statisticsFilter(type = StatsTypeFilter.ALL).isActiveBesidesPeriod)
    }

    @Test
    fun filteredTotalCardShowsCorrectTotalsAndCount() = runBlocking {
        val state = uiState(
            statisticsFilter(categoryIds = setOf(food, rent, salary)),
            statistics(statisticsFilter(categoryIds = setOf(food, rent, salary))),
        )
        assertEquals(10_000, state.statistics.totals.income)
        assertEquals(9_500, state.statistics.totals.expense)
        assertEquals(500, state.statistics.totals.net)
        // One income split and three expense splits.
        assertEquals(4, state.filteredSplitCount)
    }

    @Test
    fun filteredTotalCardHiddenCountMatchesHiddenSplitsInFilters() = runBlocking {
        expense("2026-11-09T09:00", food, 9_000, cash, setOf(lunch), hidden = true)
        expense("2026-11-09T10:00", rent, 8_000, bank, hidden = true)
        income("2026-11-09T11:00", bonus, 7_000, bank, hidden = true)
        // Hidden but outside November.
        expense("2026-10-09T10:00", food, 1_000, cash, hidden = true)

        assertEquals(3, statistics().hiddenSplitCount)
        assertEquals(2, statistics(statisticsFilter(walletId = bank)).hiddenSplitCount)
        assertEquals(1, statistics(statisticsFilter(categoryIds = setOf(food))).hiddenSplitCount)
        assertEquals(1, statistics(statisticsFilter(tagIds = setOf(lunch))).hiddenSplitCount)
        assertEquals(1, statistics(statisticsFilter(type = StatsTypeFilter.INCOME_ONLY)).hiddenSplitCount)
        assertEquals(2, statistics(statisticsFilter(type = StatsTypeFilter.EXPENSE_ONLY)).hiddenSplitCount)
        assertEquals(0, statistics(statisticsFilter(walletId = cash, categoryIds = setOf(rent))).hiddenSplitCount)

        // The list behind the "N hidden" chip follows the same filters.
        val filter = statisticsFilter(walletId = bank, type = StatsTypeFilter.EXPENSE_ONLY)
        assertEquals(1, stats.hidden(november, repo.zone, filter).first().size)
        assertEquals(1, stats.hiddenSplitCount(november, repo.zone, filter).first())
        assertEquals(3, stats.hidden(november, repo.zone, statisticsFilter()).first().size)
    }

    @Test
    fun previousPeriodComparisonRespectsFiltersInBothWindows() = runBlocking {
        val foodOnly = statistics(statisticsFilter(categoryIds = setOf(food)))
        // November food is 4,500 and October's is 2,000; no income is in either window.
        assertEquals(4_500, foodOnly.totals.expense)
        assertEquals(2_000, foodOnly.previousTotals.expense)
        assertEquals(0, foodOnly.previousTotals.income)
        assertEquals(
            PeriodChange.Up(125),
            StatsMath.change(foodOnly.totals.expense, foodOnly.previousTotals.expense),
        )

        val rentFilter = statistics(statisticsFilter(categoryIds = setOf(rent)))
        assertEquals(PeriodChange.Up(25), StatsMath.change(rentFilter.totals.expense, rentFilter.previousTotals.expense))

        // A tag only some of last month's splits had, in the other window too.
        val tagged = statistics(statisticsFilter(tagIds = setOf(payroll, lunch)))
        assertEquals(8_000, tagged.previousTotals.income)
        assertEquals(2_000, tagged.previousTotals.expense)

        val inBank = statistics(statisticsFilter(walletId = bank))
        assertEquals(0, inBank.previousTotals.income)
        assertEquals(4_000, inBank.previousTotals.expense)

        val incomeOnly = statistics(statisticsFilter(type = StatsTypeFilter.INCOME_ONLY))
        assertEquals(0, incomeOnly.previousTotals.expense)
        assertEquals(8_000, incomeOnly.previousTotals.income)
    }

    @Test
    fun hiddenSplitsExcludedFromIncomeExpenseTotalsEvenWhenFiltersMatch() = runBlocking {
        expense("2026-11-09T09:00", food, 9_000, cash, setOf(lunch), hidden = true)
        income("2026-11-09T10:00", salary, 50_000, cash, setOf(payroll), hidden = true)

        val filter = statisticsFilter(
            walletId = cash, categoryIds = setOf(food, salary), tagIds = setOf(lunch, payroll),
        )
        val result = statistics(filter)
        assertEquals(10_000, result.totals.income)
        assertEquals(3_000, result.totals.expense)
        assertEquals(1, result.incomeSummary.count)
        assertEquals(1, result.expenseSummary.count)
        assertEquals(listOf(3_000L), result.categories.map { it.total })
        assertEquals(2, result.hiddenSplitCount)

        // Only hidden splits match: nothing is visible, and the two are counted as hidden.
        expense("2026-11-11T09:00", rent, 6_000, bank, hidden = true)
        val onlyHidden = statistics(statisticsFilter(categoryIds = setOf(rent), walletId = bank, type = StatsTypeFilter.EXPENSE_ONLY))
        assertEquals(5_000, onlyHidden.totals.expense)
        assertEquals(1, onlyHidden.hiddenSplitCount)
    }

    @Test
    fun emptyStateWhenFiltersMatchNothing() = runBlocking {
        val filter = statisticsFilter(categoryIds = setOf(bonus), type = StatsTypeFilter.EXPENSE_ONLY)
        val result = statistics(filter)
        assertEquals(0, result.totals.income)
        assertEquals(0, result.totals.expense)
        assertEquals(emptyList<Any>(), result.categories)
        assertEquals(emptyList<Any>(), result.incomeCategories)

        val state = uiState(filter, result)
        assertTrue(state.statFilter.isActiveBesidesPeriod)
        assertEquals(0, state.filteredSplitCount)
        // Without a filter the same range has splits to show.
        assertTrue(uiState(statisticsFilter(), statistics()).filteredSplitCount > 0)
    }

    @Test
    fun clearFiltersButtonResetsAllFilters() = runBlocking {
        val file = folder.newFile("clear.preferences_pb").also { it.delete() }
        val job = Job()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        val preferences = PreferencesRepository(store)
        try {
            preferences.setStatsFilter(
                statisticsFilter(cash, setOf(food), setOf(lunch), StatsTypeFilter.EXPENSE_ONLY),
            )
            assertTrue(preferences.statsFilter.first().isActiveBesidesPeriod)

            // What the button does: the filter goes back to nothing.
            preferences.setStatsFilter(statisticsFilter())
            assertEquals(statisticsFilter(), preferences.statsFilter.first())
            assertFalse(preferences.statsFilter.first().isActiveBesidesPeriod)
            // And the figures are the unfiltered ones again.
            val back = statistics(preferences.statsFilter.first())
            assertEquals(statistics().totals, back.totals)
        } finally {
            job.cancelAndJoin()
        }
    }

    @Test
    fun filterPersistsAcrossRestart() {
        val file = folder.newFile("stats-filter.preferences_pb").also { it.delete() }

        // Each call is a fresh store over the same file, closed again afterwards: an app restart.
        fun <T> session(use: suspend (PreferencesRepository) -> T): T = runBlocking {
            val job = Job()
            val store = PreferenceDataStoreFactory.create(
                scope = CoroutineScope(Dispatchers.IO + job),
            ) { file }
            try {
                use(PreferencesRepository(store))
            } finally {
                job.cancelAndJoin()
            }
        }

        // Nothing chosen yet: nothing filtered.
        assertEquals(statisticsFilter(), session { it.statsFilter.first() })

        val choices = listOf(
            statisticsFilter(walletId = 7),
            statisticsFilter(categoryIds = setOf(3, 1, 2)),
            statisticsFilter(tagIds = setOf(9)),
            statisticsFilter(type = StatsTypeFilter.INCOME_ONLY),
            statisticsFilter(5, setOf(1, 4), setOf(6, 8), StatsTypeFilter.EXPENSE_ONLY),
            statisticsFilter(),
        )
        for (choice in choices) {
            session { it.setStatsFilter(choice) }
            assertEquals(choice, session { it.statsFilter.first() })
        }

        // Unreadable text means no filter, and ids that no longer exist are dropped when used.
        assertEquals(statisticsFilter(), TransactionFilter.decode("garbage;;=;w=x;c=a,b;type=NOPE", STATS_DEFAULT_RANGE))
        assertEquals(statisticsFilter(), TransactionFilter.decode(null, STATS_DEFAULT_RANGE))
        val stale = statisticsFilter(5, setOf(1, 4), setOf(6, 8), StatsTypeFilter.EXPENSE_ONLY)
        assertEquals(
            statisticsFilter(null, setOf(1), setOf(8), StatsTypeFilter.EXPENSE_ONLY),
            stale.keeping(walletIds = setOf(1, 2), categories = setOf(1, 2), tags = setOf(8)),
        )
    }

    @Test
    fun walletComparisonChartIgnoresFilters() = runBlocking {
        suspend fun chart(filter: TransactionFilter) = StatisticsUiState(
            filter = StatsFilter(walletId = filter.walletId),
            range = november,
            statistics = statistics(filter),
            wallets = repo.wallets.observeAll().first(),
            statFilter = filter,
        ).let { state -> state.comparison.map { it.wallet.name to it.balance } to state.balances }

        val unfiltered = chart(statisticsFilter())
        assertEquals(2, unfiltered.first.size)
        for (filter in listOf(
            statisticsFilter(walletId = bank),
            statisticsFilter(categoryIds = setOf(food)),
            statisticsFilter(tagIds = setOf(lunch)),
            statisticsFilter(type = StatsTypeFilter.INCOME_ONLY),
            statisticsFilter(bank, setOf(rent), setOf(monthly), StatsTypeFilter.EXPENSE_ONLY),
        )) {
            assertEquals(unfiltered, chart(filter))
        }
    }

    @Test
    fun budgetHealthIgnoresFilters() = runBlocking {
        for (category in listOf(food, rent)) {
            repo.budgets.save(
                BudgetInput(
                    categoryId = category,
                    amount = 10_000,
                    periodType = PeriodType.MONTHLY,
                    startDate = LocalDate.of(2026, 11, 1),
                ),
            ).value()
        }
        val statuses = repo.budgets.observeStatuses().first()
        fun health(filter: TransactionFilter, statistics: Statistics) = StatisticsUiState(
            filter = StatsFilter(walletId = filter.walletId),
            range = november,
            statistics = statistics,
            wallets = emptyList(),
            budgets = statuses,
            statFilter = filter,
        ).budgetHealth

        val unfiltered = health(statisticsFilter(), statistics())
        assertEquals(2, unfiltered!!.total)
        val narrowed = statisticsFilter(walletId = cash, categoryIds = setOf(salary), type = StatsTypeFilter.INCOME_ONLY)
        assertEquals(unfiltered, health(narrowed, statistics(narrowed)))
        assertEquals(BudgetHealth(onTrack = 2, warning = 0, over = 0), unfiltered)
    }
}
