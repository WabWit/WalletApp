package com.pesobudget.app.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.money.LedgerEntry
import com.pesobudget.app.domain.money.WalletAmount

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
    /**
     * A transfer's source wallet. Null for an expense or income, whose wallets are the ones
     * on its splits.
     */
    val walletId: Long?,
    val toWalletId: Long? = null,
    val amount: Long,
    @ColumnInfo(defaultValue = "0") val feeAmount: Long = 0,
    @ColumnInfo(defaultValue = "'SOURCE'") val feePayer: FeePayer = FeePayer.SOURCE,
    val note: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

/** The balance effect of this transaction, given its [splits] (none for a transfer). */
fun TransactionEntity.toLedgerEntry(splits: List<SplitEntity>): LedgerEntry = LedgerEntry(
    type, walletId, toWalletId, amount, feeAmount, feePayer,
    legs = splits.map { WalletAmount(it.walletId, it.amount) },
)

fun TransactionWithDetails.toLedgerEntry(): LedgerEntry =
    transaction.toLedgerEntry(splits.map { it.split })
