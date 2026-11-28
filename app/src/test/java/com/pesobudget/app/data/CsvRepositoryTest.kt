package com.pesobudget.app.data

import com.pesobudget.app.data.repository.CsvPreview
import com.pesobudget.app.data.repository.ImportMode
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

@RunWith(RobolectricTestRunner::class)
class CsvRepositoryTest {
    private lateinit var repo: TestRepositories

    @Before
    fun open() {
        repo = TestRepositories()
    }

    @After
    fun close() = repo.db.close()

    private suspend fun export(from: TestRepositories = repo): String =
        ByteArrayOutputStream().also { from.csv.export(it) }.toString("UTF-8")

    private suspend fun preview(text: String, into: TestRepositories = repo): CsvPreview =
        into.csv.preview(ByteArrayInputStream(text.toByteArray()))

    private val header =
        "date,time,type,wallet,to_wallet,amount,fee,fee_payer," +
            "category,split_amount,split_note,tags,note\n"

    @Test
    fun replacingWithOwnExportKeepsBalancesAndRows() = runBlocking {
        repo.populate()
        val balances = repo.balancesByName()
        val csv = export()
        val preview = preview(csv)
        assertTrue(preview.parsed.errors.toString(), preview.canImport)
        assertEquals(5, preview.existingCount)

        val result = repo.csv.import(preview.parsed.transactions, ImportMode.REPLACE)
        assertEquals(5, result.imported)
        assertEquals(5, result.removed)
        assertEquals(balances, repo.balancesByName())
        assertEquals(csv, export())
        // CSV carries no images, so the replaced transactions' receipts are gone.
        assertFalse(repo.store.file(RECEIPT).exists())
    }

    @Test
    fun mergingOwnExportAddsNothing() = runBlocking {
        repo.populate()
        val preview = preview(export())
        assertEquals(0, preview.newCount)
        val result = repo.csv.import(preview.parsed.transactions, ImportMode.MERGE)
        assertEquals(0, result.imported)
        assertEquals(5, result.skipped)
        assertEquals(5, repo.db.backupDao().transactions().size)
        assertTrue(repo.store.file(RECEIPT).exists())
    }

    @Test
    fun importIntoMatchingWalletsReproducesBalances() = runBlocking {
        repo.populate()
        val balances = repo.balancesByName()
        val initials = repo.db.walletDao().getAll().map { it.name to it.initialBalance }
        val csv = export()

        val other = TestRepositories()
        try {
            initials.forEach { (name, initial) -> other.wallet(name, initial) }
            val preview = preview(csv, other)
            assertEquals(emptyList<String>(), preview.missing.wallets)
            assertEquals(3, preview.missing.categories.size)
            other.csv.import(preview.parsed.transactions, ImportMode.MERGE)
            assertEquals(balances, other.balancesByName())
            assertEquals(csv, export(other))
        } finally {
            other.db.close()
        }
    }

    @Test
    fun badRowsAreReportedByLineAndNothingChanges() = runBlocking {
        repo.populate()
        val before = export()
        val preview = preview(
            header +
                "2026-11-01,10:00,EXPENSE,Cash,,10.00,,,Food,10.00,,,ok\n" +
                "2026-13-01,10:00,EXPENSE,Cash,,10.00,,,Food,10.00,,,bad date\n" +
                "2026-11-01,10:00,TRANSFER,Cash,cash,10.00,0,SOURCE,,,,,same wallet\n",
        )
        assertFalse(preview.canImport)
        assertEquals(listOf(3, 4), preview.parsed.errors.map { it.line })
        assertEquals(before, export())
    }

    @Test
    fun textThatIsNotUtf8IsRejected() = runBlocking {
        val preview = repo.csv.preview(ByteArrayInputStream(byteArrayOf(0x64, 0xC3.toByte(), 0x28)))
        assertFalse(preview.canImport)
        assertTrue(preview.parsed.errors.single().message.contains("UTF-8"))
    }

    @Test
    fun anArchivedWalletLeftWithMoneyIsRestored() = runBlocking {
        val old = repo.wallet("Old")
        repo.wallets.archive(old).value()
        val preview = preview(
            header + "2026-11-01,10:00,INCOME,old,,10.00,,,Gift,10.00,,,\n",
        )
        val result = repo.csv.import(preview.parsed.transactions, ImportMode.MERGE)
        assertEquals(listOf("Old"), result.unarchivedWallets)
        assertEquals(1_000, repo.balance(old))
        assertFalse(repo.wallets.get(old)!!.wallet.isArchived)
    }
}
