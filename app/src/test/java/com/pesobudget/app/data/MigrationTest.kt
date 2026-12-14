package com.pesobudget.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.repository.CustomTotalInput
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.model.CustomTotalMode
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
            assertFalse(paid.excludedFromStatistics)
            assertEquals(4, db.openHelper.readableDatabase.version)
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
                    id = 7, type = TransactionType.EXPENSE, dateTime = 10, walletId = 1,
                    amount = 25_000, note = "rice", createdAt = 10, updatedAt = 11,
                    excludedFromStatistics = false,
                ),
                db.backupDao().transactions().single(),
            )
            assertEquals(25_000, db.backupDao().splits().single().amount)
            assertEquals(mapOf("Bank" to 1_975_000L), repo.balancesByName())
            assertEquals(4, db.openHelper.readableDatabase.version)
            // The bucket this version held is gone with its table.
            assertFalse("savings_buckets" in tableNames(db))

            repo.transactions.setExcludedFromStatistics(7, true).value()
            assertTrue(db.backupDao().transactions().single().excludedFromStatistics)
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
            assertEquals(4, db.openHelper.readableDatabase.version)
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
            assertTrue(kept.excludedFromStatistics)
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
