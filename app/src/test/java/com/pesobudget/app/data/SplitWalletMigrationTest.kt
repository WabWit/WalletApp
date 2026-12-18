package com.pesobudget.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.data.database.AppDatabase
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Version 7 gives each split its own wallet. The old database is made from the schema exported
 * for version 6, then opened by the app's own builder, which runs the migration.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SplitWalletMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun delete() {
        context.deleteDatabase(AppDatabase.NAME)
    }

    private fun createVersion6(fill: SQLiteDatabase.() -> Unit) {
        val schema = JSONObject(
            File("schemas/${AppDatabase::class.java.name}/6.json").readText(),
        ).getJSONObject("database")
        val file = context.getDatabasePath(AppDatabase.NAME)
        file.parentFile!!.mkdirs()
        assertFalse("A database is already there", file.exists())
        SQLiteDatabase.openOrCreateDatabase(file, null).use { db ->
            for (entity in schema.getJSONArray("entities").objects()) {
                val table = entity.getString("tableName")
                db.execSQL(entity.getString("createSql").replace(TABLE, table))
                for (index in entity.optJSONArray("indices")?.objects().orEmpty()) {
                    db.execSQL(index.getString("createSql").replace(TABLE, table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (i in 0 until setup.length()) db.execSQL(setup.getString(i))
            db.version = 6
            db.fill()
        }
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

    /** Two wallets, an expense with two splits, an income, a transfer, and a preset. */
    private fun SQLiteDatabase.fillLedger() {
        execSQL(
            "INSERT INTO wallets (id, name, type, initialBalance, color, icon, isArchived, " +
                "sortOrder, createdAt) VALUES " +
                "(1, 'Cash', 'CASH', 100000, 1, 'cash', 0, 0, 5), " +
                "(2, 'Bank', 'BANK', 500000, 1, 'bank', 0, 1, 6)",
        )
        execSQL(
            "INSERT INTO categories (id, name, type, icon, color, isArchived, sortOrder) VALUES " +
                "(1, 'Food', 'EXPENSE', 'food', 1, 0, 0), (2, 'Pay', 'INCOME', 'pay', 1, 0, 0)",
        )
        execSQL("INSERT INTO tags (id, categoryId, name) VALUES (1, 1, 'lunch')")
        execSQL(
            "INSERT INTO transactions (id, type, dateTime, walletId, toWalletId, amount, " +
                "feeAmount, feePayer, note, createdAt, updatedAt) VALUES " +
                "(7, 'EXPENSE', 10, 1, NULL, 25000, 0, 'SOURCE', 'rice', 10, 11), " +
                "(8, 'INCOME', 20, 2, NULL, 90000, 0, 'SOURCE', NULL, 20, 21), " +
                "(9, 'TRANSFER', 30, 2, 1, 5000, 100, 'DESTINATION', 'move', 30, 31)",
        )
        execSQL(
            "INSERT INTO transaction_splits (id, transactionId, categoryId, amount, note, " +
                "sortOrder, excludedFromStatistics) VALUES " +
                "(3, 7, 1, 10000, 'a', 0, 0), (4, 7, 1, 15000, NULL, 1, 1), " +
                "(5, 8, 2, 90000, NULL, 0, 0)",
        )
        execSQL("INSERT INTO split_tag_cross_ref (splitId, tagId) VALUES (3, 1)")
        execSQL(
            "INSERT INTO attachments (id, transactionId, localPath, mimeType, createdAt) " +
                "VALUES (1, 7, 'receipts/a.jpg', 'image/jpeg', 12)",
        )
        execSQL(
            "INSERT INTO transaction_presets (id, name, type, walletId, toWalletId, amount, " +
                "feeAmount, feePayer, note, sortOrder, createdAt, updatedAt) VALUES " +
                "(1, 'Lunch', 'EXPENSE', 2, NULL, 500, 0, 'SOURCE', NULL, 0, 1, 1)",
        )
        execSQL(
            "INSERT INTO preset_splits (id, presetId, categoryId, amount, note, " +
                "excludedFromStatistics, sortOrder) VALUES (1, 1, 1, 300, NULL, 0, 0), " +
                "(2, 1, 1, 200, NULL, 1, 1)",
        )
        execSQL("INSERT INTO preset_split_tag_cross_ref (presetSplitId, tagId) VALUES (2, 1)")
    }

    @Test
    fun migrationBackfillsSplitWalletFromTransactionWallet() = runBlocking {
        createVersion6 { fillLedger() }

        val db = AppDatabase.create(context)
        try {
            val repo = TestRepositories(db)
            assertEquals(7, db.openHelper.readableDatabase.version)

            // Every split starts in the wallet its transaction was in.
            assertEquals(
                mapOf(3L to 1L, 4L to 1L, 5L to 2L),
                db.backupDao().splits().associate { it.id to it.walletId },
            )
            assertEquals(
                mapOf(1L to 2L, 2L to 2L),
                db.backupDao().presetSplits().associate { it.id to it.walletId },
            )

            // Nothing else about them moved, and no balance changed.
            assertEquals(listOf(10_000L, 15_000L, 90_000L), db.backupDao().splits().map { it.amount })
            assertEquals(
                listOf(false, true, false),
                db.backupDao().splits().map { it.excludedFromStatistics },
            )
            assertEquals(
                // The transfer sends 5,000 from Bank; Cash receives it less the 100 fee it pays.
                mapOf("Cash" to 100_000L - 25_000L + 4_900L, "Bank" to 500_000L + 90_000L - 5_000L),
                repo.balancesByName(),
            )
            assertEquals(listOf(3L to 1L), db.backupDao().splitTags().map { it.splitId to it.tagId })
            assertEquals(listOf(2L to 1L), db.backupDao().presetSplitTags().map { it.presetSplitId to it.tagId })
            assertEquals(listOf(7L), db.backupDao().attachments().map { it.transactionId })

            // The wallet is a real foreign key now, and indexed.
            val sqlite = db.openHelper.readableDatabase
            for (table in listOf("transaction_splits", "preset_splits")) {
                val references = sqlite.query("PRAGMA foreign_key_list(`$table`)").use { c ->
                    generateSequence { if (c.moveToNext()) c.getString(2) to c.getString(3) else null }
                        .toList()
                }
                assertTrue(table + references, "wallets" to "walletId" in references)
                val indices = sqlite.query(
                    "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = '$table'",
                ).use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toSet() }
                assertTrue(indices.toString(), "index_${table}_walletId" in indices)
            }

            // New rows keep counting after the old ids.
            val food = 1L
            val id = repo.save(repo.draft(1, food, 100))
            assertTrue(repo.db.backupDao().splits().maxOf { it.id } > 5)
            assertTrue(id > 9)
        } finally {
            db.close()
        }
    }

    @Test
    fun migrationNullsTransactionWalletForNonTransfers() = runBlocking {
        createVersion6 { fillLedger() }

        val db = AppDatabase.create(context)
        try {
            val rows = db.backupDao().transactions().associateBy { it.id }
            // An expense and income have their wallets on their splits now.
            assertNull(rows.getValue(7).walletId)
            assertNull(rows.getValue(8).walletId)
            // A transfer keeps its source and destination.
            assertEquals(2L, rows.getValue(9).walletId)
            assertEquals(1L, rows.getValue(9).toWalletId)
            assertEquals(100L, rows.getValue(9).feeAmount)
            assertEquals(listOf(7L, 8L, 9L), rows.keys.toList())
            assertEquals("rice", rows.getValue(7).note)
            assertEquals(25_000L, rows.getValue(7).amount)

            // The column may be empty, and its other indices and keys are as they were.
            val sqlite = db.openHelper.readableDatabase
            val notNull = sqlite.query("PRAGMA table_info(`transactions`)").use { c ->
                generateSequence { if (c.moveToNext()) c.getString(1) to c.getInt(3) else null }.toMap()
            }
            assertEquals(0, notNull.getValue("walletId"))
            val indices = sqlite.query(
                "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'transactions'",
            ).use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toSet() }
            assertTrue(
                indices.toString(),
                indices.containsAll(
                    setOf(
                        "index_transactions_dateTime", "index_transactions_walletId",
                        "index_transactions_toWalletId", "index_transactions_type_dateTime",
                    ),
                ),
            )
            val foreignKeys = sqlite.query("PRAGMA foreign_key_list(`transactions`)").use { c ->
                generateSequence { if (c.moveToNext()) c.getString(3) else null }.toSet()
            }
            assertEquals(setOf("walletId", "toWalletId"), foreignKeys)
        } finally {
            db.close()
        }
    }

    private companion object {
        const val TABLE = "\${TABLE_NAME}"
    }
}
