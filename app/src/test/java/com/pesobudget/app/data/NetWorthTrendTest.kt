package com.pesobudget.app.data

import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.WalletBalance
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.usecase.NetWorthTrend
import com.pesobudget.app.domain.usecase.TrendGranularity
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

/** Net worth at the end of each day or month, replayed from the ledger with a date cutoff. */
@RunWith(RobolectricTestRunner::class)
class NetWorthTrendTest {
    private lateinit var repo: TestRepositories
    private lateinit var stats: StatsRepository

    // "Now" in tests is 28 Nov 2026, 12:00 in Manila.
    private val november = DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1))

    @Before
    fun open() {
        repo = TestRepositories()
        stats = StatsRepository(repo.db)
    }

    @After
    fun close() = repo.db.close()

    private suspend fun trend(range: DateRange = november): NetWorthTrend =
        stats.observeNetWorth(range, repo.zone, repo.time.nowMillis()).first()

    private fun NetWorthTrend.byDay() = trend.points.associate { it.start to it.total }

    private fun day(d: Int) = LocalDate.of(2026, 11, d)

    @Test
    fun currentNetWorthMatchesFinalBucketValue() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 500_000, WalletType.BANK)
        val ipon = repo.wallet("Ipon", 20_000, WalletType.SAVINGS)
        repo.wallet("Loan", -50_000, WalletType.DEBT)
        val salary = repo.category("Salary", CategoryType.INCOME)
        val food = repo.category("Food")
        repo.save(repo.draft(cash, salary, 30_000, TransactionType.INCOME, "2026-11-03T09:00"))
        repo.save(repo.draft(bank, food, 4_321, date = "2026-11-10T09:00"))
        repo.save(repo.transfer(cash, ipon, 10_000, fee = 150, date = "2026-11-12T09:00"))
        repo.save(repo.transfer(bank, cash, 7_000, fee = 70, payer = FeePayer.DESTINATION, date = "2026-11-28T08:00"))
        // Dated after today: still part of the balances, so of today's net worth.
        repo.save(repo.draft(cash, food, 999, date = "2026-12-05T09:00"))

        val result = trend()

        val current = repo.wallets.getAll().summary().netWorth
        assertEquals(current, result.last)
        // The last bucket is today: nothing after it is plotted.
        assertEquals(day(28), result.trend.points.last().start)
        assertEquals(28, result.trend.points.size)
    }

    @Test
    fun replayRespectsTransactionDates() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val salary = repo.category("Salary", CategoryType.INCOME)
        repo.save(repo.draft(cash, salary, 10_000, TransactionType.INCOME, "2026-11-03T09:00"))

        val byDay = trend(DateRange(day(1), day(8))).byDay()

        assertEquals(100_000L, byDay[day(1)])
        assertEquals(100_000L, byDay[day(2)])
        // Dated on the 3rd: it counts from the end of the 3rd, and for every day after it.
        assertEquals(110_000L, byDay[day(3)])
        assertEquals(110_000L, byDay[day(4)])
        assertEquals(110_000L, byDay[day(7)])
        assertEquals(7, byDay.size)
    }

    @Test
    fun earlierHistoryCountsFromTheFirstBucket() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        repo.save(repo.draft(cash, food, 25_000, date = "2026-09-15T09:00"))

        // The range starts after the spending, which is already in the very first point.
        assertEquals(75_000L, trend(DateRange(day(1), day(4))).byDay()[day(1)])
    }

    @Test
    fun respectsFeePayerForTransfers() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 200_000, WalletType.BANK)
        // The source pays the 150 fee on the 5th; the destination pays 100 on the 10th.
        repo.save(repo.transfer(cash, bank, 20_000, fee = 150, date = "2026-11-05T09:00"))
        repo.save(repo.transfer(cash, bank, 10_000, fee = 100, payer = FeePayer.DESTINATION, date = "2026-11-10T09:00"))

        val byDay = trend().byDay()

        // Moving money loses only the fee, on the day of the transfer, whoever pays it.
        assertEquals(300_000L, byDay[day(4)])
        assertEquals(300_000L - 150, byDay[day(5)])
        assertEquals(300_000L - 150, byDay[day(9)])
        assertEquals(300_000L - 150 - 100, byDay[day(10)])

        // Who pays decides which wallet is short.
        val ledger = stats.observeLedger().first()
        fun at(id: Long, d: Int) = WalletBalance.deriveAt(
            id, ledger.wallets.first { it.walletId == id }.initialBalance, ledger.entries,
            repo.at("2026-11-%02dT23:59".format(d)),
        )
        assertEquals(100_000L - 20_150, at(cash, 5))
        assertEquals(200_000L + 20_000, at(bank, 5))
        assertEquals(100_000L - 20_150 - 10_000, at(cash, 10))
        assertEquals(200_000L + 20_000 + 10_000 - 100, at(bank, 10))
    }

    @Test
    fun archivedWalletContributesZeroAfterArchive() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val old = repo.wallet("Old", 5_000)
        // The old wallet is emptied into Cash on the 4th, and then archived.
        repo.save(repo.transfer(old, cash, 5_000, date = "2026-11-04T09:00"))
        repo.wallets.archive(old).value()

        val result = trend()
        val byDay = result.byDay()

        // Moving all of it loses nothing, and archiving is not a change of net worth.
        assertEquals(105_000L, byDay[day(3)])
        assertEquals(105_000L, byDay[day(4)])
        assertEquals(105_000L, byDay[day(20)])
        // The archived wallet is in the ledger, at zero from the transfer on.
        val ledger = stats.observeLedger().first()
        assertTrue(ledger.wallets.any { it.walletId == old })
        assertEquals(5_000L, WalletBalance.deriveAt(old, 5_000, ledger.entries, repo.at("2026-11-04T08:00")))
        assertEquals(0L, WalletBalance.deriveAt(old, 5_000, ledger.entries, repo.at("2026-11-04T10:00")))
        assertEquals(repo.wallets.getAll().summary().netWorth, result.last)
    }

    @Test
    fun monthlyBucketingForLongRanges() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val salary = repo.category("Salary", CategoryType.INCOME)
        repo.save(repo.draft(cash, salary, 10_000, TransactionType.INCOME, "2026-03-15T09:00"))
        val year = DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1))

        val result = trend(year)

        assertEquals(TrendGranularity.MONTH, result.trend.granularity)
        // January to November: December starts after today.
        val byMonth = result.byDay()
        assertEquals((1..11).map { LocalDate.of(2026, it, 1) }, byMonth.keys.toList())
        assertEquals(100_000L, byMonth[LocalDate.of(2026, 2, 1)])
        // Dated mid-March: it is in March's end-of-month value and every month after.
        assertEquals(110_000L, byMonth[LocalDate.of(2026, 3, 1)])
        assertEquals(110_000L, byMonth[LocalDate.of(2026, 11, 1)])
        assertEquals(repo.wallets.getAll().summary().netWorth, result.last)

        // A short range stays daily.
        assertEquals(TrendGranularity.DAY, trend().trend.granularity)
    }

    @Test
    fun emptyStateWhenNoDataInRange() = runBlocking {
        // No wallets at all.
        assertTrue(trend().isEmpty)

        // Wallets with nothing in them and no transaction.
        repo.wallet("Cash")
        assertTrue(trend().isEmpty)

        // A range that has not begun: no point is plotted for it.
        val future = DateRange(LocalDate.of(2027, 2, 1), LocalDate.of(2027, 3, 1))
        assertTrue(trend(future).trend.points.isEmpty())
        assertTrue(trend(future).isEmpty)

        // Money that is simply there is data, even with nothing happening.
        repo.wallet("Bank", 50_000)
        assertFalse(trend().isEmpty)
        assertEquals(50_000L, trend().last)
    }

    @Test
    fun dateCutoffOnDeriveMatchesFullDeriveAtNow() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 500_000, WalletType.BANK)
        val salary = repo.category("Salary", CategoryType.INCOME)
        val food = repo.category("Food")
        repo.save(repo.draft(cash, salary, 30_000, TransactionType.INCOME, "2026-11-03T09:00"))
        repo.save(repo.draft(bank, food, 4_321, date = "2026-11-10T09:00"))
        repo.save(repo.transfer(cash, bank, 10_000, fee = 150, date = "2026-11-12T09:00"))
        repo.save(repo.transfer(bank, cash, 7_000, fee = 70, payer = FeePayer.DESTINATION, date = "2026-11-20T09:00"))
        val ledger = stats.observeLedger().first()

        for (id in listOf(cash, bank)) {
            val initial = ledger.wallets.first { it.walletId == id }.initialBalance
            val sql = repo.balance(id)
            assertEquals(sql, WalletBalance.deriveAt(id, initial, ledger.entries, Long.MAX_VALUE))
            assertEquals(sql, WalletBalance.deriveAt(id, initial, ledger.entries, repo.time.nowMillis()))
            // Before anything happened, it is the opening balance.
            assertEquals(initial, WalletBalance.deriveAt(id, initial, ledger.entries, repo.at("2026-01-01T00:00")))
        }
        // An entry at exactly the cutoff is not yet in.
        val atSalary = repo.at("2026-11-03T09:00")
        assertEquals(100_000L, WalletBalance.deriveAt(cash, 100_000, ledger.entries, atSalary))
        assertEquals(130_000L, WalletBalance.deriveAt(cash, 100_000, ledger.entries, atSalary + 1))
    }
}
