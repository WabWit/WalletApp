package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Embedded
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.domain.money.BalanceTotals
import com.pesobudget.app.domain.money.WalletBalance
import kotlinx.coroutines.flow.Flow

/** A wallet with the six aggregates the balance formula needs and its earmarked total. */
data class WalletWithTotals(
    @Embedded val wallet: WalletEntity,
    val income: Long,
    val expense: Long,
    val outSourcePays: Long,
    val outDestinationPays: Long,
    val incoming: Long,
    val incomingFees: Long,
    /** SUM(amount) of the savings buckets on this wallet. No part of the balance. */
    val earmarked: Long,
)

fun WalletWithTotals.derivedBalance(): Long = WalletBalance.derive(
    wallet.initialBalance,
    BalanceTotals(income, expense, outSourcePays, outDestinationPays, incoming, incomingFees),
)

/** One aggregate per line of the balance formula; [WalletBalance.derive] combines them. */
private const val WALLETS_WITH_TOTALS = """
    SELECT w.*,
      (SELECT COALESCE(SUM(amount), 0) FROM transactions
        WHERE walletId = w.id AND type = 'INCOME') AS income,
      (SELECT COALESCE(SUM(amount), 0) FROM transactions
        WHERE walletId = w.id AND type = 'EXPENSE') AS expense,
      (SELECT COALESCE(SUM(amount + feeAmount), 0) FROM transactions
        WHERE walletId = w.id AND type = 'TRANSFER' AND feePayer = 'SOURCE') AS outSourcePays,
      (SELECT COALESCE(SUM(amount), 0) FROM transactions
        WHERE walletId = w.id AND type = 'TRANSFER' AND feePayer = 'DESTINATION')
        AS outDestinationPays,
      (SELECT COALESCE(SUM(amount), 0) FROM transactions
        WHERE toWalletId = w.id AND type = 'TRANSFER') AS incoming,
      (SELECT COALESCE(SUM(feeAmount), 0) FROM transactions
        WHERE toWalletId = w.id AND type = 'TRANSFER' AND feePayer = 'DESTINATION')
        AS incomingFees,
      (SELECT COALESCE(SUM(amount), 0) FROM savings_buckets WHERE walletId = w.id) AS earmarked
    FROM wallets w
    ORDER BY w.sortOrder, w.id
"""

@Dao
interface WalletDao {
    @Query(WALLETS_WITH_TOTALS)
    fun observeWithTotals(): Flow<List<WalletWithTotals>>

    @Query(WALLETS_WITH_TOTALS)
    suspend fun getWithTotals(): List<WalletWithTotals>

    @Query("SELECT * FROM wallets ORDER BY sortOrder, id")
    suspend fun getAll(): List<WalletEntity>

    @Query("SELECT * FROM wallets WHERE id = :id")
    suspend fun getById(id: Long): WalletEntity?

    @Query("SELECT * FROM wallets WHERE name = :name LIMIT 1")
    suspend fun findByName(name: String): WalletEntity?

    @Query("SELECT COALESCE(MAX(sortOrder), -1) + 1 FROM wallets")
    suspend fun nextSortOrder(): Int

    @Insert
    suspend fun insert(wallet: WalletEntity): Long

    @Update
    suspend fun update(wallet: WalletEntity)

    @Query("UPDATE wallets SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun setSortOrder(id: Long, sortOrder: Int)

    @Query("UPDATE wallets SET isArchived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)
}
