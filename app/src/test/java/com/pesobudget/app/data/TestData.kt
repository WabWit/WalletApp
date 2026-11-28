package com.pesobudget.app.data

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.SplitEntity
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType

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
        val id = transactionDao().insert(
            TransactionEntity(
                type = type, dateTime = dateTime, walletId = walletId, toWalletId = toWalletId,
                amount = amount, feeAmount = fee, feePayer = payer, createdAt = 0, updatedAt = 0,
            ),
        )
        if (categoryId != null) {
            transactionDao().insertSplit(
                SplitEntity(transactionId = id, categoryId = categoryId, amount = amount),
            )
        }
        return id
    }
}
