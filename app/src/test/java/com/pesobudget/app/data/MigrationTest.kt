package com.pesobudget.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.repository.CustomTotalInput
import com.pesobudget.app.data.repository.PresetInput
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CustomTotalMode
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.model.TransactionType
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Updating the app over an older database keeps everything in it.
 *
 * The app itself is not started: it opens the database in the background as it starts, which
 * can create a current one before the old one is in place.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class MigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun delete() {
        context.deleteDatabase(AppDatabase.NAME)
    }

    /** A database as an older app created it, from the schema exported then. */
    private fun createDatabase(version: Int, fill: SQLiteDatabase.() -> Unit) {
        // Unit tests run from the module directory.
        val schema = JSONObject(
            File("schemas/${AppDatabase::class.java.name}/$version.json").readText(),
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
            db.version = version
            db.fill()
        }
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

    @Test
    fun updatingFromVersion1KeepsDataAndEndsAtTheCurrentVersion() = runBlocking {
        createDatabase(1) {
            execSQL(
                "INSERT INTO wallets (id, name, type, initialBalance, color, icon, " +
                    "isArchived, sortOrder, createdAt) VALUES " +
                    "(1, 'Bank', 'BANK', 2000000, 1, 'bank', 0, 0, 5), " +
                    "(2, 'Card', 'DEBT', -300000, 1, 'card', 0, 1, 6)",
            )
            execSQL(
                "INSERT INTO transactions (id, type, dateTime, walletId, toWalletId, amount, " +
                    "feeAmount, feePayer, note, createdAt, updatedAt) VALUES " +
                    "(1, 'TRANSFER', 10, 1, 2, 100000, 1500, 'SOURCE', 'paid', 10, 10)",
            )
        }

        // The builder the app itself uses; Room checks the migrated tables as it opens them.
        val db = AppDatabase.create(context)
        try {
            val repo = TestRepositories(db)
            assertEquals(
                mapOf("Bank" to 1_898_500L, "Card" to -200_000L),
                repo.balancesByName(),
            )
            val paid = db.backupDao().transactions().single()
            assertEquals("paid", paid.note)
            assertEquals(7, db.openHelper.readableDatabase.version)
            assertFalse("savings_buckets" in tableNames(db))

            val summary = repo.wallets.getAll().summary()
            assertEquals(1_898_500, summary.available)
            assertEquals(0, summary.savings)
        } finally {
            db.close()
        }
    }

    @Test
    fun updatingFromVersion2KeepsDataAndShowsEveryTransaction() = runBlocking {
        createDatabase(2) {
            execSQL(
                "INSERT INTO wallets (id, name, type, initialBalance, color, icon, " +
                    "isArchived, sortOrder, createdAt) VALUES " +
                    "(1, 'Bank', 'BANK', 2000000, 1, 'bank', 0, 0, 5)",
            )
            execSQL(
                "INSERT INTO categories (id, name, type, icon, color, isArchived, sortOrder) " +
                    "VALUES (1, 'Food', 'EXPENSE', 'food', 1, 0, 0)",
            )
            execSQL(
                "INSERT INTO transactions (id, type, dateTime, walletId, toWalletId, amount, " +
                    "feeAmount, feePayer, note, createdAt, updatedAt) VALUES " +
                    "(7, 'EXPENSE', 10, 1, NULL, 25000, 0, 'SOURCE', 'rice', 10, 11)",
            )
            execSQL(
                "INSERT INTO transaction_splits (id, transactionId, categoryId, amount, " +
                    "note, sortOrder) VALUES (3, 7, 1, 25000, NULL, 0)",
            )
            execSQL(
                "INSERT INTO savings_buckets (id, walletId, name, amount, createdAt, " +
                    "updatedAt) VALUES (4, 1, 'Emergency', 1000000, 20, 21)",
            )
        }

        val db = AppDatabase.create(context)
        try {
            val repo = TestRepositories(db)
            assertEquals(
                TransactionEntity(
                    id = 7, type = TransactionType.EXPENSE, dateTime = 10, walletId = null,
                    amount = 25_000, note = "rice", createdAt = 10, updatedAt = 11,
                ),
                db.backupDao().transactions().single(),
            )
            assertEquals(25_000, db.backupDao().splits().single().amount)
            // The wallet moved down to the split.
            assertEquals(1L, db.backupDao().splits().single().walletId)
            assertFalse(db.backupDao().splits().single().excludedFromStatistics)
            assertEquals(mapOf("Bank" to 1_975_000L), repo.balancesByName())
            assertEquals(7, db.openHelper.readableDatabase.version)
            // The bucket this version held is gone with its table.
            assertFalse("savings_buckets" in tableNames(db))

            repo.transactions.setExcludedFromStatistics(7, true).value()
            assertTrue(db.backupDao().splits().single().excludedFromStatistics)
            assertEquals(mapOf("Bank" to 1_975_000L), repo.balancesByName())
        } finally {
            db.close()
        }
    }

    @Test
    fun updatingFromVersion3DropsBucketsAndKeepsWalletsAndTransactions() = runBlocking {
        createDatabase(3) {
            execSQL(
                "INSERT INTO wallets (id, name, type, initialBalance, color, icon, " +
                    "isArchived, sortOrder, createdAt) VALUES " +
                    "(1, 'Bank', 'BANK', 2000000, 1, 'bank', 0, 0, 5), " +
                    "(2, 'Ipon', 'SAVINGS', 500000, 1, 'pig', 0, 1, 6)",
            )
            execSQL(
                "INSERT INTO categories (id, name, type, icon, color, isArchived, sortOrder) " +
                    "VALUES (1, 'Food', 'EXPENSE', 'food', 1, 0, 0)",
            )
            execSQL(
                "INSERT INTO transactions (id, type, dateTime, walletId, toWalletId, amount, " +
                    "feeAmount, feePayer, note, createdAt, updatedAt, excludedFromStatistics) " +
                    "VALUES (7, 'EXPENSE', 10, 1, NULL, 25000, 0, 'SOURCE', 'rice', 10, 11, 1)",
            )
            execSQL(
                "INSERT INTO transaction_splits (id, transactionId, categoryId, amount, " +
                    "note, sortOrder) VALUES (3, 7, 1, 25000, NULL, 0)",
            )
            execSQL(
                "INSERT INTO savings_buckets (id, walletId, name, amount, createdAt, " +
                    "updatedAt) VALUES (4, 1, 'Emergency', 1000000, 20, 21)",
            )
            assertTrue("savings_buckets" in tableNames(this))
        }

        val db = AppDatabase.create(context)
        try {
            val repo = TestRepositories(db)
            assertEquals(7, db.openHelper.readableDatabase.version)
            assertFalse("savings_buckets" in tableNames(db))
            assertTrue(
                tableNames(db).containsAll(
                    setOf("custom_totals", "custom_total_types", "custom_total_wallets"),
                ),
            )
            assertEquals(emptyList<Any>(), repo.customTotals.getAll())
            assertEquals(
                mapOf("Bank" to 1_975_000L, "Ipon" to 500_000L),
                repo.balancesByName(),
            )
            val kept = db.backupDao().transactions().single()
            assertEquals("rice", kept.note)
            // The flag the transaction had is now on its only split.
            assertTrue(db.backupDao().splits().single().excludedFromStatistics)
            assertEquals(25_000, db.backupDao().splits().single().amount)
            assertEquals(listOf("Bank", "Ipon"), db.backupDao().wallets().map { it.name })
            val summary = repo.wallets.getAll().summary()
            assertEquals(1_975_000, summary.available)
            assertEquals(500_000, summary.savings)

            // The new tables work on an upgraded database.
            val total = repo.customTotals.create(
                CustomTotalInput(
                    "Everything", CustomTotalMode.BY_TYPE,
                    types = setOf(WalletType.BANK, WalletType.SAVINGS),
                ),
            ).value()
            assertEquals(2_475_000, repo.customTotals.totalValue(total))
        } finally {
            db.close()
        }
    }

    @Test
    fun migration4To5CopiesTransactionFlagToAllSplits() = runBlocking {
        createDatabase(4) {
            execSQL(
                "INSERT INTO wallets (id, name, type, initialBalance, color, icon, " +
                    "isArchived, sortOrder, createdAt) VALUES " +
                    "(1, 'Bank', 'BANK', 2000000, 1, 'bank', 0, 0, 5), " +
                    "(2, 'Cash', 'CASH', 100000, 1, 'cash', 0, 1, 6)",
            )
            execSQL(
                "INSERT INTO categories (id, name, type, icon, color, isArchived, sortOrder) " +
                    "VALUES (1, 'Food', 'EXPENSE', 'food', 1, 0, 0), " +
                    "(2, 'Bills', 'EXPENSE', 'bills', 1, 0, 1), " +
                    "(3, 'Salary', 'INCOME', 'pay', 1, 0, 0)",
            )
            execSQL("INSERT INTO tags (id, categoryId, name) VALUES (1, 1, 'lunch')")
            val columns = "(id, type, dateTime, walletId, toWalletId, amount, feeAmount, " +
                "feePayer, note, createdAt, updatedAt, excludedFromStatistics)"
            execSQL(
                "INSERT INTO transactions $columns VALUES " +
                    // Hidden, with two splits.
                    "(7, 'EXPENSE', 10, 1, NULL, 25000, 0, 'SOURCE', 'split', 10, 11, 1), " +
                    // Shown.
                    "(8, 'EXPENSE', 20, 1, NULL, 4000, 0, 'SOURCE', 'shown', 20, 21, 0), " +
                    // Hidden income.
                    "(9, 'INCOME', 30, 2, NULL, 90000, 0, 'SOURCE', 'pay', 30, 31, 1), " +
                    // A transfer, which has no splits.
                    "(10, 'TRANSFER', 40, 1, 2, 5000, 100, 'SOURCE', 'move', 40, 41, 0), " +
                    // Created and deleted again: ids up to here have been used.
                    "(20, 'EXPENSE', 50, 1, NULL, 1, 0, 'SOURCE', NULL, 50, 51, 0)",
            )
            execSQL("DELETE FROM transactions WHERE id = 20")
            execSQL(
                "INSERT INTO transaction_splits (id, transactionId, categoryId, amount, " +
                    "note, sortOrder) VALUES (3, 7, 1, 10000, 'rice', 0), " +
                    "(4, 7, 2, 15000, NULL, 1), (5, 8, 1, 4000, NULL, 0), " +
                    "(6, 9, 3, 90000, NULL, 0)",
            )
            execSQL("INSERT INTO split_tag_cross_ref (splitId, tagId) VALUES (3, 1)")
            execSQL(
                "INSERT INTO attachments (id, transactionId, localPath, mimeType, createdAt) " +
                    "VALUES (1, 7, 'receipts/a.jpg', 'image/jpeg', 12)",
            )
        }

        val db = AppDatabase.create(context)
        try {
            val repo = TestRepositories(db)
            val sqlite = db.openHelper.readableDatabase
            assertEquals(7, sqlite.version)

            // Every split has the flag its transaction had; nothing else about it changed.
            assertEquals(
                mapOf(3L to true, 4L to true, 5L to false, 6L to true),
                db.backupDao().splits().associate { it.id to it.excludedFromStatistics },
            )
            assertEquals(
                listOf(10_000L, 15_000L, 4_000L, 90_000L),
                db.backupDao().splits().map { it.amount },
            )
            assertEquals("rice", db.backupDao().splits().first { it.id == 3L }.note)

            // The transactions, their children and their wallets are all still there.
            assertEquals(
                listOf(7L, 8L, 9L, 10L),
                db.backupDao().transactions().map { it.id },
            )
            assertEquals(
                TransactionEntity(
                    id = 10, type = TransactionType.TRANSFER, dateTime = 40, walletId = 1,
                    toWalletId = 2, amount = 5_000, feeAmount = 100, note = "move",
                    createdAt = 40, updatedAt = 41,
                ),
                db.backupDao().transactions().last(),
            )
            assertEquals(listOf(3L to 1L), db.backupDao().splitTags().map { it.splitId to it.tagId })
            assertEquals(listOf(7L), db.backupDao().attachments().map { it.transactionId })

            // The column is gone from transactions, with its indices and foreign keys kept.
            val columnNames = sqlite.query("PRAGMA table_info(`transactions`)").use { c ->
                generateSequence { if (c.moveToNext()) c.getString(1) else null }.toList()
            }
            assertFalse("excludedFromStatistics" in columnNames)
            val indexNames = sqlite.query(
                "SELECT name FROM sqlite_master WHERE type = 'index' AND tbl_name = 'transactions'",
            ).use { c -> generateSequence { if (c.moveToNext()) c.getString(0) else null }.toSet() }
            assertTrue(
                indexNames.toString(),
                indexNames.containsAll(
                    setOf(
                        "index_transactions_dateTime", "index_transactions_walletId",
                        "index_transactions_toWalletId", "index_transactions_type_dateTime",
                    ),
                ),
            )
            val foreignKeys = sqlite.query("PRAGMA foreign_key_list(`transactions`)").use { c ->
                generateSequence { if (c.moveToNext()) c.getString(2) to c.getString(6) else null }
                    .toList()
            }
            assertEquals(listOf("wallets" to "RESTRICT", "wallets" to "RESTRICT"), foreignKeys)

            // Ids already handed out are not handed out again, and the new table works.
            val food = db.backupDao().categories().first { it.name == "Food" }.id
            val next = repo.save(repo.draft(1, food, 100))
            assertEquals(21L, next)
            // Cascades from a transaction to its splits still work after the rebuild.
            repo.transactions.delete(7).value()
            assertEquals(listOf(5L, 6L), db.backupDao().splits().map { it.id }.take(2))
            assertEquals(3, db.backupDao().splits().size)
            assertEquals(emptyList<Any>(), db.backupDao().attachments())
            assertEquals(emptyList<Any>(), db.backupDao().splitTags())
        } finally {
            db.close()
        }
    }

    @Test
    fun migration5To6AddsPresetTablesAndKeepsEverything() = runBlocking {
        createDatabase(5) {
            execSQL(
                "INSERT INTO wallets (id, name, type, initialBalance, color, icon, " +
                    "isArchived, sortOrder, createdAt) VALUES " +
                    "(1, 'Bank', 'BANK', 2000000, 1, 'bank', 0, 0, 5), " +
                    "(2, 'Cash', 'CASH', 100000, 1, 'cash', 0, 1, 6)",
            )
            execSQL(
                "INSERT INTO categories (id, name, type, icon, color, isArchived, sortOrder) " +
                    "VALUES (1, 'Food', 'EXPENSE', 'food', 1, 0, 0)",
            )
            execSQL("INSERT INTO tags (id, categoryId, name) VALUES (1, 1, 'lunch')")
            execSQL(
                "INSERT INTO transactions (id, type, dateTime, walletId, toWalletId, amount, " +
                    "feeAmount, feePayer, note, createdAt, updatedAt) VALUES " +
                    "(7, 'EXPENSE', 10, 1, NULL, 25000, 0, 'SOURCE', 'rice', 10, 11), " +
                    "(8, 'TRANSFER', 20, 1, 2, 5000, 100, 'DESTINATION', NULL, 20, 21)",
            )
            execSQL(
                "INSERT INTO transaction_splits (id, transactionId, categoryId, amount, " +
                    "note, sortOrder, excludedFromStatistics) VALUES (3, 7, 1, 25000, 'rice', 0, 1)",
            )
            execSQL("INSERT INTO split_tag_cross_ref (splitId, tagId) VALUES (3, 1)")
        }

        val db = AppDatabase.create(context)
        try {
            val repo = TestRepositories(db)
            assertEquals(7, db.openHelper.readableDatabase.version)
            assertTrue(
                tableNames(db).containsAll(
                    setOf("transaction_presets", "preset_splits", "preset_split_tag_cross_ref"),
                ),
            )
            assertTrue(db.presetDao().getAll().isEmpty())

            // Nothing that was there changed.
            assertEquals(listOf("Bank", "Cash"), db.backupDao().wallets().map { it.name })
            assertEquals(listOf(7L, 8L), db.backupDao().transactions().map { it.id })
            val split = db.backupDao().splits().single()
            assertEquals(25_000L, split.amount)
            assertTrue(split.excludedFromStatistics)
            assertEquals(1, db.backupDao().splitTags().size)
            assertEquals(
                mapOf("Bank" to 1_970_000L, "Cash" to 104_900L),
                repo.balancesByName(),
            )

            // The new tables work on an upgraded database, and enforce what they should.
            val id = repo.presets.createPreset(
                PresetInput(
                    "Lunch", TransactionType.EXPENSE, 1, amount = 25_000,
                    splits = listOf(SplitDraft(1, 25_000, tagIds = setOf(1), excludedFromStatistics = true)),
                ),
            ).value()
            assertTrue(repo.presets.get(id)!!.splits.single().split.excludedFromStatistics)
            assertTrue(repo.wallets.delete(1).error() is AppError.Invalid)
            assertTrue(repo.categories.delete(1).error() is AppError.CategoryInUse)
        } finally {
            db.close()
        }
    }

    private fun tableNames(db: AppDatabase): Set<String> = tableNames(db.openHelper.readableDatabase)

    private fun tableNames(db: androidx.sqlite.db.SupportSQLiteDatabase): Set<String> =
        db.query("SELECT name FROM sqlite_master WHERE type = 'table'").use { cursor ->
            generateSequence { if (cursor.moveToNext()) cursor.getString(0) else null }.toSet()
        }

    private fun tableNames(db: SQLiteDatabase): Set<String> =
        db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { cursor ->
            generateSequence { if (cursor.moveToNext()) cursor.getString(0) else null }.toSet()
        }

    private companion object {
        const val TABLE = "\${TABLE_NAME}"
    }
}
