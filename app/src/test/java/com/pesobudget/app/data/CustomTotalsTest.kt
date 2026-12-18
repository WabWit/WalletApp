package com.pesobudget.app.data

import com.pesobudget.app.data.repository.BackupFormat
import com.pesobudget.app.data.repository.CustomTotalInput
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CustomTotalMode
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.CustomTotalRule
import com.pesobudget.app.domain.money.CustomTotals
import com.pesobudget.app.domain.money.TotalWallet
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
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
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Custom totals through the real repositories and database. Amounts are centavos. */
@RunWith(RobolectricTestRunner::class)
class CustomTotalsTest {
    private lateinit var repo: TestRepositories

    @Before
    fun open() {
        repo = TestRepositories()
    }

    @After
    fun close() = repo.db.close()

    private suspend fun byType(name: String, vararg types: WalletType): Long =
        repo.customTotals.create(
            CustomTotalInput(name, CustomTotalMode.BY_TYPE, types = types.toSet()),
        ).value()

    private suspend fun byWallet(name: String, vararg ids: Long): Long =
        repo.customTotals.create(
            CustomTotalInput(name, CustomTotalMode.BY_WALLET, walletIds = ids.toSet()),
        ).value()

    private suspend fun value(id: Long) = repo.customTotals.totalValue(id)

    private suspend fun count(id: Long) = repo.customTotals.matchedWalletCount(id)

    @Test
    fun byTypeSumsOnlyMatchingTypes() = runBlocking {
        repo.wallet("Cash", 10_000, WalletType.CASH)
        repo.wallet("Bank", 20_000, WalletType.BANK)
        repo.wallet("Ipon", 5_000, WalletType.SAVINGS)
        repo.wallet("GCash", 700, WalletType.E_WALLET)
        val id = byType("Pocket", WalletType.CASH, WalletType.E_WALLET)

        assertEquals(10_700, value(id))
        assertEquals(2, count(id))
    }

    @Test
    fun byTypePicksUpNewlyCreatedWalletsAutomatically() = runBlocking {
        repo.wallet("Main", 20_000, WalletType.BANK)
        val id = byType("Banks", WalletType.BANK)
        assertEquals(20_000, value(id))

        repo.wallet("Second", 3_000, WalletType.BANK)
        repo.wallet("Purse", 9_999, WalletType.CASH)

        assertEquals(23_000, value(id))
        assertEquals(2, count(id))
        assertEquals(23_000, repo.customTotals.observeAll().first().single().value)
    }

    @Test
    fun byWalletSumsOnlySelectedWallets() = runBlocking {
        val a = repo.wallet("A", 10_000)
        repo.wallet("B", 20_000, WalletType.BANK)
        val c = repo.wallet("C", 30_000, WalletType.E_WALLET)
        val id = byWallet("A and C", a, c)

        assertEquals(40_000, value(id))
        assertEquals(2, count(id))
        // A wallet created later is not picked up.
        repo.wallet("D", 1_000)
        assertEquals(40_000, value(id))
    }

    @Test
    fun archivedWalletsAreExcluded() = runBlocking {
        val bank = repo.wallet("Bank", 20_000, WalletType.BANK)
        val old = repo.wallet("Old", 3_000, WalletType.BANK)
        val banks = byType("Banks", WalletType.BANK)
        val both = byWallet("Both", bank, old)
        assertEquals(23_000, value(banks))
        assertEquals(23_000, value(both))

        // Archived later, as a restored backup could leave it.
        repo.db.walletDao().setArchived(old, true)

        assertEquals(20_000, value(banks))
        assertEquals(20_000, value(both))
        assertEquals(1, count(both))
        // The rule row stays, so unarchiving brings the wallet back.
        assertEquals(
            setOf(bank, old),
            repo.db.customTotalDao().getWalletRefs().map { it.walletId }.toSet(),
        )
        repo.db.walletDao().setArchived(old, false)
        assertEquals(23_000, value(both))

        // An archived wallet is not stored when saving.
        repo.db.walletDao().setArchived(old, true)
        val saved = byWallet("Saved", bank, old)
        assertEquals(
            listOf(bank),
            repo.db.customTotalDao().getWalletRefs().filter { it.totalId == saved }
                .map { it.walletId },
        )
        val onlyArchived = repo.customTotals.create(
            CustomTotalInput("None", CustomTotalMode.BY_WALLET, walletIds = setOf(old)),
        )
        assertTrue(onlyArchived.error() is AppError.Invalid)
    }

    @Test
    fun debtWalletContributesNegativeBalanceWhenSelected() = runBlocking {
        val bank = repo.wallet("Bank", 10_000, WalletType.BANK)
        val loan = repo.wallet("Loan", 0, WalletType.DEBT)
        val food = repo.category("Food")
        repo.save(repo.draft(loan, food, 4_000))
        assertEquals(-4_000, repo.balance(loan))

        val both = byWallet("Net", bank, loan)
        val debtOnly = byType("Owed", WalletType.DEBT)
        val withoutDebt = byType("Assets", WalletType.BANK)

        assertEquals(6_000, value(both))
        assertEquals(-4_000, value(debtOnly))
        assertEquals(10_000, value(withoutDebt))
    }

    @Test
    fun savingsWalletIncludedViaType() = runBlocking {
        repo.wallet("Bank", 20_000, WalletType.BANK)
        repo.wallet("Ipon", 5_000, WalletType.SAVINGS)
        val id = byType("Bank and savings", WalletType.BANK, WalletType.SAVINGS)

        assertEquals(25_000, value(id))
        assertEquals(2, count(id))
    }

    @Test
    fun emptyRuleSumsToZero() = runBlocking {
        val wallets = listOf(
            TotalWallet(1, WalletType.BANK, false, 20_000),
            TotalWallet(2, WalletType.CASH, false, 5_000),
        )
        for (mode in CustomTotalMode.entries) {
            val rule = CustomTotalRule(mode)
            assertEquals(0, CustomTotals.value(rule, wallets))
            assertEquals(0, CustomTotals.matchedWalletCount(rule, wallets))
        }

        // Saving a rule with nothing chosen is refused, and nothing is stored.
        repo.wallet("Bank", 20_000, WalletType.BANK)
        val noTypes = repo.customTotals.create(CustomTotalInput("A", CustomTotalMode.BY_TYPE))
        val noWallets = repo.customTotals.create(CustomTotalInput("B", CustomTotalMode.BY_WALLET))
        assertTrue(noTypes.error() is AppError.Invalid)
        assertTrue(noWallets.error() is AppError.Invalid)
        assertEquals(emptyList<Any>(), repo.customTotals.getAll())

        // An unknown total is zero as well.
        assertEquals(0, value(999))
        assertEquals(0, count(999))
    }

    @Test
    fun totalEqualsSumOfExistingDerivation() = runBlocking {
        repo.populate()
        val everyType = byType("All", *WalletType.entries.toTypedArray())
        val derived = repo.wallets.getAll()
        assertEquals(derived.sumOf { it.balance }, value(everyType))
        assertEquals(derived.size, count(everyType))

        val pair = derived.take(2).map { it.wallet.id }
        val two = byWallet("Two", *pair.toLongArray())
        assertEquals(derived.take(2).sumOf { it.balance }, value(two))

        // Hiding transactions from statistics does not change a wallet's balance, or a total.
        val before = value(everyType)
        for (t in repo.db.backupDao().transactions()) {
            repo.transactions.setExcludedFromStatistics(t.id, true)
        }
        assertEquals(before, value(everyType))
        assertEquals(derived.sumOf { it.balance }, repo.wallets.getAll().sumOf { it.balance })
    }

    @Test
    fun deletingAWalletRemovesItFromByWalletTotals() = runBlocking {
        val a = repo.wallet("A", 10_000)
        val b = repo.wallet("B", 20_000)
        val id = byWallet("Both", a, b)
        assertEquals(30_000, value(id))

        repo.db.openHelper.writableDatabase.execSQL("DELETE FROM wallets WHERE id = $a")

        assertEquals(20_000, value(id))
        assertEquals(1, count(id))
        assertEquals(
            listOf(b),
            repo.db.customTotalDao().getWalletRefs().map { it.walletId },
        )
    }

    @Test
    fun backupRoundTripPreservesTotals() = runBlocking {
        val cash = repo.wallet("Cash", 10_000)
        val bank = repo.wallet("Bank", 20_000, WalletType.BANK)
        repo.wallet("Ipon", 5_000, WalletType.SAVINGS)
        val food = repo.category("Food")
        repo.save(repo.draft(cash, food, 1_500))
        byType("Liquid", WalletType.CASH, WalletType.BANK)
        byWallet("Just bank", bank)
        val hidden = byType("Hidden", WalletType.SAVINGS)
        repo.customTotals.setVisible(hidden, false)
        repo.customTotals.reorder(listOf(hidden, 2, 1))
        val before = repo.customTotals.getAll()
        assertEquals(3, before.size)

        val bytes = ByteArrayOutputStream().also { repo.backups.write(it) }.toByteArray()
        val fresh = TestRepositories()
        try {
            fresh.backups.restore(fresh.backups.prepare(ByteArrayInputStream(bytes)).value())
                .value()

            assertEquals(before, fresh.customTotals.getAll())
            assertEquals(
                repo.db.backupDao().customTotalTypes(),
                fresh.db.backupDao().customTotalTypes(),
            )
            assertEquals(
                repo.db.backupDao().customTotalWallets(),
                fresh.db.backupDao().customTotalWallets(),
            )
            // The document has the array and not the old one.
            val json = JSONObject(document(bytes))
            assertEquals(7, json.getInt("version"))
            assertEquals(3, json.getJSONArray("customTotals").length())
            assertTrue(!json.has("savingsBuckets"))
            // New rows continue after the restored ids.
            val next = fresh.customTotals.create(
                CustomTotalInput("Next", CustomTotalMode.BY_TYPE, types = setOf(WalletType.CASH)),
            ).value()
            assertTrue(next > before.maxOf { it.total.id })
        } finally {
            fresh.db.close()
        }
    }

    @Test
    fun restoreVersion2And3BackupsWithEmptyTotals() = runBlocking {
        val cash = repo.wallet("Cash", 10_000)
        val bank = repo.wallet("Bank", 20_000, WalletType.BANK)
        val food = repo.category("Food")
        repo.save(repo.draft(cash, food, 1_500))
        repo.save(repo.transfer(bank, cash, 2_000, fee = 25))
        val balances = repo.balancesByName()
        byType("Liquid", WalletType.CASH)
        val current = document(ByteArrayOutputStream().also { repo.backups.write(it) }.toByteArray())

        val v3 = JSONObject(current).apply {
            asBeforeSplitWallets()
            put("version", 3)
            remove("customTotals")
            // Before version 5 the flag sat on the transaction, not on its splits.
            val splits = getJSONArray("splits")
            for (i in 0 until splits.length()) splits.getJSONObject(i).remove("excludedFromStatistics")
            val rows = getJSONArray("transactions")
            for (i in 0 until rows.length()) rows.getJSONObject(i).put("excludedFromStatistics", false)
        }
        val v2 = JSONObject(v3.toString()).apply {
            put("version", 2)
            val transactions = getJSONArray("transactions")
            for (i in 0 until transactions.length()) {
                transactions.getJSONObject(i).remove("excludedFromStatistics")
            }
            put(
                "savingsBuckets",
                JSONArray().put(
                    JSONObject().put("id", 1).put("walletId", cash).put("name", "Trip")
                        .put("amount", 500).put("createdAt", 1).put("updatedAt", 1),
                ),
            )
        }

        for (old in listOf(v2, v3)) {
            val target = TestRepositories()
            try {
                // A total that exists before the restore goes with the rest of the data.
                target.wallet("Other", 1)
                target.customTotals.create(
                    CustomTotalInput("Old", CustomTotalMode.BY_WALLET, walletIds = setOf(1)),
                ).value()
                val prepared = target.backups.prepare(
                    ByteArrayInputStream(zip(old.toString())),
                ).value()
                target.backups.restore(prepared).value()

                assertEquals(balances, target.balancesByName())
                assertEquals(emptyList<Any>(), target.customTotals.getAll())
                assertEquals(emptyList<Any>(), target.db.backupDao().customTotalTypes())
                assertEquals(emptyList<Any>(), target.db.backupDao().customTotalWallets())
            } finally {
                target.db.close()
            }
        }
    }

    @Test
    fun duplicateNameRejectedCaseInsensitive() = runBlocking {
        repo.wallet("Cash", 100, WalletType.CASH)
        val first = byType("Liquid", WalletType.CASH)
        val types = setOf(WalletType.CASH)

        for (name in listOf("liquid", "LIQUID", "  Liquid  ")) {
            val result = repo.customTotals.create(
                CustomTotalInput(name, CustomTotalMode.BY_TYPE, types = types),
            )
            assertTrue(name, result.error() is AppError.Invalid)
        }
        assertEquals(1, repo.customTotals.getAll().size)

        val second = byType("Other", WalletType.CASH)
        val rename = repo.customTotals.update(
            second, CustomTotalInput("LiQuId", CustomTotalMode.BY_TYPE, types = types),
        )
        assertTrue(rename.error() is AppError.Invalid)
        // A total may change the case of its own name, and its name is stored trimmed.
        repo.customTotals.update(
            first, CustomTotalInput("  LIQUID  ", CustomTotalMode.BY_TYPE, types = types),
        ).value()
        assertEquals("LIQUID", repo.customTotals.get(first)!!.total.name)

        // Blank and too long names are refused; 40 characters is allowed.
        for (name in listOf("", "   ", "x".repeat(41))) {
            val result = repo.customTotals.create(
                CustomTotalInput(name, CustomTotalMode.BY_TYPE, types = types),
            )
            assertTrue(name, result.error() is AppError.Invalid)
        }
        byType("x".repeat(40), WalletType.CASH)
        Unit
    }

    @Test
    fun onlyTheChosenModesRulesAreStored() = runBlocking {
        val cash = repo.wallet("Cash", 100)
        val id = repo.customTotals.create(
            CustomTotalInput(
                "Mixed", CustomTotalMode.BY_TYPE,
                types = setOf(WalletType.CASH), walletIds = setOf(cash),
            ),
        ).value()
        assertEquals(emptyList<Any>(), repo.db.customTotalDao().getWalletRefs())

        repo.customTotals.update(
            id,
            CustomTotalInput(
                "Mixed", CustomTotalMode.BY_WALLET,
                types = setOf(WalletType.CASH), walletIds = setOf(cash),
            ),
        ).value()
        assertEquals(emptyList<Any>(), repo.db.customTotalDao().getTypes())
        assertEquals(listOf(cash), repo.db.customTotalDao().getWalletRefs().map { it.walletId })

        repo.customTotals.delete(id)
        assertEquals(emptyList<Any>(), repo.db.customTotalDao().getWalletRefs())
    }

    private fun document(archive: ByteArray): String =
        ZipInputStream(ByteArrayInputStream(archive)).use { zip ->
            generateSequence { zip.nextEntry }.first { it.name == BackupFormat.JSON_ENTRY }
            zip.readBytes().toString(Charsets.UTF_8)
        }

    private fun zip(document: String): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use {
            it.putNextEntry(ZipEntry(BackupFormat.JSON_ENTRY))
            it.write(document.toByteArray())
            it.closeEntry()
        }
        return out.toByteArray()
    }
}
