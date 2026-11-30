package com.pesobudget.app.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.SavingsBucketEntity
import com.pesobudget.app.data.repository.summary
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

/** Updating the app over a version 1 database keeps everything in it. */
@RunWith(RobolectricTestRunner::class)
class MigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    @After
    fun delete() {
        context.deleteDatabase(AppDatabase.NAME)
    }

    /** The database as version 1 of the app created it, from the schema exported then. */
    private fun createVersion1(fill: SQLiteDatabase.() -> Unit) {
        // Unit tests run from the module directory.
        val schema = JSONObject(
            File("schemas/${AppDatabase::class.java.name}/1.json").readText(),
        ).getJSONObject("database")
        val file = context.getDatabasePath(AppDatabase.NAME)
        file.parentFile!!.mkdirs()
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
            db.version = 1
            db.fill()
        }
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

    @Test
    fun updatingFromVersion1KeepsDataAndAddsAnEmptyBucketTable() = runBlocking {
        createVersion1 {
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
            assertEquals("paid", db.backupDao().transactions().single().note)
            assertEquals(emptyList<SavingsBucketEntity>(), db.backupDao().savingsBuckets())
            assertEquals(2, db.openHelper.readableDatabase.version)

            repo.buckets.create(1, "Emergency", 1_000_000).value()
            val summary = repo.wallets.getAll().summary()
            assertEquals(898_500, summary.available)
            assertEquals(1_000_000, summary.savings)
        } finally {
            db.close()
        }
    }

    private companion object {
        const val TABLE = "\${TABLE_NAME}"
    }
}
