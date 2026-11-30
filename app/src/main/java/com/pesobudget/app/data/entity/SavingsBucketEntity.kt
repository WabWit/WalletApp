package com.pesobudget.app.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * A named reservation of part of a wallet's balance. No money moves: it has no transaction
 * and never changes a balance.
 */
@Entity(
    tableName = "savings_buckets",
    foreignKeys = [
        ForeignKey(
            entity = WalletEntity::class,
            parentColumns = ["id"],
            childColumns = ["walletId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["walletId"]), Index(value = ["walletId", "name"], unique = true)],
)
data class SavingsBucketEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val walletId: Long,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    /** Centavos, always above zero. */
    val amount: Long,
    val createdAt: Long,
    val updatedAt: Long,
)
