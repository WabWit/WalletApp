package com.pesobudget.app.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Every expense and income has at least one split; the splits sum to its amount. Each split
 * has its own wallet: that is the wallet the money leaves (expense) or arrives in (income).
 */
@Entity(
    tableName = "transaction_splits",
    foreignKeys = [
        ForeignKey(
            entity = TransactionEntity::class,
            parentColumns = ["id"],
            childColumns = ["transactionId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = WalletEntity::class,
            parentColumns = ["id"],
            childColumns = ["walletId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("transactionId"), Index("categoryId"), Index("walletId")],
)
data class SplitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val transactionId: Long,
    val categoryId: Long,
    /** The wallet this split's amount comes out of or goes into. */
    val walletId: Long,
    val amount: Long,
    val note: String? = null,
    val sortOrder: Int = 0,
    /**
     * Left out of Statistics totals and charts. Balances, budgets and custom totals still
     * count it. A transaction can have some splits hidden and others shown.
     */
    @ColumnInfo(defaultValue = "0") val excludedFromStatistics: Boolean = false,
)
