package com.pesobudget.app.data

import android.database.sqlite.SQLiteConstraintException
import com.pesobudget.app.data.TestData.category
import com.pesobudget.app.data.TestData.ledgerEntries
import com.pesobudget.app.data.TestData.rawTransaction
import com.pesobudget.app.data.TestData.wallet
import com.pesobudget.app.data.dao.PeriodTotals
import com.pesobudget.app.data.dao.StatsQuery
import com.pesobudget.app.domain.model.EffectiveRange
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.data.dao.derivedBalance
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.AttachmentEntity
import com.pesobudget.app.data.entity.BudgetEntity
import com.pesobudget.app.data.entity.SplitTagCrossRef
import com.pesobudget.app.data.entity.TagEntity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.model.TransactionType.EXPENSE
import com.pesobudget.app.domain.model.TransactionType.INCOME
import com.pesobudget.app.domain.model.TransactionType.TRANSFER
import com.pesobudget.app.domain.money.WalletBalance
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
class DatabaseTest {
    private lateinit var db: AppDatabase

    @Before
    fun open() {
        db = TestData.database()
    }

    @After
    fun close() = db.close()

    private suspend fun balances(): Map<Long, Long> =
        db.walletDao().getWithTotals().associate { it.wallet.id to it.derivedBalance() }

    @Test
    fun newDatabaseIsEmpty() = runBlocking {
        val backup = db.backupDao()
        assertTrue(backup.wallets().isEmpty())
        assertTrue(backup.categories().isEmpty())
        assertTrue(backup.transactions().isEmpty())
        assertTrue(backup.budgets().isEmpty())
        assertTrue(backup.tags().isEmpty())
    }

    @Test
    fun sqlBalancesApplyBothFeePayers() = runBlocking {
        val a = db.wallet("A", 100_000)
        val b = db.wallet("B", 50_000)
        db.rawTransaction(TRANSFER, a, 10_000, toWalletId = b, fee = 1_500, payer = FeePayer.SOURCE)
        assertEquals(mapOf(a to 88_500L, b to 60_000L), balances())

        db.transactionDao().deleteAll()
        db.rawTransaction(
            TRANSFER, a, 10_000, toWalletId = b, fee = 1_500, payer = FeePayer.DESTINATION,
        )
        assertEquals(mapOf(a to 90_000L, b to 58_500L), balances())
    }

    @Test
    fun sqlBalancesMatchThePureFunctionOnRandomHistories() = runBlocking {
        val random = Random(42)
        val wallets = (0 until 5).map { db.wallet("W$it", random.nextLong(-5_000, 100_000)) }
        repeat(600) {
            val type = listOf(INCOME, EXPENSE, TRANSFER).random(random)
            val from = wallets.random(random)
            db.rawTransaction(
                type,
                from,
                random.nextLong(1, 50_000),
                toWalletId = if (type == TRANSFER) (wallets - from).random(random) else null,
                fee = if (type == TRANSFER) random.nextLong(0, 900) else 0,
                payer = FeePayer.entries.random(random),
            )
        }
        val entries = db.ledgerEntries()
        for (row in db.walletDao().getWithTotals()) {
            assertEquals(
                WalletBalance.of(row.wallet.id, row.wallet.initialBalance, entries),
                row.derivedBalance(),
            )
        }
    }

    @Test
    fun spentCountsOnlyExpenseSplitsOfTheCategoryInsideThePeriod() = runBlocking {
        val a = db.wallet("A")
        val b = db.wallet("B")
        val food = db.category("Food")
        val other = db.category("Other")
        db.rawTransaction(EXPENSE, a, 1, dateTime = 99, categoryId = food)
        db.rawTransaction(EXPENSE, a, 20, dateTime = 100, categoryId = food)
        db.rawTransaction(EXPENSE, a, 300, dateTime = 199, categoryId = food)
        db.rawTransaction(EXPENSE, a, 4_000, dateTime = 200, categoryId = food)
        db.rawTransaction(EXPENSE, a, 50_000, dateTime = 150, categoryId = other)
        db.rawTransaction(INCOME, a, 600_000, dateTime = 150, categoryId = food)
        db.rawTransaction(TRANSFER, a, 7_000_000, toWalletId = b, fee = 9, dateTime = 150)
        assertEquals(320L, db.budgetDao().observeSpent(food, 100, 200).first())
    }

    @Test
    fun statsAssignFeesToThePayingWallet() = runBlocking {
        val a = db.wallet("A")
        val b = db.wallet("B")
        // Income and expenses are added up from their splits, so these need one each.
        val any = db.category("Any")
        db.rawTransaction(TRANSFER, a, 100, toWalletId = b, fee = 3, payer = FeePayer.SOURCE)
        db.rawTransaction(TRANSFER, a, 100, toWalletId = b, fee = 40, payer = FeePayer.DESTINATION)
        db.rawTransaction(INCOME, a, 1_000, categoryId = any)
        db.rawTransaction(EXPENSE, b, 250, categoryId = any)
        val stats = db.statsDao()
        assertEquals(PeriodTotals(1_000, 250, 43), stats.observeTotals(StatsQuery.totals(TransactionFilter(), EffectiveRange(0, 1))).first())
        assertEquals(PeriodTotals(1_000, 0, 3), stats.observeTotals(StatsQuery.totals(TransactionFilter().withWallet(a), EffectiveRange(0, 1))).first())
        assertEquals(PeriodTotals(0, 250, 40), stats.observeTotals(StatsQuery.totals(TransactionFilter().withWallet(b), EffectiveRange(0, 1))).first())
        assertEquals(PeriodTotals(0, 0, 0), stats.observeTotals(StatsQuery.totals(TransactionFilter(), EffectiveRange(5, 6))).first())
    }

    @Test
    fun usedCategoryCannotBeDeleted() {
        runBlocking {
            val a = db.wallet("A")
            val food = db.category("Food")
            db.rawTransaction(EXPENSE, a, 1, categoryId = food)
            assertEquals(1, db.categoryDao().splitCount(food))
            assertThrows(SQLiteConstraintException::class.java) {
                runBlocking { db.categoryDao().delete(food) }
            }
        }
    }

    @Test
    fun tagNamesAreUniqueWithinACategoryOnly() {
        runBlocking {
            val food = db.category("Food")
            val fun_ = db.category("Fun")
            db.tagDao().insert(TagEntity(categoryId = food, name = "work"))
            db.tagDao().insert(TagEntity(categoryId = fun_, name = "work"))
            assertThrows(SQLiteConstraintException::class.java) {
                runBlocking { db.tagDao().insert(TagEntity(categoryId = food, name = "Work")) }
            }
        }
    }

    @Test
    fun walletAndCategoryNamesAreUniqueIgnoringCase() {
        runBlocking {
            db.wallet("Cash")
            db.category("Food")
            db.category("Food", CategoryType.INCOME)
            assertThrows(SQLiteConstraintException::class.java) { runBlocking { db.wallet("cash") } }
            assertThrows(SQLiteConstraintException::class.java) {
                runBlocking { db.category("FOOD") }
            }
        }
    }

    @Test
    fun oneBudgetPerCategory() {
        runBlocking {
            val food = db.category("Food")
            val budget = BudgetEntity(
                categoryId = food, amount = 1, periodType = PeriodType.MONTHLY,
                startDate = LocalDate.of(2026, 1, 31), createdAt = 0,
            )
            val id = db.budgetDao().insert(budget)
            assertEquals(budget.copy(id = id), db.budgetDao().getById(id))
            assertThrows(SQLiteConstraintException::class.java) {
                runBlocking { db.budgetDao().insert(budget.copy(isActive = false)) }
            }
        }
    }

    @Test
    fun deletingATransactionCascades() = runBlocking {
        val a = db.wallet("A")
        val food = db.category("Food")
        val tag = db.tagDao().insert(TagEntity(categoryId = food, name = "t"))
        val id = db.rawTransaction(EXPENSE, a, 5, categoryId = food)
        val split = db.backupDao().splits().single()
        db.transactionDao().insertSplitTags(listOf(SplitTagCrossRef(split.id, tag)))
        db.attachmentDao().insert(
            AttachmentEntity(
                transactionId = id, localPath = "receipts/x.jpg",
                mimeType = "image/jpeg", createdAt = 0,
            ),
        )
        val details = db.transactionDao().getDetails(id)!!
        assertEquals("t", details.splits.single().tags.single().name)

        db.transactionDao().delete(id)

        assertTrue(db.backupDao().splits().isEmpty())
        assertTrue(db.backupDao().splitTags().isEmpty())
        assertTrue(db.backupDao().attachments().isEmpty())
        assertEquals(1, db.backupDao().tags().size)
    }
}
