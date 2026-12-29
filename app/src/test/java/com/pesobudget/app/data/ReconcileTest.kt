package com.pesobudget.app.data

import com.pesobudget.app.data.repository.Reconciled
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.period.DateRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** Reconciling a wallet records the gap to the real balance as a transaction Statistics skip. */
@RunWith(RobolectricTestRunner::class)
class ReconcileTest {
    private lateinit var repo: TestRepositories

    private val november = DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1))

    @Before
    fun open() {
        repo = TestRepositories()
    }

    @After
    fun close() = repo.db.close()

    private suspend fun adjusted(walletId: Long, actual: Long): Reconciled.Adjusted =
        repo.reconciliation.reconcile(walletId, actual).value() as Reconciled.Adjusted

    private suspend fun details(id: Long) = repo.db.transactionDao().getDetails(id)!!

    private suspend fun adjustmentCategories() = repo.db.categoryDao().let {
        listOfNotNull(
            it.findByName(CategoryType.EXPENSE, "Adjustment"),
            it.findByName(CategoryType.INCOME, "Adjustment"),
        )
    }

    @Test
    fun positiveDeltaCreatesIncomeAdjustmentHiddenFromStats() = runBlocking {
        val wallet = repo.wallet("Cash", initial = 1_200_000)

        val done = adjusted(wallet, 1_243_200)

        assertEquals(43_200L, done.delta)
        val saved = details(done.transactionId)
        assertEquals(TransactionType.INCOME, saved.transaction.type)
        assertEquals(43_200L, saved.splits.single().split.amount)
        val category = saved.splits.single().category
        assertEquals("Adjustment", category.name)
        assertEquals(CategoryType.INCOME, category.type)
        assertTrue(saved.splits.single().split.excludedFromStatistics)
        assertEquals(1_243_200L, repo.balance(wallet))
    }

    @Test
    fun negativeDeltaCreatesExpenseAdjustmentHiddenFromStats() = runBlocking {
        val wallet = repo.wallet("Cash", initial = 1_200_000)

        val done = adjusted(wallet, 1_150_050)

        assertEquals(-49_950L, done.delta)
        val saved = details(done.transactionId)
        assertEquals(TransactionType.EXPENSE, saved.transaction.type)
        assertEquals(49_950L, saved.splits.single().split.amount)
        assertEquals(CategoryType.EXPENSE, saved.splits.single().category.type)
        assertEquals("Adjustment", saved.splits.single().category.name)
        assertTrue(saved.splits.single().split.excludedFromStatistics)
        assertEquals(1_150_050L, repo.balance(wallet))
    }

    @Test
    fun noteNamesTheWalletAndCountsTheWalletOnTheTransaction() = runBlocking {
        val wallet = repo.wallet("Savings pot", initial = 500)
        val saved = details(adjusted(wallet, 900).transactionId)
        assertEquals("Reconciliation: Savings pot", saved.transaction.note)
        // Expenses and income keep their wallet on the split, as every transaction does.
        assertNull(saved.transaction.walletId)
        assertEquals(wallet, saved.splits.single().split.walletId)
    }

    @Test
    fun zeroDeltaIsNoOp() = runBlocking {
        val wallet = repo.wallet("Cash", initial = 1_200_000)

        val result = repo.reconciliation.reconcile(wallet, 1_200_000).value()

        assertEquals(Reconciled.AlreadyMatches, result)
        assertEquals(0, repo.transactions.observeCount().first())
        // Not even the categories are made.
        assertTrue(adjustmentCategories().isEmpty())
        assertEquals(1_200_000L, repo.balance(wallet))
    }

    @Test
    fun autoCreatesAdjustmentCategoriesOnFirstUse() = runBlocking {
        val wallet = repo.wallet("Cash", initial = 1_000)
        assertTrue(adjustmentCategories().isEmpty())

        adjusted(wallet, 2_000)
        assertEquals(listOf(CategoryType.INCOME), adjustmentCategories().map { it.type })

        adjusted(wallet, 500)
        val both = adjustmentCategories()
        assertEquals(setOf(CategoryType.EXPENSE, CategoryType.INCOME), both.map { it.type }.toSet())
        assertTrue(both.none { it.isArchived })

        // A second use finds them instead of making more.
        val before = repo.categories.observeAll().first().size
        adjusted(wallet, 9_000)
        adjusted(wallet, 100)
        assertEquals(before, repo.categories.observeAll().first().size)
    }

    @Test
    fun anArchivedAdjustmentCategoryIsBroughtBack() = runBlocking {
        val wallet = repo.wallet("Cash", initial = 1_000)
        val id = repo.category("Adjustment", CategoryType.INCOME)
        repo.categories.setArchived(id, true)

        val saved = details(adjusted(wallet, 5_000).transactionId)

        assertEquals(id, saved.splits.single().category.id)
        assertFalse(repo.categories.get(id)!!.isArchived)
    }

    @Test
    fun adjustmentTransactionIsHiddenFromStatisticsAggregations() = runBlocking {
        val wallet = repo.wallet("Cash", initial = 1_000_000)
        val food = repo.category("Food")
        repo.save(repo.draft(wallet, food, 20_000))
        adjusted(wallet, 1_000_000)
        adjusted(wallet, 700_000)
        adjusted(wallet, 990_000)

        val stats = StatsRepository(repo.db).observe(november, repo.zone, null as Long?).first()

        // Only the 200.00 of food shows; the reconciling income and expense are not counted.
        assertEquals(20_000L, stats.totals.expense)
        assertEquals(0L, stats.totals.income)
        assertEquals(listOf("Food"), stats.categories.map { it.name })
    }

    @Test
    fun budgetsAndBalancesStillCountTheAdjustment() = runBlocking {
        val wallet = repo.wallet("Cash", initial = 100_000)
        adjusted(wallet, 60_000)
        adjusted(wallet, 80_000)
        assertEquals(80_000L, repo.balance(wallet))
        assertEquals(2, repo.transactions.observeCount().first())
    }

    @Test
    fun adjustmentDateIsToday() = runBlocking {
        val wallet = repo.wallet("Cash", initial = 100_000)
        val saved = details(adjusted(wallet, 1).transactionId)
        assertEquals(repo.time.nowMillis(), saved.transaction.dateTime)
        assertEquals(
            repo.time.today().date,
            java.time.Instant.ofEpochMilli(saved.transaction.dateTime).atZone(repo.zone).toLocalDate(),
        )
    }

    @Test
    fun debtWalletCanBeReconciledTowardMoreOwed() = runBlocking {
        val wallet = repo.wallet("Loan", initial = -50_000, type = WalletType.DEBT)
        // Owing more is an expense on a debt wallet.
        val done = adjusted(wallet, -80_000)
        assertEquals(-30_000L, done.delta)
        assertEquals(-80_000L, repo.balance(wallet))
    }

    @Test
    fun unknownWalletFails() = runBlocking {
        val result = repo.reconciliation.reconcile(999, 100)
        assertTrue(result is Outcome.Failure)
        assertNotNull((result as Outcome.Failure).error.message)
    }
}
