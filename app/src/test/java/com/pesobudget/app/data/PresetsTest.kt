package com.pesobudget.app.data

import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.data.repository.BackupFormat
import com.pesobudget.app.data.repository.PresetInput
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.usecase.ValidationError
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Transaction presets: stored templates, kept safe from deletes and carried in backups. */
@RunWith(RobolectricTestRunner::class)
class PresetsTest {
    private lateinit var repo: TestRepositories

    @Before
    fun open() {
        repo = TestRepositories()
    }

    @After
    fun close() = repo.db.close()

    private fun expense(
        name: String,
        wallet: Long,
        amount: Long,
        vararg splits: SplitDraft,
    ) = PresetInput(
        name = name, type = TransactionType.EXPENSE, walletId = wallet, amount = amount,
        splits = splits.toList(),
    )

    private fun transfer(
        name: String,
        from: Long,
        to: Long,
        amount: Long,
        fee: Long = 0,
        payer: FeePayer = FeePayer.SOURCE,
        vararg splits: SplitDraft,
    ) = PresetInput(
        name = name, type = TransactionType.TRANSFER, walletId = from, toWalletId = to,
        amount = amount, feeAmount = fee, feePayer = payer, splits = splits.toList(),
    )

    private suspend fun names() = repo.presets.listPresets().map { it.preset.name }

    @Test
    fun createAndListPresets() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        val salary = repo.category("Salary", CategoryType.INCOME)
        val lunch = repo.categories.addTag(food, "lunch").value()

        val first = repo.presets.createPreset(
            expense(
                "  Lunch  ", cash, 15_000,
                SplitDraft(food, 10_000, note = "rice", tagIds = setOf(lunch)),
                SplitDraft(food, 5_000, excludedFromStatistics = true),
            ).copy(note = " usual "),
        ).value()
        val second = repo.presets.createPreset(
            PresetInput(
                "Pay", TransactionType.INCOME, cash, amount = 90_000,
                splits = listOf(SplitDraft(salary, 90_000)),
            ),
        ).value()

        val list = repo.presets.listPresets()
        assertEquals(listOf(first, second), list.map { it.preset.id })
        assertEquals(listOf("Lunch", "Pay"), names())
        assertEquals(listOf(0, 1), list.map { it.preset.sortOrder })

        val lunchPreset = list[0]
        assertEquals(TransactionType.EXPENSE, lunchPreset.preset.type)
        assertEquals(cash, lunchPreset.preset.walletId)
        assertNull(lunchPreset.preset.toWalletId)
        assertEquals(15_000L, lunchPreset.preset.amount)
        assertEquals(0L, lunchPreset.preset.feeAmount)
        assertEquals(FeePayer.SOURCE, lunchPreset.preset.feePayer)
        assertEquals("usual", lunchPreset.preset.note)
        val splits = lunchPreset.orderedSplits()
        assertEquals(listOf(10_000L, 5_000L), splits.map { it.split.amount })
        assertEquals(listOf("rice", null), splits.map { it.split.note })
        assertEquals(listOf(listOf(lunch), emptyList<Long>()), splits.map { s -> s.tags.map { it.id } })
        assertEquals(listOf(false, true), splits.map { it.split.excludedFromStatistics })
        assertEquals(second, repo.presets.get(second)!!.preset.id)

        // Changing a preset keeps its place and its creation time.
        repo.presets.updatePreset(
            first,
            expense("Lunch out", cash, 12_000, SplitDraft(food, 12_000)),
        ).value()
        val updated = repo.presets.get(first)!!
        assertEquals("Lunch out", updated.preset.name)
        assertEquals(0, updated.preset.sortOrder)
        assertEquals(lunchPreset.preset.createdAt, updated.preset.createdAt)
        assertEquals(1, updated.splits.size)
        assertEquals(listOf("Lunch out", "Pay"), names())
        // The old splits and their tag rows are gone.
        assertEquals(2, repo.db.backupDao().presetSplits().size)
        assertTrue(repo.db.backupDao().presetSplitTags().isEmpty())
    }

    @Test
    fun nonTransferSplitsMustSumToAmount() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        val bills = repo.category("Bills")

        val short = repo.presets.createPreset(
            expense("Short", cash, 15_000, SplitDraft(food, 10_000), SplitDraft(bills, 4_000)),
        )
        assertEquals(
            listOf(ValidationError.SplitSumMismatch(1_000)),
            ((short.error()) as AppError.Validation).errors,
        )
        val over = repo.presets.createPreset(
            expense("Over", cash, 5_000, SplitDraft(food, 10_000)),
        )
        assertEquals(
            listOf(ValidationError.SplitSumMismatch(-5_000)),
            (over.error() as AppError.Validation).errors,
        )
        val none = repo.presets.createPreset(expense("None", cash, 5_000))
        assertEquals(
            listOf(ValidationError.NoSplits),
            (none.error() as AppError.Validation).errors,
        )
        assertTrue(repo.presets.listPresets().isEmpty())
        assertTrue(repo.db.backupDao().presetSplits().isEmpty())

        // An update that does not add up changes nothing.
        val id = repo.presets.createPreset(
            expense("Ok", cash, 15_000, SplitDraft(food, 10_000), SplitDraft(bills, 5_000)),
        ).value()
        val before = repo.presets.get(id)
        repo.presets.updatePreset(
            id,
            expense("Ok", cash, 15_000, SplitDraft(food, 10_000), SplitDraft(bills, 4_000)),
        ).error()
        assertEquals(before, repo.presets.get(id))

        // A split in the wrong kind of category is refused too.
        val salary = repo.category("Salary", CategoryType.INCOME)
        repo.presets.createPreset(expense("Wrong", cash, 100, SplitDraft(salary, 100))).error()
        assertEquals(listOf("Ok"), names())
        Unit
    }

    @Test
    fun transferPresetHasNoSplitsAndKeepsFeeFields() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 100_000, WalletType.BANK)
        val food = repo.category("Food")

        // Splits handed to a transfer are not kept.
        val move = repo.presets.createPreset(
            transfer(
                "Top up", cash, bank, 5_000, fee = 25, payer = FeePayer.DESTINATION,
                SplitDraft(food, 5_000),
            ),
        ).value()
        val saved = repo.presets.get(move)!!
        assertTrue(saved.splits.isEmpty())
        assertEquals(bank, saved.preset.toWalletId)
        assertEquals(25L, saved.preset.feeAmount)
        assertEquals(FeePayer.DESTINATION, saved.preset.feePayer)
        assertTrue(repo.db.backupDao().presetSplits().isEmpty())

        // A transfer needs a different destination.
        assertTrue(
            (repo.presets.createPreset(transfer("Same", cash, cash, 100)).error()
                as AppError.Validation).errors.contains(ValidationError.SameWallet),
        )

        // Anything else keeps no destination and no fee, however it was asked for.
        val spend = repo.presets.createPreset(
            expense("Spend", cash, 1_000, SplitDraft(food, 1_000)).copy(
                toWalletId = bank, feeAmount = 25, feePayer = FeePayer.DESTINATION,
            ),
        ).value()
        val plain = repo.presets.get(spend)!!.preset
        assertNull(plain.toWalletId)
        assertEquals(0L, plain.feeAmount)
        assertEquals(FeePayer.SOURCE, plain.feePayer)

        // Turning an expense preset into a transfer drops its splits.
        repo.presets.updatePreset(spend, transfer("Spend", cash, bank, 1_000, fee = 10)).value()
        assertTrue(repo.presets.get(spend)!!.splits.isEmpty())
        assertTrue(repo.db.backupDao().presetSplits().isEmpty())
        Unit
    }

    @Test
    fun duplicateNameRejectedCaseInsensitive() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        val one = repo.presets.createPreset(
            expense("Lunch", cash, 100, SplitDraft(food, 100)),
        ).value()

        for (name in listOf("lunch", "LUNCH", "  lUnCh ")) {
            val failure = repo.presets.createPreset(expense(name, cash, 100, SplitDraft(food, 100)))
            assertTrue(name, failure.error() is AppError.Invalid)
        }
        for (name in listOf("", "   ", "\n", "x".repeat(41))) {
            assertTrue(
                "'$name'",
                repo.presets.createPreset(expense(name, cash, 100, SplitDraft(food, 100)))
                    .error() is AppError.Invalid,
            )
        }
        repo.presets.createPreset(expense("x".repeat(40), cash, 100, SplitDraft(food, 100))).value()
        assertEquals(listOf("Lunch", "x".repeat(40)), names())

        // Another preset cannot take the name, but a preset can change the case of its own.
        val other = repo.presets.createPreset(
            expense("Dinner", cash, 100, SplitDraft(food, 100)),
        ).value()
        assertTrue(
            repo.presets.updatePreset(other, expense("LUNCH", cash, 100, SplitDraft(food, 100)))
                .error() is AppError.Invalid,
        )
        repo.presets.updatePreset(one, expense("LUNCH", cash, 100, SplitDraft(food, 100))).value()
        assertEquals("LUNCH", repo.presets.get(one)!!.preset.name)
        assertEquals(listOf("LUNCH", "x".repeat(40), "Dinner"), names())
        Unit
    }

    @Test
    fun saveTransactionAsPresetCopiesSplitsTagsAndHideFlags() = runBlocking {
        val bank = repo.wallet("Bank", 500_000, WalletType.BANK)
        val food = repo.category("Food")
        val bills = repo.category("Bills")
        val lunch = repo.categories.addTag(food, "lunch").value()
        val rice = repo.categories.addTag(food, "rice").value()
        val power = repo.categories.addTag(bills, "power").value()
        val id = repo.save(
            repo.draft(bank, food, 1).copy(
                dateTime = repo.at("2026-11-10T09:00"),
                amount = 30_000,
                note = "groceries",
                splits = listOf(
                    SplitDraft(food, 10_000, "rice", setOf(lunch, rice), excludedFromStatistics = true),
                    SplitDraft(bills, 15_000, null, setOf(power), excludedFromStatistics = false),
                    SplitDraft(food, 5_000, "snack", emptySet(), excludedFromStatistics = true),
                ),
            ),
        )

        val presetId = repo.presets.saveTransactionAsPreset(id, "  Groceries ").value()

        val preset = repo.presets.get(presetId)!!
        assertEquals("Groceries", preset.preset.name)
        assertEquals(TransactionType.EXPENSE, preset.preset.type)
        assertEquals(bank, preset.preset.walletId)
        assertEquals(30_000L, preset.preset.amount)
        assertEquals("groceries", preset.preset.note)
        val splits = preset.orderedSplits()
        assertEquals(listOf(food, bills, food), splits.map { it.split.categoryId })
        assertEquals(listOf(10_000L, 15_000L, 5_000L), splits.map { it.split.amount })
        assertEquals(listOf("rice", null, "snack"), splits.map { it.split.note })
        // The partly hidden transaction keeps exactly which splits were hidden.
        assertEquals(listOf(true, false, true), splits.map { it.split.excludedFromStatistics })
        assertEquals(
            listOf(setOf(lunch, rice), setOf(power), emptySet<Long>()),
            splits.map { s -> s.tags.map { it.id }.toSet() },
        )

        // A transfer keeps its fee and who pays it, and has no splits.
        val cash = repo.wallet("Cash", 10_000)
        val move = repo.save(repo.transfer(bank, cash, 5_000, fee = 30, payer = FeePayer.DESTINATION))
        val movePreset = repo.presets.get(repo.presets.saveTransactionAsPreset(move, "Move").value())!!
        assertEquals(TransactionType.TRANSFER, movePreset.preset.type)
        assertEquals(cash, movePreset.preset.toWalletId)
        assertEquals(30L, movePreset.preset.feeAmount)
        assertEquals(FeePayer.DESTINATION, movePreset.preset.feePayer)
        assertTrue(movePreset.splits.isEmpty())

        // The same rules as any preset: a free name, and a transaction that exists.
        assertTrue(repo.presets.saveTransactionAsPreset(id, "groceries").error() is AppError.Invalid)
        assertTrue(repo.presets.saveTransactionAsPreset(999, "Nothing").error() is AppError.Invalid)
        assertEquals(listOf("Groceries", "Move"), names())

        // The transaction itself is as it was.
        val after = repo.transactions.get(id)!!
        assertEquals(listOf(true, false, true), after.orderedSplitsFlags())
        assertEquals(repo.at("2026-11-10T09:00"), after.transaction.dateTime)
    }

    private fun com.pesobudget.app.data.entity.TransactionWithDetails.orderedSplitsFlags() =
        orderedSplits().map { it.split.excludedFromStatistics }

    @Test
    fun deletingReferencedWalletIsBlocked() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 100_000, WalletType.BANK)
        val spare = repo.wallet("Spare", 0)
        val food = repo.category("Food")
        repo.presets.createPreset(expense("Lunch", cash, 100, SplitDraft(food, 100))).value()
        repo.presets.createPreset(transfer("Top up", spare, bank, 500)).value()

        val asSource = repo.wallets.delete(cash)
        assertEquals(AppError.UsedByPreset("Lunch"), asSource.error())
        assertEquals("Used by preset 'Lunch'", asSource.error().message)
        // A destination counts too.
        assertEquals("Used by preset 'Top up'", repo.wallets.delete(bank).error().message)
        assertEquals(listOf("Cash", "Bank", "Spare"), repo.wallets.getAll().map { it.wallet.name })

        // Once no preset uses it, an unused wallet can go.
        val lunch = repo.presets.listPresets().first { it.preset.name == "Lunch" }.preset.id
        repo.presets.deletePreset(lunch)
        repo.wallets.delete(cash).value()
        assertEquals(listOf("Bank", "Spare"), repo.wallets.getAll().map { it.wallet.name })

        // A wallet with transactions is never deleted.
        repo.save(repo.draft(spare, food, 50))
        repo.presets.listPresets().forEach { repo.presets.deletePreset(it.preset.id) }
        assertTrue(repo.wallets.delete(spare).error() is AppError.Invalid)
        assertEquals(2, repo.wallets.getAll().size)
        Unit
    }

    @Test
    fun deletingReferencedCategoryIsBlocked() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        val bills = repo.category("Bills")
        val tag = repo.categories.addTag(food, "lunch").value()
        val preset = repo.presets.createPreset(
            expense("Lunch", cash, 100, SplitDraft(food, 100, tagIds = setOf(tag))),
        ).value()

        val blocked = repo.categories.delete(food)
        assertEquals(AppError.UsedByPreset("Lunch"), blocked.error())
        assertEquals("Used by preset 'Lunch'", blocked.error().message)
        assertEquals(2, repo.db.backupDao().categories().size)
        assertEquals(1, repo.db.backupDao().presetSplitTags().size)

        // An unused category is deleted as before; a transaction still blocks as before.
        repo.categories.delete(bills).value()
        repo.save(repo.draft(cash, food, 10))
        repo.presets.deletePreset(preset)
        assertEquals(AppError.CategoryInUse, repo.categories.delete(food).error())
        Unit
    }

    @Test
    fun deletingPresetDoesNotAffectTransactions() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        val lunch = repo.categories.addTag(food, "lunch").value()
        val id = repo.save(repo.draft(cash, food, 15_000, tagIds = setOf(lunch), hidden = true))
        val presetId = repo.presets.saveTransactionAsPreset(id, "Lunch").value()
        val transactionBefore = repo.transactions.get(id)!!
        val balances = repo.balancesByName()

        repo.presets.deletePreset(presetId)

        assertNull(repo.presets.get(presetId))
        assertTrue(repo.presets.listPresets().isEmpty())
        assertTrue(repo.db.backupDao().presetSplits().isEmpty())
        assertTrue(repo.db.backupDao().presetSplitTags().isEmpty())
        assertEquals(transactionBefore, repo.transactions.get(id))
        assertEquals(balances, repo.balancesByName())
        assertEquals(1, repo.db.backupDao().splitTags().size)
        assertEquals(listOf("lunch"), repo.db.backupDao().tags().map { it.name })

        // And the other way round: removing the transaction leaves its preset alone.
        val again = repo.presets.saveTransactionAsPreset(id, "Lunch").value()
        repo.transactions.delete(id).value()
        assertNotNull(repo.presets.get(again))
        Unit
    }

    @Test
    fun backupRoundTripPreservesPresetsWithSplitsAndTags() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 100_000, WalletType.BANK)
        val food = repo.category("Food")
        val bills = repo.category("Bills")
        val salary = repo.category("Salary", CategoryType.INCOME)
        val lunch = repo.categories.addTag(food, "lunch").value()
        val rice = repo.categories.addTag(food, "rice").value()
        val power = repo.categories.addTag(bills, "power").value()
        repo.presets.createPreset(
            expense(
                "Groceries", cash, 30_000,
                SplitDraft(food, 10_000, "rice", setOf(lunch, rice), excludedFromStatistics = true),
                SplitDraft(bills, 15_000, null, setOf(power)),
                SplitDraft(food, 5_000, "snack", excludedFromStatistics = true),
            ).copy(note = "weekly"),
        ).value()
        repo.presets.createPreset(
            transfer("Top up", cash, bank, 5_000, fee = 30, payer = FeePayer.DESTINATION),
        ).value()
        repo.presets.createPreset(
            PresetInput(
                "Pay", TransactionType.INCOME, bank, amount = 90_000,
                splits = listOf(SplitDraft(salary, 90_000)),
            ),
        ).value()
        repo.presets.reorderPresets(listOf(3, 1, 2))
        val before = repo.presets.listPresets()
        assertEquals(listOf("Pay", "Groceries", "Top up"), before.map { it.preset.name })

        val bytes = ByteArrayOutputStream().also { repo.backups.write(it) }.toByteArray()
        val document = JSONObject(json(bytes))
        assertEquals(7, document.getInt("version"))
        val presets = document.getJSONArray("presets")
        assertEquals(3, presets.length())
        val groceries = (0 until 3).map { presets.getJSONObject(it) }.first { it.getString("name") == "Groceries" }
        val splits = groceries.getJSONArray("splits")
        assertEquals(3, splits.length())
        assertEquals(listOf(true, false, true), (0 until 3).map { splits.getJSONObject(it).getBoolean("excludedFromStatistics") })
        assertEquals(2, splits.getJSONObject(0).getJSONArray("tags").length())
        assertEquals("transfer fields", 30, (0 until 3).map { presets.getJSONObject(it) }.first { it.getString("name") == "Top up" }.getInt("feeAmount"))

        // Into a database that has nothing, and over one that has something else.
        val fresh = TestRepositories()
        try {
            fresh.backups.restore(fresh.backups.prepare(ByteArrayInputStream(bytes)).value()).value()
            assertEquals(before, fresh.presets.listPresets())
            assertEquals(repo.db.backupDao().presetSplits(), fresh.db.backupDao().presetSplits())
            assertEquals(repo.db.backupDao().presetSplitTags(), fresh.db.backupDao().presetSplitTags())
        } finally {
            fresh.db.close()
        }
        repo.presets.deletePreset(before[0].preset.id)
        repo.presets.updatePreset(
            before[1].preset.id,
            expense("Other", cash, 100, SplitDraft(food, 100)),
        ).value()
        repo.backups.restore(repo.backups.prepare(ByteArrayInputStream(bytes)).value()).value()
        assertEquals(before, repo.presets.listPresets())

        // New ids continue after the restored ones, and a second round trip changes nothing.
        val next = repo.presets.createPreset(
            expense("Next", cash, 100, SplitDraft(food, 100)),
        ).value()
        assertTrue(next > before.maxOf { it.preset.id })
        val again = ByteArrayOutputStream().also { repo.backups.write(it) }.toByteArray()
        repo.backups.restore(repo.backups.prepare(ByteArrayInputStream(again)).value()).value()
        assertEquals(4, repo.presets.listPresets().size)
        assertEquals(before, repo.presets.listPresets().filter { it.preset.name != "Next" })
        Unit
    }

    @Test
    fun restoreOlderBackupYieldsEmptyPresets() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        repo.save(repo.draft(cash, food, 1_500))
        val current = json(ByteArrayOutputStream().also { repo.backups.write(it) }.toByteArray())
        val data = snapshotRows()
        val balances = repo.balancesByName()

        // An app before presets wrote version 5, with no such array.
        val v5 = JSONObject(current).apply {
            asBeforeSplitWallets()
            put("version", 5)
            remove("presets")
        }.toString()
        // A preset on the device is replaced by the backup, which has none.
        repo.presets.createPreset(expense("Lunch", cash, 100, SplitDraft(food, 100))).value()
        restore(v5)
        assertTrue(repo.presets.listPresets().isEmpty())
        assertTrue(repo.db.backupDao().presetSplits().isEmpty())
        assertEquals(data, snapshotRows())
        assertEquals(balances, repo.balancesByName())

        // So does the oldest fixture, which predates most of today's arrays.
        repo.presets.createPreset(expense("Lunch", cash, 100, SplitDraft(food, 100))).value()
        val oldest = javaClass.classLoader!!.getResource("pre-debt-backup.json")!!.readText()
        assertTrue("presets" !in oldest)
        restore(oldest)
        assertTrue(repo.presets.listPresets().isEmpty())
        assertTrue(repo.db.backupDao().transactions().isNotEmpty())

        // Presets can be made again afterwards.
        val wallet = repo.db.backupDao().wallets().first().id
        val category = repo.db.backupDao().categories().first { it.type == CategoryType.EXPENSE }.id
        repo.presets.createPreset(expense("Again", wallet, 100, SplitDraft(category, 100))).value()
        assertEquals(listOf("Again"), names())
        Unit
    }

    @Test
    fun reorderPersistsSortOrder() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        val ids = listOf("A", "B", "C").map {
            repo.presets.createPreset(expense(it, cash, 100, SplitDraft(food, 100))).value()
        }
        assertEquals(listOf("A", "B", "C"), names())

        repo.presets.reorderPresets(listOf(ids[2], ids[0], ids[1]))

        assertEquals(listOf("C", "A", "B"), names())
        assertEquals(listOf(0, 1, 2), repo.presets.listPresets().map { it.preset.sortOrder })
        // It survives a backup, and a new preset goes to the end.
        repo.presets.createPreset(expense("D", cash, 100, SplitDraft(food, 100))).value()
        assertEquals(listOf("C", "A", "B", "D"), names())
        assertEquals(listOf(ids[2], ids[0], ids[1]), repo.presets.listPresets().take(3).map { it.preset.id })
    }

    private fun json(bytes: ByteArray): String =
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            generateSequence { zip.nextEntry }.first { it.name == BackupFormat.JSON_ENTRY }
            zip.readBytes().toString(Charsets.UTF_8)
        }

    private suspend fun restore(document: String) {
        val archive = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use { zip ->
                zip.putNextEntry(ZipEntry(BackupFormat.JSON_ENTRY))
                zip.write(document.toByteArray())
                zip.closeEntry()
            }
        }.toByteArray()
        repo.backups.restore(repo.backups.prepare(ByteArrayInputStream(archive)).value()).value()
    }

    private suspend fun snapshotRows(): List<Any> = repo.db.backupDao().let {
        listOf(
            // A backup does not carry "last used" (recents start again after a restore).
            it.wallets().map { w -> w.copy(lastUsedAt = null) },
            it.categories().map { c -> c.copy(lastUsedAt = null) },
            it.tags().map { t -> t.copy(lastUsedAt = null) },
            it.transactions(), it.splits(), it.splitTags(),
        )
    }
}
