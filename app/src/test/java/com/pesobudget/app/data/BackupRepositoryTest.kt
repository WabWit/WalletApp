package com.pesobudget.app.data

import com.pesobudget.app.data.repository.BackupData
import com.pesobudget.app.data.repository.BackupFormat
import com.pesobudget.app.data.repository.PreparedRestore
import com.pesobudget.app.domain.model.Outcome
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(RobolectricTestRunner::class)
class BackupRepositoryTest {
    private lateinit var repo: TestRepositories

    @Before
    fun open() {
        repo = TestRepositories()
    }

    @After
    fun close() = repo.db.close()

    private suspend fun snapshot(from: TestRepositories = repo): BackupData {
        val dao = from.db.backupDao()
        return BackupData(
            // A backup does not carry "last used" (recents start again after a restore).
            dao.wallets().map { it.copy(lastUsedAt = null) },
            dao.categories().map { it.copy(lastUsedAt = null) },
            dao.tags().map { it.copy(lastUsedAt = null) },
            dao.transactions(), dao.splits(),
            dao.splitTags(), dao.attachments(), dao.budgets(),
        )
    }

    private suspend fun archive(): ByteArray =
        ByteArrayOutputStream().also { repo.backups.write(it) }.toByteArray()

    private suspend fun prepare(
        bytes: ByteArray,
        into: TestRepositories = repo,
    ): Outcome<PreparedRestore> = into.backups.prepare(ByteArrayInputStream(bytes))

    private fun zip(vararg entries: Pair<String, String>): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            for ((name, content) in entries) {
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
        }
        return out.toByteArray()
    }

    private fun stagingLeftovers(): List<File> =
        repo.context.cacheDir.listFiles().orEmpty().filter { it.name.startsWith("restore-") }

    @Test
    fun restoreBringsBackAnIdenticalDatabaseAndIntactReceipts() = runBlocking {
        repo.populate()
        val original = snapshot()
        val balances = repo.balancesByName()
        val bytes = archive()

        // Change everything that can change.
        val extra = repo.wallet("Extra", 1)
        val food = original.categories.first { it.name == "Food" }.id
        repo.save(repo.draft(extra, food, 1))
        repo.transactions.delete(original.attachments.single().transactionId).value()
        repo.store.file(RECEIPT).writeBytes(byteArrayOf(1, 2, 3))
        repo.store.file("receipts/stray.jpg").writeBytes(byteArrayOf(9))

        val prepared = prepare(bytes).value()
        assertEquals(5, prepared.summary.transactions)
        assertEquals(1, prepared.summary.receipts)
        assertEquals(0, prepared.summary.missingReceipts)
        // Preparing alone changes nothing.
        assertEquals(4, repo.db.backupDao().wallets().size)

        repo.backups.restore(prepared).value()
        assertEquals(original, snapshot())
        assertEquals(balances, repo.balancesByName())
        assertArrayEquals(RECEIPT_BYTES, repo.store.file(RECEIPT).readBytes())
        assertFalse(repo.store.file("receipts/stray.jpg").exists())
        assertEquals(emptyList<File>(), stagingLeftovers())
    }

    @Test
    fun restoreWorksOnAnEmptyDevice() = runBlocking {
        repo.populate()
        val original = snapshot()
        val bytes = archive()
        repo.store.receiptsDir.deleteRecursively()

        val fresh = TestRepositories()
        try {
            fresh.backups.restore(prepare(bytes, fresh).value()).value()
            assertEquals(original, snapshot(fresh))
            assertArrayEquals(RECEIPT_BYTES, fresh.store.file(RECEIPT).readBytes())
            // New rows continue after the restored ids.
            assertTrue(fresh.wallet("Next") > original.wallets.maxOf { it.id })
        } finally {
            fresh.db.close()
        }
    }

    @Test
    fun filesThatAreNotBackupsAreRejectedWithoutChanges() = runBlocking {
        repo.populate()
        val original = snapshot()
        val valid = BackupFormat.encode(original, 0)
        val badSplits = original.copy(
            splits = original.splits.map { it.copy(amount = it.amount + 1) },
        )
        val escapingReceipt = original.copy(
            attachments = original.attachments.map { it.copy(localPath = "receipts/../x") },
        )
        val files = listOf(
            "not a zip".toByteArray(),
            zip("other.txt" to "hello"),
            zip("backup.json" to "{}"),
            zip("backup.json" to "{ broken"),
            zip("backup.json" to valid, "receipts/../../evil.jpg" to "x"),
            zip("backup.json" to BackupFormat.encode(badSplits, 0)),
            zip("backup.json" to BackupFormat.encode(escapingReceipt, 0)),
            zip("backup.json" to valid.replaceVersion(0)),
            zip("backup.json" to valid.replaceVersion(BackupFormat.VERSION + 1)),
        )
        files.forEachIndexed { index, bytes ->
            assertTrue("file $index was accepted", prepare(bytes) is Outcome.Failure)
        }
        assertEquals(original, snapshot())
        assertEquals(emptyList<File>(), stagingLeftovers())
    }

    private fun String.replaceVersion(version: Int): String {
        val current = "\"version\":${BackupFormat.VERSION}"
        assertTrue(current in this)
        return replace(current, "\"version\":$version")
    }

    @Test
    fun theDocumentRoundTripsEveryField() = runBlocking {
        repo.populate()
        val original = snapshot()
        val (decoded, createdAt) = BackupFormat.decode(BackupFormat.encode(original, 42))
        assertEquals(original, decoded)
        assertEquals(42, createdAt)
    }
}
