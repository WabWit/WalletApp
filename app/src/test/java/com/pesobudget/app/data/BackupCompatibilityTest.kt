package com.pesobudget.app.data

import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * `pre-debt-backup.json` is a backup in the format written before debt wallets existed. It
 * must always restore, with the same balances. Do not regenerate it from newer code.
 */
@RunWith(RobolectricTestRunner::class)
class BackupCompatibilityTest {
    private lateinit var repo: TestRepositories

    private val document: String =
        javaClass.classLoader!!.getResource("pre-debt-backup.json")!!.readText()

    @Before
    fun open() {
        repo = TestRepositories()
    }

    @After
    fun close() = repo.db.close()

    private fun archive(): ByteArray {
        val out = ByteArrayOutputStream()
        ZipOutputStream(out).use { zip ->
            zip.putNextEntry(ZipEntry("backup.json"))
            zip.write(document.toByteArray())
            zip.closeEntry()
            zip.putNextEntry(ZipEntry(RECEIPT))
            zip.write(RECEIPT_BYTES)
            zip.closeEntry()
        }
        return out.toByteArray()
    }

    private suspend fun restore() {
        val prepared = repo.backups.prepare(ByteArrayInputStream(archive())).value()
        repo.backups.restore(prepared).value()
    }

    @Test
    fun anOlderBackupRestoresWithTheSameBalancesAndReceipts() = runBlocking {
        restore()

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
        assertArrayEquals(RECEIPT_BYTES, repo.store.file(RECEIPT).readBytes())
    }

    @Test
    fun backingUpTheRestoredDataWritesTheSameDocument() = runBlocking {
        restore()

        val out = ByteArrayOutputStream()
        repo.backups.write(out)
        val written = ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            generateSequence { zip.nextEntry }.first { it.name == "backup.json" }
            zip.readBytes().toString(Charsets.UTF_8)
        }

        // Only the time of writing differs, plus what versions 3 to 7 added: custom totals, the
        // flag, which every split of an old backup gets as false, an empty list of presets, and
        // the wallet, which moves from each expense and income down to its splits.
        val original = plain(JSONObject(document))
        val transactions = (original.getValue("transactions") as List<*>).map { it as Map<*, *> }
        val walletOf = transactions.associate { it["id"] to it["walletId"] }
        val splits = (original.getValue("splits") as List<*>)
            .map {
                (it as Map<*, *>) + mapOf(
                    "excludedFromStatistics" to false,
                    "walletId" to walletOf[it["transactionId"]],
                )
            }
        val upgraded = original + mapOf(
            "version" to 7L,
            "customTotals" to emptyList<Any?>(),
            "presets" to emptyList<Any?>(),
            "transactions" to transactions.map {
                if (it["type"] == "TRANSFER") it else it + ("walletId" to null)
            },
            "splits" to splits,
        )
        assertEquals(upgraded - "createdAt", plain(JSONObject(written)) - "createdAt")
    }

    private fun plain(json: JSONObject): Map<String, Any?> =
        json.keys().asSequence().associateWith { value(json.get(it)) }

    private fun value(raw: Any?): Any? = when (raw) {
        is JSONObject -> plain(raw)
        is JSONArray -> List(raw.length()) { value(raw.get(it)) }
        is Number -> raw.toLong()
        JSONObject.NULL -> null
        else -> raw
    }
}
