package com.pesobudget.app.data

import com.pesobudget.app.data.entity.SavingsBucketEntity
import com.pesobudget.app.data.repository.BackupData
import com.pesobudget.app.data.repository.BackupFormat
import com.pesobudget.app.data.repository.BudgetInput
import com.pesobudget.app.data.repository.WalletInput
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.BalanceSummary
import com.pesobudget.app.domain.usecase.SafeToSpend
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/** Savings buckets through the real repositories and database. Amounts are centavos. */
@RunWith(RobolectricTestRunner::class)
class BucketsTest {
    private lateinit var repo: TestRepositories

    @Before
    fun open() {
        repo = TestRepositories()
    }

    @After
    fun close() = repo.db.close()

    private suspend fun summary(): BalanceSummary = repo.wallets.observeAll().first().summary()

    private suspend fun wallet(id: Long) = repo.wallets.get(id)!!

    private suspend fun bank(balance: Long = 2_000_000) =
        repo.wallet("Bank", balance, WalletType.BANK)

    private suspend fun bucket(walletId: Long, name: String, amount: Long) =
        repo.buckets.create(walletId, name, amount).value()

    private suspend fun amounts(walletId: Long) =
        repo.buckets.getForWallet(walletId).map { it.name to it.amount }

    private suspend fun transactionCount() = repo.db.backupDao().transactions().size

    private suspend fun food() = repo.category("Food")

    private suspend fun spend(walletId: Long, amount: Long, categoryId: Long? = null) =
        repo.save(repo.draft(walletId, categoryId ?: food(), amount))

    private fun assertTotals(available: Long, savings: Long, netWorth: Long, of: BalanceSummary) {
        assertEquals("available", available, of.available)
        assertEquals("savings", savings, of.savings)
        assertEquals("net worth", netWorth, of.netWorth)
    }

    @Test
    fun availableSavingsAndNetWorthForOneWallet() = runBlocking {
        val id = bank()
        assertTotals(2_000_000, 0, 2_000_000, summary())

        bucket(id, "Emergency", 1_000_000)

        assertTotals(1_000_000, 1_000_000, 2_000_000, summary())
        val row = wallet(id)
        assertEquals(2_000_000, row.balance)
        assertEquals(1_000_000, row.earmarked)
        assertEquals(1_000_000, row.saved)
        assertEquals(1_000_000, row.unsaved)
        assertEquals(0, row.overdrawn)
        assertEquals(0, transactionCount())

        // A savings wallet and a bucket feed the same total.
        repo.wallet("Ipon", 500_000, WalletType.SAVINGS)
        val both = summary()
        assertTotals(1_000_000, 1_500_000, 2_500_000, both)
        assertEquals(500_000, both.savingsWallets)
        assertEquals(1_000_000, both.earmarked)
    }

    @Test
    fun sumCapPreventsOverEarmarkingOnCreateAndEdit() = runBlocking {
        val id = bank()
        val first = bucket(id, "Emergency", 1_000_000)
        bucket(id, "Travel", 500_000)
        assertTotals(500_000, 1_500_000, 2_000_000, summary())

        val third = repo.buckets.create(id, "Gadget", 600_000).error()
        assertEquals(AppError.EarmarkTooHigh(2_000_000), third)
        assertEquals("You can earmark at most ₱20,000.00 of this wallet.", third.message)
        assertTrue(repo.buckets.create(id, "Gadget", 500_001) is Outcome.Failure)

        assertEquals(
            AppError.EarmarkTooHigh(2_000_000),
            repo.buckets.update(first, "Emergency", 1_500_001).error(),
        )
        repo.buckets.update(first, "Emergency", 1_500_000).value()
        assertTotals(0, 2_000_000, 2_000_000, summary())

        for (amount in listOf(0L, -1L)) {
            assertTrue(repo.buckets.create(id, "Zero", amount) is Outcome.Failure)
            assertTrue(repo.buckets.update(first, "Emergency", amount) is Outcome.Failure)
        }
        assertEquals(listOf("Emergency" to 1_500_000L, "Travel" to 500_000L), amounts(id))

        // A wallet that is empty or below zero has nothing to set aside.
        val empty = repo.wallet("Visa", -100, WalletType.CREDIT)
        assertEquals(
            "You can earmark at most ₱0.00 of this wallet.",
            repo.buckets.create(empty, "Nothing", 1).error().message,
        )
    }

    @Test
    fun namesAreTrimmedLimitedAndUniquePerWallet() = runBlocking {
        val id = bank()
        val first = bucket(id, "  Emergency \n", 100)
        assertEquals("Emergency", amounts(id).single().first)

        for (name in listOf("", "   ", "x".repeat(41), "emergency", " EMERGENCY ")) {
            assertTrue(name, repo.buckets.create(id, name, 100) is Outcome.Failure)
        }
        val travel = bucket(id, "x".repeat(40), 100)
        assertTrue(repo.buckets.update(travel, "Emergency", 100) is Outcome.Failure)
        repo.buckets.update(first, "EMERGENCY", 100).value()

        val other = repo.wallet("Cash", 1_000)
        bucket(other, "Emergency", 100)
        bucket(other, "Piña", 100)
        assertTrue(repo.buckets.create(other, "PIÑA", 100) is Outcome.Failure)
    }

    @Test
    fun spendingBelowEarmarkCapsDisplayedSavingsAndReportsOverdrawn() = runBlocking {
        val id = bank()
        val first = bucket(id, "Emergency", 1_000_000)
        bucket(id, "Travel", 500_000)
        val stored = repo.buckets.getForWallet(id)
        val food = food()

        spend(id, 1_500_000, food)

        var row = wallet(id)
        assertEquals(500_000, row.balance)
        assertEquals(500_000, row.saved)
        assertEquals(1_000_000, row.overdrawn)
        assertEquals(1_500_000, row.earmarked)
        assertTotals(0, 500_000, 500_000, summary())
        assertEquals(stored, repo.buckets.getForWallet(id))

        // Below zero nothing counts as saved, and the shortfall is the whole earmark.
        spend(id, 600_000, food)
        row = wallet(id)
        assertEquals(-100_000, row.balance)
        assertEquals(0, row.saved)
        assertEquals(1_500_000, row.overdrawn)
        assertTotals(-100_000, 0, -100_000, summary())

        // While the total is above the ceiling every edit is refused, a rename included.
        for ((name, amount) in listOf("Rainy day" to 1_000_000L, "Emergency" to 900_000L)) {
            assertEquals(
                AppError.EarmarkTooHigh(0),
                repo.buckets.update(first, name, amount).error(),
            )
        }
        assertEquals(stored, repo.buckets.getForWallet(id))

        // Deleting stays possible.
        repo.buckets.delete(first)
        assertEquals(500_000, wallet(id).overdrawn)
    }

    @Test
    fun toppingUpReEngagesBucketWithoutMutation() = runBlocking {
        val id = bank()
        bucket(id, "Emergency", 1_000_000)
        bucket(id, "Travel", 500_000)
        val stored = repo.buckets.getForWallet(id)
        val spent = spend(id, 1_500_000)
        val salary = repo.category("Salary", CategoryType.INCOME)

        repo.save(repo.draft(id, salary, 700_000, type = TransactionType.INCOME))
        assertTotals(0, 1_200_000, 1_200_000, summary())

        val cash = repo.wallet("Cash", 900_000)
        repo.save(repo.transfer(cash, id, 800_000))
        assertEquals(1_500_000, wallet(id).saved)
        assertEquals(0, wallet(id).overdrawn)
        assertTotals(600_000, 1_500_000, 2_100_000, summary())

        // Money leaves through an ordinary transfer as usual, fee included.
        repo.save(repo.transfer(id, cash, 1_000_000, fee = 2_500))
        assertEquals(997_500, wallet(id).balance)
        assertEquals(502_500, wallet(id).overdrawn)
        assertEquals(stored, repo.buckets.getForWallet(id))

        // Deleting the expense restores the money just the same.
        repo.transactions.delete(spent).value()
        assertEquals(1_500_000, wallet(id).saved)
        assertEquals(stored, repo.buckets.getForWallet(id))
    }

    @Test
    fun deleteBucketChangesAvailableAndSavingsButNotNetWorthAndCreatesNoTransaction() =
        runBlocking {
            val id = bank()
            val first = bucket(id, "Emergency", 1_000_000)
            val second = bucket(id, "Travel", 500_000)
            repo.buckets.update(second, "Travel", 400_000).value()
            assertTotals(600_000, 1_400_000, 2_000_000, summary())

            repo.buckets.delete(first)

            assertTotals(1_600_000, 400_000, 2_000_000, summary())
            assertEquals(2_000_000, wallet(id).balance)
            assertEquals(listOf("Travel" to 400_000L), amounts(id))
            assertEquals(0, transactionCount())
            assertEquals(emptyList<Any>(), repo.transactions.observeRecent(10).first())
        }

    @Test
    fun cannotAttachToSavingsOrDebtWallets() = runBlocking {
        val savings = repo.wallet("Ipon", 500_000, WalletType.SAVINGS)
        val debt = repo.wallet("Card", 500_000, WalletType.DEBT)
        for (id in listOf(savings, debt)) {
            assertEquals(
                "Savings and debt wallets cannot have savings buckets.",
                repo.buckets.create(id, "Nope", 100).error().message,
            )
        }
        assertEquals(emptyList<SavingsBucketEntity>(), repo.db.backupDao().savingsBuckets())

        val id = bank()
        val bucket = bucket(id, "Emergency", 100)
        fun input(type: WalletType) = WalletInput("Bank", type, 2_000_000, 1, "bank")
        for (type in listOf(WalletType.SAVINGS, WalletType.DEBT)) {
            assertEquals(AppError.WalletHasBuckets, repo.wallets.update(id, input(type)).error())
        }
        assertEquals(WalletType.BANK, wallet(id).wallet.type)
        // Other types keep the buckets, and renaming the wallet does not disturb them.
        repo.wallets.update(id, input(WalletType.E_WALLET)).value()
        assertEquals(100, wallet(id).saved)

        // A backup cannot bring such a bucket in either.
        val data = snapshot()
        val moved = data.copy(
            savingsBuckets = data.savingsBuckets.map { it.copy(walletId = savings) },
        )
        assertTrue(prepare(BackupFormat.encode(moved, 0)) is Outcome.Failure)

        repo.buckets.delete(bucket)
        repo.wallets.update(id, input(WalletType.SAVINGS)).value()
        assertEquals(0, wallet(id).saved)
    }

    @Test
    fun archiveBlockedWhenEarmarkGreaterThanZero() = runBlocking {
        val id = bank()
        val bucket = bucket(id, "Emergency", 1_000_000)

        val withMoney = repo.wallets.archive(id).error()
        assertEquals(AppError.WalletHasBuckets, withMoney)
        assertEquals("Clear this wallet's savings buckets first.", withMoney.message)

        // An empty wallet is still blocked while a bucket remains.
        spend(id, 2_000_000)
        assertEquals(AppError.WalletHasBuckets, repo.wallets.archive(id).error())
        assertEquals(false, wallet(id).wallet.isArchived)

        repo.buckets.delete(bucket)
        repo.wallets.archive(id).value()
        assertTrue(wallet(id).wallet.isArchived)
        assertTrue(repo.buckets.create(id, "Late", 1) is Outcome.Failure)
    }

    @Test
    fun safeToSpendUsesAvailableNetOfBuckets() = runBlocking {
        val id = bank()
        repo.budgets.save(
            BudgetInput(
                categoryId = food(),
                amount = 300_000,
                periodType = PeriodType.MONTHLY,
                startDate = LocalDate.of(2026, 11, 1),
            ),
        ).value()
        suspend fun safeToSpend() = SafeToSpend.calculate(
            summary().available,
            repo.budgets.observeStatuses().first().map { it.progress },
        )
        assertEquals(1_700_000, safeToSpend())

        val bucket = bucket(id, "Emergency", 1_000_000)
        assertEquals(700_000, safeToSpend())

        repo.buckets.delete(bucket)
        assertEquals(1_700_000, safeToSpend())
    }

    @Test
    fun preBucketBackupRestoresWithEmptyBuckets() = runBlocking {
        // Whatever buckets exist now are replaced along with their wallets.
        bucket(bank(), "Emergency", 100)
        val document = javaClass.classLoader!!.getResource("pre-debt-backup.json")!!.readText()
        assertEquals(1, JSONObject(document).getInt("version"))
        assertTrue("savingsBuckets" !in document)

        repo.backups.restore(prepare(document).value()).value()

        assertEquals(emptyList<SavingsBucketEntity>(), repo.db.backupDao().savingsBuckets())
        assertEquals(
            mapOf(
                "Cash" to 83_655L,
                "BPI" to 679_850L,
                "GCash" to 28_975L,
                "Visa" to -153_000L,
                "Ipon" to 220_000L,
                "Old" to 0L,
            ),
            repo.balancesByName(),
        )
        assertEquals(0, summary().earmarked)
    }

    @Test
    fun noSyntheticTransactionsCreatedByAnyBucketOperation() = runBlocking {
        // Real history first, so that an added, changed or removed row would show.
        val id = bank()
        val cash = repo.wallet("Cash", 100_000)
        spend(id, 5_000)
        repo.save(repo.transfer(id, cash, 20_000, fee = 150))
        val history = historyRows()
        val balances = repo.balancesByName()
        suspend fun assertUntouched(after: String) {
            assertEquals(after, history, historyRows())
            assertEquals(after, balances, repo.balancesByName())
        }

        val first = bucket(id, "Emergency", 1_000_000)
        assertUntouched("creating a bucket")
        val second = bucket(id, "Travel", 500_000)
        assertUntouched("creating a second bucket")
        repo.buckets.update(first, "Emergency", 1_200_000).value()
        assertUntouched("raising an amount")
        repo.buckets.update(first, "Rainy day", 300_000).value()
        assertUntouched("lowering an amount and renaming")

        assertTrue(repo.buckets.create(id, "Too much", 2_000_000) is Outcome.Failure)
        assertTrue(repo.buckets.update(second, "Travel", 2_000_000) is Outcome.Failure)
        assertTrue(repo.buckets.create(id, "travel", 1) is Outcome.Failure)
        assertUntouched("refused changes")
        assertTrue(repo.wallets.archive(id) is Outcome.Failure)
        assertUntouched("a refused archive")

        repo.buckets.delete(second)
        assertUntouched("deleting a bucket")
        val bytes = ByteArrayOutputStream().also { repo.backups.write(it) }.toByteArray()
        repo.backups.restore(repo.backups.prepare(ByteArrayInputStream(bytes)).value()).value()
        assertUntouched("backing up and restoring")
        repo.buckets.delete(first)
        assertUntouched("deleting the last bucket")
        assertEquals(emptyList<SavingsBucketEntity>(), repo.buckets.getForWallet(id))
    }

    @Test
    fun aNewBackupRoundTripsBucketsExactlyEvenWhenOverspent() = runBlocking {
        val id = bank()
        bucket(id, "Emergency", 1_000_000)
        bucket(id, "Piña \"fund\"", 500_000)
        spend(id, 1_900_000)
        val original = snapshot()
        val totals = summary()
        val bytes = ByteArrayOutputStream().also { repo.backups.write(it) }.toByteArray()

        repo.buckets.delete(original.savingsBuckets.first().id)
        repo.backups.restore(repo.backups.prepare(ByteArrayInputStream(bytes)).value()).value()

        assertEquals(original, snapshot())
        assertEquals(totals, summary())
    }

    @Test
    fun damagedBucketsInABackupAreRejected() = runBlocking {
        bucket(bank(), "Emergency", 100)
        val data = snapshot()
        val one = data.savingsBuckets.single()
        val bad = listOf(
            listOf(one.copy(amount = 0)),
            listOf(one.copy(amount = -5)),
            listOf(one.copy(name = "  ")),
            listOf(one.copy(name = "x".repeat(41))),
            listOf(one.copy(name = " Emergency ")),
            listOf(one.copy(name = "Piña"), one.copy(id = one.id + 1, name = "PIÑA")),
            listOf(one.copy(walletId = 999)),
            listOf(one.copy(id = 0)),
            listOf(one, one.copy(id = one.id + 1, name = "EMERGENCY")),
        )
        for (buckets in bad) {
            val text = BackupFormat.encode(data.copy(savingsBuckets = buckets), 0)
            assertTrue("accepted $buckets", prepare(text) is Outcome.Failure)
        }
        // Version 2 always carries the array.
        val missing = JSONObject(BackupFormat.encode(data, 0)).apply { remove("savingsBuckets") }
        assertTrue(prepare(missing.toString()) is Outcome.Failure)
        assertEquals(data, snapshot())
    }

    /** Every row that transaction history is made of. */
    private suspend fun historyRows(): List<List<Any>> {
        val dao = repo.db.backupDao()
        return listOf(dao.transactions(), dao.splits(), dao.splitTags(), dao.attachments())
    }

    private suspend fun snapshot(): BackupData {
        val dao = repo.db.backupDao()
        return BackupData(
            dao.wallets(), dao.categories(), dao.tags(), dao.transactions(), dao.splits(),
            dao.splitTags(), dao.attachments(), dao.budgets(), dao.savingsBuckets(),
        )
    }

    private suspend fun prepare(document: String) = repo.backups.prepare(
        ByteArrayInputStream(
            ByteArrayOutputStream().also { out ->
                ZipOutputStream(out).use { zip ->
                    zip.putNextEntry(ZipEntry(BackupFormat.JSON_ENTRY))
                    zip.write(document.toByteArray())
                    zip.closeEntry()
                }
            }.toByteArray(),
        ),
    )
}
