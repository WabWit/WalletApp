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
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

/**
 * Version 8 adds "last used" to wallets, categories, tags and presets. The old database is made
 * from the schema exported for version 7, then opened by the app's own builder.
 */
@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RecentsMigrationTest {
    private val context: Context = ApplicationProvider.getApplicationContext()

    private val tables = listOf("wallets", "categories", "tags", "transaction_presets")

    @After
    fun delete() {
        context.deleteDatabase(AppDatabase.NAME)
    }

    private fun JSONArray.objects() = List(length()) { getJSONObject(it) }

    private fun createVersion7() {
        val schema = JSONObject(
            File("schemas/${AppDatabase::class.java.name}/7.json").readText(),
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
            db.version = 7
            db.execSQL(
                "INSERT INTO wallets (id, name, type, initialBalance, color, icon, isArchived, " +
                    "sortOrder, createdAt) VALUES (1, 'Cash', 'CASH', 100000, 1, 'cash', 0, 0, 5)",
            )
            db.execSQL(
                "INSERT INTO categories (id, name, type, icon, color, isArchived, sortOrder) " +
                    "VALUES (1, 'Food', 'EXPENSE', 'food', 1, 0, 0)",
            )
            db.execSQL("INSERT INTO tags (id, categoryId, name) VALUES (1, 1, 'lunch')")
            db.execSQL(
                "INSERT INTO transaction_presets (id, name, type, walletId, toWalletId, amount, " +
                    "feeAmount, feePayer, note, sortOrder, createdAt, updatedAt) VALUES " +
                    "(1, 'Lunch', 'EXPENSE', 1, NULL, 500, 0, 'SOURCE', NULL, 0, 1, 1)",
            )
        }
    }

    @Test
    fun migrationAddsLastUsedAtColumnToAllFourTables() = runBlocking {
        createVersion7()

        val db = AppDatabase.create(context)
        try {
            assertEquals(8, db.openHelper.readableDatabase.version)
            for (table in tables) {
                // table_info: name is column 1, notnull is column 3.
                val column = db.openHelper.readableDatabase.query("PRAGMA table_info(`$table`)").use { c ->
                    generateSequence { if (c.moveToNext()) c.getString(1) to c.getInt(3) else null }
                        .toMap()
                }
                assertEquals("$table: $column", 0, column["lastUsedAt"])
            }

            // Everything that was there is still there, and nothing counts as used yet.
            assertEquals("Cash", db.walletDao().getById(1)!!.name)
            assertNull(db.walletDao().getById(1)!!.lastUsedAt)
            assertNull(db.categoryDao().getById(1)!!.lastUsedAt)
            assertNull(db.tagDao().getById(1)!!.lastUsedAt)
            assertNull(db.presetDao().getById(1)!!.preset.lastUsedAt)
        } finally {
            db.close()
        }
    }

    @Test
    fun lastUsedAtSurvivesRestart() = runBlocking {
        createVersion7()

        val first = AppDatabase.create(context)
        try {
            first.walletDao().markUsed(listOf(1L), 111)
            first.categoryDao().markUsed(listOf(1L), 222)
            first.tagDao().markUsed(listOf(1L), 333)
            first.presetDao().markUsed(1L, 444)
        } finally {
            first.close()
        }

        // A new database object over the same file, as after the app is started again.
        val second = AppDatabase.create(context)
        try {
            assertEquals(111L, second.walletDao().getById(1)!!.lastUsedAt)
            assertEquals(222L, second.categoryDao().getById(1)!!.lastUsedAt)
            assertEquals(333L, second.tagDao().getById(1)!!.lastUsedAt)
            assertEquals(444L, second.presetDao().getById(1)!!.preset.lastUsedAt)
        } finally {
            second.close()
        }
    }

    private companion object {
        const val TABLE = "\${TABLE_NAME}"
    }
}
