package com.pesobudget.app.data

import com.pesobudget.app.data.repository.BudgetInput
import com.pesobudget.app.data.repository.ImportMode
import com.pesobudget.app.data.repository.TransactionInput
import com.pesobudget.app.data.repository.WalletInput
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.usecase.SafeToSpend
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
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate

/** Debt wallets through the real repositories and database. Amounts are centavos. */
@RunWith(RobolectricTestRunner::class)
class DebtWalletTest {
    private lateinit var repo: TestRepositories

    @Before
    fun open() {
        repo = TestRepositories()
    }

    @After
    fun close() = repo.db.close()

    private suspend fun summary(of: TestRepositories = repo) =
        of.wallets.observeAll().first().summary()

    private suspend fun budgetProgress() =
        repo.budgets.observeStatuses().first().filter { it.budget.isActive }.map { it.progress }

    private suspend fun safeToSpend(): Long =
        SafeToSpend.calculate(summary().available, budgetProgress())

    private suspend fun cash(balance: Long = 0) = repo.wallet("Cash", balance)

    private suspend fun debt(balance: Long = -300_000) =
        repo.wallet("Card", balance, WalletType.DEBT)

    @Test
    fun aNewDebtWalletShowsAsDebtWithoutTouchingAvailableOrSavings() = runBlocking {
        cash(100_000)
        repo.wallet("Ipon", 50_000, WalletType.SAVINGS)
        val before = summary()

        val card = debt()

        val after = summary()
        assertEquals(100_000, before.available)
        assertEquals(100_000, after.available)
        assertEquals(50_000, after.savings)
        assertEquals(300_000, after.totalDebt)
        assertEquals(before.netWorth - 300_000, after.netWorth)
        assertEquals(-300_000, repo.balance(card))
        assertEquals(100_000, safeToSpend())
        // Stored by name, so the position of DEBT in the enum does not matter.
        repo.db.openHelper.readableDatabase
            .query("SELECT type FROM wallets WHERE id = $card")
            .use {
                assertTrue(it.moveToFirst())
                assertEquals("DEBT", it.getString(0))
            }
    }

    @Test
    fun borrowingPutsMoneyInCashAndLeavesNetWorthAlone() = runBlocking {
        val cash = cash()
        val card = debt()

        repo.save(repo.transfer(card, cash, 300_000))

        assertEquals(300_000, repo.balance(cash))
        assertEquals(-600_000, repo.balance(card))
        assertEquals(300_000, summary().available)
        assertEquals(600_000, summary().totalDebt)
        assertEquals(-300_000, summary().netWorth)
    }

    @Test
    fun repayingReducesDebtAndCashByTheAmount() = runBlocking {
        val cash = cash(500_000)
        val card = debt()

        repo.save(repo.transfer(cash, card, 100_000))

        assertEquals(400_000, repo.balance(cash))
        assertEquals(-200_000, repo.balance(card))
        assertEquals(200_000, summary().totalDebt)
        assertEquals(200_000, summary().netWorth)
    }

    @Test
    fun theFeePayerWorksAsOnAnyTransfer() = runBlocking {
        val cash = cash(500_000)
        val card = debt()
        val id = repo.save(repo.transfer(cash, card, 100_000, fee = 1_500))
        assertEquals(398_500, repo.balance(cash))
        assertEquals(-200_000, repo.balance(card))

        repo.save(
            repo.transfer(cash, card, 100_000, fee = 1_500, payer = FeePayer.DESTINATION),
            id,
        )
        assertEquals(400_000, repo.balance(cash))
        assertEquals(-201_500, repo.balance(card))
        assertEquals(198_500, summary().netWorth)
    }

    @Test
    fun overpayingShowsNoDebt() = runBlocking {
        val cash = cash(500_000)
        val card = debt()

        repo.save(repo.transfer(cash, card, 350_000))

        assertEquals(50_000, repo.balance(card))
        assertEquals(0, summary().totalDebt)
        assertEquals(150_000, summary().available)
        assertEquals(200_000, summary().netWorth)
    }

    @Test
    fun anExpenseFromDebtAddsDebtAndUsesTheCategoryBudget() = runBlocking {
        cash(100_000)
        val card = debt()
        val food = repo.category("Food")
        repo.budgets.save(
            BudgetInput(
                categoryId = food, amount = 100_000, periodType = PeriodType.MONTHLY,
                startDate = LocalDate.parse("2026-01-01"),
            ),
        ).value()
        assertEquals(0, safeToSpend())

        repo.save(repo.draft(card, food, 40_000))

        assertEquals(-340_000, repo.balance(card))
        assertEquals(340_000, summary().totalDebt)
        assertEquals(100_000, summary().available)
        assertEquals(-240_000, summary().netWorth)
        assertEquals(40_000, budgetProgress().single().spent)
        // Less of the budget is left to reserve out of the same available money.
        assertEquals(40_000, safeToSpend())
    }

    @Test
    fun incomeIntoADebtWalletIsRefused() = runBlocking {
        val cash = cash()
        val card = debt()
        val salary = repo.category("Salary", CategoryType.INCOME)
        val income = repo.draft(card, salary, 1_000, type = TransactionType.INCOME)

        val error = repo.transactions.save(TransactionInput(draft = income)).error()

        assertTrue(error.message, error.message.startsWith("Income can’t go into a debt wallet"))
        assertEquals(0, repo.transactions.observeCount().first())
        assertEquals(-300_000, repo.balance(card))

        // Nor can saved income be moved into one.
        val id = repo.save(income.copy(walletId = cash))
        repo.transactions.save(TransactionInput(id, income)).error()
        assertEquals(1_000, repo.balance(cash))
    }

    @Test
    fun incomeSavedBeforeAWalletBecameDebtCanStillBeEdited() = runBlocking {
        val wallet = cash()
        val salary = repo.category("Salary", CategoryType.INCOME)
        val income = repo.draft(wallet, salary, 1_000, type = TransactionType.INCOME)
        val id = repo.save(income)
        repo.wallets.update(
            wallet,
            WalletInput("Cash", WalletType.DEBT, 0, 0xFF00AA00, "debt"),
        ).value()

        repo.save(repo.draft(wallet, salary, 2_000, type = TransactionType.INCOME), id)

        assertEquals(2_000, repo.balance(wallet))
        repo.transactions.save(TransactionInput(draft = income)).error()
        Unit
    }

    @Test
    fun aDebtWalletIsArchivedOnlyAtExactlyZero() = runBlocking {
        val cash = cash(500_000)
        val card = debt()
        suspend fun refusedAt(balance: Long) {
            assertEquals(AppError.BalanceNotZero(balance), repo.wallets.archive(card).error())
        }
        refusedAt(-300_000)

        val id = repo.save(repo.transfer(cash, card, 300_001))
        refusedAt(1)

        repo.save(repo.transfer(cash, card, 300_000), id)
        repo.wallets.archive(card).value()
        assertFalse(summary().hasDebtWallet)
        assertEquals(200_000, summary().netWorth)
    }

    @Test
    fun debtWalletsSurviveABackupAndRestore() = runBlocking {
        val cash = cash(500_000)
        val card = debt()
        val food = repo.category("Food")
        repo.save(repo.draft(card, food, 40_000))
        repo.save(repo.transfer(cash, card, 100_000, fee = 150))
        val balances = repo.balancesByName()
        val before = summary()
        val bytes = ByteArrayOutputStream().also { repo.backups.write(it) }.toByteArray()

        val other = TestRepositories()
        try {
            val prepared = other.backups.prepare(ByteArrayInputStream(bytes)).value()
            other.backups.restore(prepared).value()

            assertEquals(balances, other.balancesByName())
            assertEquals(before, summary(other))
            assertEquals(
                WalletType.DEBT,
                other.wallets.getAll().single { it.wallet.name == "Card" }.wallet.type,
            )
        } finally {
            other.db.close()
        }
    }

    @Test
    fun csvExportOfDebtActivityImportsBackWithTheSameBalances() = runBlocking {
        val cash = cash(500_000)
        val card = debt()
        val food = repo.category("Food")
        repo.save(repo.draft(card, food, 40_000))
        repo.save(repo.transfer(card, cash, 25_000, fee = 150))
        val balances = repo.balancesByName()
        val csv = ByteArrayOutputStream().also { repo.csv.export(it) }.toByteArray()

        val preview = repo.csv.preview(ByteArrayInputStream(csv))
        repo.csv.import(preview.parsed.transactions, ImportMode.REPLACE)

        assertEquals(balances, repo.balancesByName())
        assertEquals(365_150, summary().totalDebt)
    }
}
