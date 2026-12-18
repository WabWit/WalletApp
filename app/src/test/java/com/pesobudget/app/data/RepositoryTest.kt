package com.pesobudget.app.data

import android.net.Uri
import com.pesobudget.app.data.entity.primaryWallet
import com.pesobudget.app.data.repository.AttachmentRef
import com.pesobudget.app.data.repository.BudgetInput
import com.pesobudget.app.data.repository.CategoryInput
import com.pesobudget.app.data.repository.TransactionInput
import com.pesobudget.app.data.repository.WalletInput
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.usecase.BudgetLevel
import com.pesobudget.app.domain.usecase.SafeToSpend
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class RepositoryTest {
    private lateinit var repo: TestRepositories

    @Before
    fun open() {
        repo = TestRepositories()
    }

    @After
    fun close() = repo.db.close()

    private suspend fun safeToSpend(): Long = SafeToSpend.calculate(
        repo.wallets.observeAll().first().summary().available,
        repo.budgets.observeStatuses().first().filter { it.budget.isActive }.map { it.progress },
    )

    @Test
    fun transferFeeFollowsThePayerAndEditingSwitchesIt() = runBlocking {
        val a = repo.wallet("A", 100_000)
        val b = repo.wallet("B", 50_000)
        val id = repo.save(repo.transfer(a, b, 10_000, fee = 1_500))
        assertEquals(88_500, repo.balance(a))
        assertEquals(60_000, repo.balance(b))

        repo.save(repo.transfer(a, b, 10_000, fee = 1_500, payer = FeePayer.DESTINATION), id)
        assertEquals(90_000, repo.balance(a))
        assertEquals(58_500, repo.balance(b))
    }

    @Test
    fun savingsIsOutsideAvailableButInsideNetWorth() = runBlocking {
        val bank = repo.wallet("Bank", 100_000, WalletType.BANK)
        val savings = repo.wallet("Ipon", 5_000, WalletType.SAVINGS)
        repo.save(repo.transfer(bank, savings, 20_000, fee = 100))
        val summary = repo.wallets.observeAll().first().summary()
        assertEquals(79_900, summary.available)
        assertEquals(25_000, summary.savings)
        assertEquals(104_900, summary.netWorth)

        val food = repo.category("Food")
        repo.save(repo.draft(savings, food, 1_000))
        assertEquals(24_000, repo.balance(savings))
    }

    @Test
    fun editingAmountOrDateUpdatesBalanceBudgetAndSafeToSpend() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        repo.budgets.save(
            BudgetInput(
                categoryId = food, amount = 100_000, periodType = PeriodType.MONTHLY,
                startDate = LocalDate.parse("2026-01-01"),
            ),
        ).value()
        val id = repo.save(repo.draft(cash, food, 10_000))
        suspend fun status() = repo.budgets.observeStatuses().first().single()
        assertEquals(10_000, status().progress.spent)
        assertEquals(90_000, repo.balance(cash))
        assertEquals(0, safeToSpend())

        repo.save(repo.draft(cash, food, 80_000), id)
        assertEquals(BudgetLevel.WARNING, status().progress.level)
        assertEquals(20_000, repo.balance(cash))
        assertEquals(0, safeToSpend())

        repo.save(repo.draft(cash, food, 80_000, date = "2026-10-31T23:59"), id)
        assertEquals(0, status().progress.spent)
        assertEquals(-80_000, safeToSpend())

        repo.transactions.delete(id).value()
        assertEquals(100_000, repo.balance(cash))
        repo.budgets.delete(status().budget.id)
        assertEquals(100_000, safeToSpend())
    }

    @Test
    fun splitMismatchWritesNothing() = runBlocking {
        val cash = repo.wallet("Cash")
        val food = repo.category("Food")
        val draft = repo.draft(cash, food, 1_000).copy(
            splits = listOf(SplitDraft(food, 400), SplitDraft(food, 599)),
        )
        val error = repo.transactions.save(TransactionInput(draft = draft)).error()
        assertTrue(error is AppError.Validation)
        assertEquals(0, repo.transactions.observeCount().first())
    }

    @Test
    fun tagsAndCategoriesMustFitTheSplit() = runBlocking {
        val cash = repo.wallet("Cash")
        val food = repo.category("Food")
        val travel = repo.category("Travel")
        val salary = repo.category("Salary", CategoryType.INCOME)
        val trip = repo.categories.addTag(travel, "trip").value()

        repo.transactions.save(
            TransactionInput(draft = repo.draft(cash, food, 5, tagIds = setOf(trip))),
        ).error()
        repo.transactions.save(TransactionInput(draft = repo.draft(cash, salary, 5))).error()
        assertEquals(0, repo.transactions.observeCount().first())

        repo.save(repo.draft(cash, travel, 5, tagIds = setOf(trip)))
        repo.save(repo.draft(cash, salary, 7, type = TransactionType.INCOME))
        assertEquals(2, repo.balance(cash))
    }

    @Test
    fun archivingNeedsZeroAndArchivedBalancesCannotChange() = runBlocking {
        val a = repo.wallet("A", 500)
        val b = repo.wallet("B")
        assertEquals(AppError.BalanceNotZero(500), repo.wallets.archive(a).error())

        val id = repo.save(repo.transfer(a, b, 500))
        repo.wallets.archive(a).value()

        assertTrue(repo.transactions.delete(id).error() is AppError.ArchivedWallet)
        assertTrue(
            repo.transactions.save(TransactionInput(id, repo.transfer(a, b, 400))).error()
                is AppError.ArchivedWallet,
        )
        assertTrue(
            repo.wallets.update(a, WalletInput("A", WalletType.CASH, 1, 0, "wallet")).error()
                is AppError.ArchivedWallet,
        )
        // Changes that leave the archived balance alone are fine.
        repo.save(repo.transfer(a, b, 500, date = "2026-11-01T08:00"), id)

        val summary = repo.wallets.observeAll().first().summary()
        assertEquals(500, summary.netWorth)
        assertEquals("A", repo.transactions.get(id)!!.primaryWallet.name)
    }

    @Test
    fun deleteCanBeUndoneWithSplitsTagsAndReceipts() = runBlocking {
        val cash = repo.wallet("Cash", 1_000)
        val food = repo.category("Food")
        val tag = repo.categories.addTag(food, "work").value()
        val file = File(repo.context.filesDir, "receipts/a.jpg").apply {
            parentFile!!.mkdirs()
            writeText("image")
        }
        val id = repo.transactions.save(
            TransactionInput(
                draft = repo.draft(cash, food, 100, tagIds = setOf(tag)),
                attachments = listOf(AttachmentRef(0, "receipts/a.jpg", "image/jpeg")),
            ),
        ).value()
        val before = repo.transactions.get(id)!!

        val deleted = repo.transactions.delete(id).value()
        assertEquals(1_000, repo.balance(cash))
        assertTrue(file.exists())

        repo.transactions.restore(deleted).value()
        assertEquals(before, repo.transactions.get(id))
        assertEquals(900, repo.balance(cash))

        repo.transactions.purgeFiles(repo.transactions.delete(id).value())
        assertTrue(!file.exists())
    }

    @Test
    fun removingAReceiptWhileEditingDeletesItsFile() = runBlocking {
        val cash = repo.wallet("Cash")
        val food = repo.category("Food")
        val file = File(repo.context.filesDir, "receipts/b.jpg").apply {
            parentFile!!.mkdirs()
            writeText("image")
        }
        val id = repo.transactions.save(
            TransactionInput(
                draft = repo.draft(cash, food, 1),
                attachments = listOf(AttachmentRef(0, "receipts/b.jpg", "image/jpeg")),
            ),
        ).value()
        repo.save(repo.draft(cash, food, 1), id)
        assertTrue(!file.exists())
        assertTrue(repo.transactions.get(id)!!.attachments.isEmpty())
    }

    @Test(expected = java.io.IOException::class)
    fun importingAMissingImageFails() {
        runBlocking { repo.store.importFrom(Uri.parse("file:///does/not/exist.jpg")) }
    }

    @Test
    fun secondBudgetOnACategoryIsReported() = runBlocking {
        val food = repo.category("Food")
        val input = BudgetInput(
            categoryId = food, amount = 10, periodType = PeriodType.WEEKLY,
            startDate = LocalDate.parse("2026-11-01"),
        )
        val id = repo.budgets.save(input).value()
        assertEquals(AppError.DuplicateBudget(id), repo.budgets.save(input).error())
        repo.budgets.save(input.copy(id = id, amount = 20)).value()
        assertEquals(20, repo.budgets.get(id)!!.amount)

        val salary = repo.category("Salary", CategoryType.INCOME)
        repo.budgets.save(input.copy(categoryId = salary)).error()
        Unit
    }

    @Test
    fun usedCategoriesCanOnlyBeArchived() = runBlocking {
        val cash = repo.wallet("Cash")
        val food = repo.category("Food")
        val unused = repo.category("Unused")
        repo.save(repo.draft(cash, food, 1))
        assertEquals(AppError.CategoryInUse, repo.categories.delete(food).error())
        repo.categories.delete(unused).value()
        repo.categories.addTag(food, "a|b").error()
        Unit
    }

    @Test
    fun onboardingIsAllOrNothing() = runBlocking {
        val wallet = WalletInput("Cash", WalletType.CASH, 100, 0, "wallet")
        val good = CategoryInput("Food", CategoryType.EXPENSE, "category", 0)
        repo.setup.create(wallet, listOf(good, good.copy(name = " "))).error()
        assertTrue(repo.db.backupDao().wallets().isEmpty())
        assertTrue(repo.db.backupDao().categories().isEmpty())

        repo.setup.create(wallet, listOf(good)).value()
        repo.setup.create(null, listOf(good)).value()
        assertEquals(1, repo.db.backupDao().categories().size)
        assertEquals(1, repo.db.backupDao().wallets().size)
    }
}
