package com.pesobudget.app.data

import com.pesobudget.app.data.repository.Statistics
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.usecase.StatsMath
import com.pesobudget.app.domain.usecase.TrendGranularity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** Income charts and the summary figures of Statistics, over the splits that are shown. */
@RunWith(RobolectricTestRunner::class)
class IncomeStatisticsTest {
    private lateinit var repo: TestRepositories
    private lateinit var stats: StatsRepository

    private val november = DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1))

    private var cash = 0L
    private var bank = 0L
    private var salary = 0L
    private var gift = 0L
    private var food = 0L
    private var bills = 0L

    @Before
    fun open() = runBlocking {
        repo = TestRepositories()
        stats = StatsRepository(repo.db)
        cash = repo.wallet("Cash", 100_000)
        bank = repo.wallet("Bank", 500_000, WalletType.BANK)
        salary = repo.category("Salary", CategoryType.INCOME)
        gift = repo.category("Gift", CategoryType.INCOME)
        food = repo.category("Food")
        bills = repo.category("Bills")
    }

    @After
    fun close() = repo.db.close()

    private suspend fun statistics(
        walletId: Long? = null,
        range: DateRange = november,
    ): Statistics = stats.observe(range, repo.zone, walletId).first()

    private fun split(category: Long, amount: Long, hidden: Boolean = false, wallet: Long? = null) =
        SplitDraft(category, amount, excludedFromStatistics = hidden, walletId = wallet)

    private fun draft(
        type: TransactionType,
        date: String,
        wallet: Long,
        vararg splits: SplitDraft,
    ) = TransactionDraft(
        type = type,
        dateTime = repo.at(date),
        walletId = wallet,
        amount = splits.sumOf { it.amount!! },
        splits = splits.toList(),
    )

    private suspend fun income(date: String, wallet: Long, vararg splits: SplitDraft) =
        repo.save(draft(TransactionType.INCOME, date, wallet, *splits))

    private suspend fun expense(date: String, wallet: Long, vararg splits: SplitDraft) =
        repo.save(draft(TransactionType.EXPENSE, date, wallet, *splits))

    private fun Statistics.incomeByName() = incomeCategories.associate { it.name to it.total }

    @Test
    fun incomeDonutSumsVisibleIncomeSplitsOnly() = runBlocking {
        income("2026-11-10T09:00", cash, split(salary, 7_000), split(gift, 300), split(gift, 200, hidden = true))
        income("2026-11-12T09:00", bank, split(salary, 1_000))
        // Not income: an expense and a transfer.
        expense("2026-11-13T09:00", cash, split(food, 5_000))
        repo.save(repo.transfer(bank, cash, 2_000, fee = 25, date = "2026-11-14T09:00"))

        val result = statistics()
        assertEquals(mapOf("Salary" to 8_000L, "Gift" to 300L), result.incomeByName())
        // Biggest first, and the donut adds up to the income total.
        assertEquals(listOf("Salary", "Gift"), result.incomeCategories.map { it.name })
        assertEquals(result.totals.income, result.incomeCategories.sumOf { it.total })
        assertEquals(8_300, result.totals.income)
    }

    @Test
    fun incomeDonutRespectsDateRange() = runBlocking {
        income("2026-10-31T23:59", cash, split(salary, 9_000))
        income("2026-11-01T00:00", cash, split(salary, 1_000))
        income("2026-11-30T23:59", cash, split(gift, 2_000))
        income("2026-12-01T00:00", cash, split(salary, 5_000))

        assertEquals(mapOf("Salary" to 1_000L, "Gift" to 2_000L), statistics().incomeByName())
        val december = DateRange(LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 1))
        assertEquals(mapOf("Salary" to 5_000L), statistics(range = december).incomeByName())
    }

    @Test
    fun incomeDonutRespectsWalletFilter() = runBlocking {
        // 8,000 of income: 6,000 to Cash and 2,000 to Bank, as two splits of one transaction.
        income(
            "2026-11-10T09:00", cash,
            split(salary, 6_000, wallet = cash), split(gift, 2_000, wallet = bank),
        )
        income("2026-11-11T09:00", bank, split(salary, 500))

        assertEquals(mapOf("Salary" to 6_500L, "Gift" to 2_000L), statistics().incomeByName())
        // Only the splits in the wallet, not every transaction that touched it.
        assertEquals(mapOf("Gift" to 2_000L, "Salary" to 500L), statistics(bank).incomeByName())
        assertEquals(mapOf("Salary" to 6_000L), statistics(cash).incomeByName())
    }

    @Test
    fun incomeDonutExcludesHiddenSplits() = runBlocking {
        val id = income("2026-11-10T09:00", cash, split(salary, 4_000, hidden = true), split(gift, 1_000))
        income("2026-11-11T09:00", cash, split(salary, 700))

        assertEquals(mapOf("Gift" to 1_000L, "Salary" to 700L), statistics().incomeByName())

        // Showing the hidden split brings it back, and hiding it again takes it away.
        val hiddenSplit = repo.transactions.get(id)!!.splits.first { it.split.amount == 4_000L }.split.id
        repo.transactions.setSplitExcludedFromStatistics(hiddenSplit, false).value()
        assertEquals(mapOf("Salary" to 4_700L, "Gift" to 1_000L), statistics().incomeByName())
        repo.transactions.setSplitExcludedFromStatistics(hiddenSplit, true).value()
        assertEquals(mapOf("Gift" to 1_000L, "Salary" to 700L), statistics().incomeByName())
    }

    @Test
    fun incomeTrendReflectsVisibleIncomeSplitsOnly() = runBlocking {
        income("2026-11-10T09:00", cash, split(salary, 7_000), split(gift, 200, hidden = true))
        income("2026-11-10T18:00", bank, split(gift, 300))
        income("2026-11-20T09:00", cash, split(salary, 1_000))
        expense("2026-11-10T10:00", cash, split(food, 5_000))
        repo.save(repo.transfer(bank, cash, 2_000, date = "2026-11-10T11:00"))

        val trend = statistics().incomeTrend
        assertEquals(TrendGranularity.DAY, trend.granularity)
        val byDay = trend.points.associate { it.start to it.total }
        assertEquals(7_300L, byDay[LocalDate.of(2026, 11, 10)])
        assertEquals(1_000L, byDay[LocalDate.of(2026, 11, 20)])
        assertEquals(8_300L, trend.points.sumOf { it.total })
        assertTrue(!trend.isEmpty)

        // Wallet filter: only the Bank split.
        val bankTrend = statistics(bank).incomeTrend
        assertEquals(300L, bankTrend.points.sumOf { it.total })
    }

    @Test
    fun incomeTrendBucketsMatchExistingSpendingTrendRules() = runBlocking {
        income("2026-09-15T09:00", cash, split(salary, 1_000))
        income("2026-10-15T09:00", cash, split(salary, 2_000))
        income("2026-11-15T09:00", cash, split(salary, 3_000))
        expense("2026-09-16T09:00", cash, split(food, 100))
        expense("2026-11-16T09:00", cash, split(food, 200))

        // A month is daily, three months monthly: exactly as the spending trend is bucketed.
        for (range in listOf(
            november,
            DateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 12, 1)),
        )) {
            val result = statistics(range = range)
            assertEquals(result.trend.granularity, result.incomeTrend.granularity)
            assertEquals(result.trend.points.map { it.start }, result.incomeTrend.points.map { it.start })
        }
        val quarter = statistics(range = DateRange(LocalDate.of(2026, 9, 1), LocalDate.of(2026, 12, 1)))
        assertEquals(TrendGranularity.MONTH, quarter.incomeTrend.granularity)
        assertEquals(listOf(1_000L, 2_000L, 3_000L), quarter.incomeTrend.points.map { it.total })

        // The switch from daily to monthly sits where it does for spending: after 62 days.
        val start = LocalDate.of(2026, 11, 1)
        for ((days, expected) in listOf(62L to TrendGranularity.DAY, 63L to TrendGranularity.MONTH)) {
            val range = DateRange(start, start.plusDays(days))
            assertEquals(expected, StatsMath.incomeTrend(emptyList(), range, repo.zone).granularity)
            assertEquals(expected, StatsMath.spendingTrend(emptyList(), range, repo.zone).granularity)
        }
    }

    @Test
    fun averagePerDayIsTotalDividedByRangeDays() = runBlocking {
        income("2026-11-03T09:00", cash, split(salary, 2_000), split(gift, 1_000))
        expense("2026-11-04T09:00", cash, split(food, 6_000))

        // November has 30 days.
        val result = statistics()
        assertEquals(100L, result.incomeSummary.perDay)
        assertEquals(200L, result.expenseSummary.perDay)
        assertEquals(3_000L, result.incomeSummary.total)

        // Both ends of a custom range count: 1 to 10 November is ten days.
        val tenDays = statistics(range = DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 11)))
        assertEquals(300L, tenDays.incomeSummary.perDay)
        assertEquals(600L, tenDays.expenseSummary.perDay)

        // One day is the whole total, and a share of a centavo is rounded to the nearest one.
        val oneDay = statistics(range = DateRange(LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 4)))
        assertEquals(3_000L, oneDay.incomeSummary.perDay)
        assertEquals(3L, StatsMath.summarize(listOf(100L), november).perDay)
        assertEquals(4L, StatsMath.summarize(listOf(110L), november).perDay)
    }

    @Test
    fun averagePerDayIsZeroWhenRangeIsEmpty() = runBlocking {
        // Nothing in the range.
        val none = statistics()
        assertEquals(0L, none.incomeSummary.perDay)
        assertEquals(0L, none.expenseSummary.perDay)
        assertEquals(0, none.incomeSummary.count)

        // A range with no days has nothing to divide by, and does not fail.
        val noDays = DateRange(LocalDate.of(2026, 11, 5), LocalDate.of(2026, 11, 5))
        assertEquals(0L, StatsMath.summarize(listOf(500L), noDays).perDay)

        // Everything hidden leaves nothing to average.
        income("2026-11-03T09:00", cash, split(salary, 3_000, hidden = true))
        assertEquals(0L, statistics().incomeSummary.perDay)
    }

    @Test
    fun largestTransactionIsMaxVisibleSplit() = runBlocking {
        income("2026-11-03T09:00", cash, split(salary, 2_000), split(gift, 9_500))
        income("2026-11-04T09:00", bank, split(salary, 4_000))
        expense("2026-11-05T09:00", cash, split(food, 700), split(bills, 3_100))
        expense("2026-11-06T09:00", bank, split(food, 2_500))

        // The biggest split, not the biggest transaction.
        val result = statistics()
        assertEquals(9_500L, result.incomeSummary.largest)
        assertEquals(3_100L, result.expenseSummary.largest)
        // With a wallet filter, only the splits in that wallet.
        assertEquals(4_000L, statistics(bank).incomeSummary.largest)
        assertEquals(2_500L, statistics(bank).expenseSummary.largest)
    }

    @Test
    fun largestTransactionIgnoresHiddenSplits() = runBlocking {
        income("2026-11-03T09:00", cash, split(salary, 9_000, hidden = true), split(gift, 1_000))
        expense("2026-11-05T09:00", cash, split(food, 8_000, hidden = true), split(bills, 600))

        val result = statistics()
        assertEquals(1_000L, result.incomeSummary.largest)
        assertEquals(600L, result.expenseSummary.largest)

        // With every split hidden there is no largest.
        val all = repo.transactions.observeRecent(10).first()
        for (details in all) {
            for (s in details.splits) {
                repo.transactions.setSplitExcludedFromStatistics(s.split.id, true).value()
            }
        }
        val hidden = statistics()
        assertEquals(0L, hidden.incomeSummary.largest)
        assertEquals(0L, hidden.expenseSummary.largest)
    }

    @Test
    fun transactionCountCountsVisibleSplits() = runBlocking {
        // A split of 4,000 hidden and 1,000 shown counts once.
        income("2026-11-03T09:00", cash, split(salary, 4_000, hidden = true), split(gift, 1_000))
        // Two visible rows of one income count twice, and a transfer counts for neither.
        income("2026-11-04T09:00", bank, split(salary, 500), split(gift, 600))
        expense("2026-11-05T09:00", cash, split(food, 100), split(bills, 200), split(food, 300, hidden = true))
        repo.save(repo.transfer(bank, cash, 2_000, date = "2026-11-06T09:00"))

        val result = statistics()
        assertEquals(3, result.incomeSummary.count)
        assertEquals(2, result.expenseSummary.count)
        assertEquals(1, statistics(range = DateRange(LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 4))).incomeSummary.count)
    }
}
