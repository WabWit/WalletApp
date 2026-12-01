package com.pesobudget.app.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.money.LedgerEntry

@Entity(
    tableName = "transactions",
    foreignKeys = [
        ForeignKey(
            entity = WalletEntity::class,
            parentColumns = ["id"],
            childColumns = ["walletId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = WalletEntity::class,
            parentColumns = ["id"],
            childColumns = ["toWalletId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index("dateTime"),
        Index("walletId"),
        Index("toWalletId"),
        Index(value = ["type", "dateTime"]),
    ],
)
data class TransactionEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val type: TransactionType,
    /** Epoch milliseconds. */
    val dateTime: Long,
    val walletId: Long,
    val toWalletId: Long? = null,
    val amount: Long,
    @ColumnInfo(defaultValue = "0") val feeAmount: Long = 0,
    @ColumnInfo(defaultValue = "'SOURCE'") val feePayer: FeePayer = FeePayer.SOURCE,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
    /** Left out of Statistics totals and charts. Balances and budgets still count it. */
    @ColumnInfo(defaultValue = "0") val excludedFromStatistics: Boolean = false,
)

fun TransactionEntity.toLedgerEntry(): LedgerEntry =
    LedgerEntry(type, walletId, toWalletId, amount, feeAmount, feePayer)
