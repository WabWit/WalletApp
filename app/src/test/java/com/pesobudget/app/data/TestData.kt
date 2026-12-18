package com.pesobudget.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.SplitEntity
import com.pesobudget.app.data.entity.toLedgerEntry
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import org.json.JSONObject

/** Builders for database tests. Nothing here ships in the app. */
object TestData {
    fun database(): AppDatabase = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Context>(),
        AppDatabase::class.java,
    ).allowMainThreadQueries().build()

    suspend fun AppDatabase.wallet(
        name: String,
        initial: Long = 0,
        type: WalletType = WalletType.CASH,
    ): Long = walletDao().insert(
        WalletEntity(
            name = name, type = type, initialBalance = initial,
            color = 0xFF00AA00, icon = "wallet", createdAt = 0,
        ),
    )

    suspend fun AppDatabase.category(name: String, type: CategoryType = CategoryType.EXPENSE): Long =
        categoryDao().insert(
            CategoryEntity(name = name, type = type, icon = "category", color = 0xFFAA0000),
        )

    suspend fun AppDatabase.rawTransaction(
        type: TransactionType,
        walletId: Long,
        amount: Long,
        toWalletId: Long? = null,
        fee: Long = 0,
        payer: FeePayer = FeePayer.SOURCE,
        dateTime: Long = 0,
        categoryId: Long? = null,
    ): Long {
        val transfer = type == TransactionType.TRANSFER
        // An expense or income has the wallet of its one split; only a transfer has its own.
        val id = transactionDao().insert(
            TransactionEntity(
                type = type, dateTime = dateTime, walletId = walletId.takeIf { transfer },
                toWalletId = toWalletId, amount = amount, feeAmount = fee, feePayer = payer,
                createdAt = 0, updatedAt = 0,
            ),
        )
        if (!transfer) {
            transactionDao().insertSplit(
                SplitEntity(
                    transactionId = id,
                    categoryId = categoryId ?: anyCategory(type),
                    walletId = walletId,
                    amount = amount,
                ),
            )
        }
        return id
    }

    /** A category of the right kind for a split that does not care which. */
    private suspend fun AppDatabase.anyCategory(type: TransactionType): Long {
        val kind = if (type == TransactionType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
        return categoryDao().findByName(kind, "Any")?.id ?: category("Any", kind)
    }

    /** What every transaction does to the wallets, as the pure balance function sees it. */
    suspend fun AppDatabase.ledgerEntries(): List<com.pesobudget.app.domain.money.LedgerEntry> {
        val splits = backupDao().splits().groupBy { it.transactionId }
        return backupDao().transactions().map { it.toLedgerEntry(splits[it.id].orEmpty()) }
    }
}

/**
 * Turns a version 7 document into what an older app wrote: the wallet on each expense or income
 * (the one its splits had), and none on the splits or the preset splits.
 */
fun JSONObject.asBeforeSplitWallets(): JSONObject {
    val splits = getJSONArray("splits")
    val first = mutableMapOf<Long, Pair<Int, Long>>()
    for (i in 0 until splits.length()) {
        val split = splits.getJSONObject(i)
        val owner = split.getLong("transactionId")
        val order = split.getInt("sortOrder")
        val seen = first[owner]
        if (seen == null || order < seen.first) first[owner] = order to split.getLong("walletId")
    }
    for (i in 0 until splits.length()) splits.getJSONObject(i).remove("walletId")
    val transactions = getJSONArray("transactions")
    for (i in 0 until transactions.length()) {
        val row = transactions.getJSONObject(i)
        if (row.isNull("walletId")) row.put("walletId", first.getValue(row.getLong("id")).second)
    }
    val presets = optJSONArray("presets")
    if (presets != null) {
        for (i in 0 until presets.length()) {
            val own = presets.getJSONObject(i).getJSONArray("splits")
            for (j in 0 until own.length()) own.getJSONObject(j).remove("walletId")
        }
    }
    return this
}
