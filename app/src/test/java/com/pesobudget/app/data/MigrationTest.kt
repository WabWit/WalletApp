package com.pesobudget.app.data

import android.app.Application
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.SavingsBucketEntity
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.repository.summary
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
    fun updatingFromVersion1KeepsDataAndAddsAnEmptyBucketTable() = runBlocking {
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
            assertEquals(emptyList<SavingsBucketEntity>(), db.backupDao().savingsBuckets())
            assertEquals(3, db.openHelper.readableDatabase.version)

            repo.buckets.create(1, "Emergency", 1_000_000).value()
            val summary = repo.wallets.getAll().summary()
            assertEquals(898_500, summary.available)
            assertEquals(1_000_000, summary.savings)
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
            assertEquals(
                listOf(SavingsBucketEntity(4, 1, "Emergency", 1_000_000, 20, 21)),
                db.backupDao().savingsBuckets(),
            )
            assertEquals(mapOf("Bank" to 1_975_000L), repo.balancesByName())
            assertEquals(3, db.openHelper.readableDatabase.version)

            repo.transactions.setExcludedFromStatistics(7, true).value()
            assertTrue(db.backupDao().transactions().single().excludedFromStatistics)
            assertEquals(mapOf("Bank" to 1_975_000L), repo.balancesByName())
        } finally {
            db.close()
        }
    }

    private companion object {
        const val TABLE = "\${TABLE_NAME}"
    }
}
