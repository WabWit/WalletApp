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

/** A wallet with the six aggregates the balance formula needs. */
data class WalletWithTotals(
    @Embedded val wallet: WalletEntity,
    val income: Long,
    val expense: Long,
    val outSourcePays: Long,
    val outDestinationPays: Long,
    val incoming: Long,
    val incomingFees: Long,
)

fun WalletWithTotals.derivedBalance(): Long = WalletBalance.derive(
    wallet.initialBalance,
    BalanceTotals(income, expense, outSourcePays, outDestinationPays, incoming, incomingFees),
)

/**
 * One aggregate per line of the balance formula; [WalletBalance.derive] combines them. Income
 * and expenses are summed over splits, each in its own wallet; a transfer has no splits and
 * moves money between the wallets on the transaction itself.
 */
private const val WALLETS_WITH_TOTALS = """
    SELECT w.*,
      (SELECT COALESCE(SUM(s.amount), 0) FROM transaction_splits s
        INNER JOIN transactions t ON t.id = s.transactionId
        WHERE s.walletId = w.id AND t.type = 'INCOME') AS income,
      (SELECT COALESCE(SUM(s.amount), 0) FROM transaction_splits s
        INNER JOIN transactions t ON t.id = s.transactionId
        WHERE s.walletId = w.id AND t.type = 'EXPENSE') AS expense,
      (SELECT COALESCE(SUM(amount + feeAmount), 0) FROM transactions
        WHERE walletId = w.id AND type = 'TRANSFER' AND feePayer = 'SOURCE') AS outSourcePays,
      (SELECT COALESCE(SUM(amount), 0) FROM transactions
        WHERE walletId = w.id AND type = 'TRANSFER' AND feePayer = 'DESTINATION')
        AS outDestinationPays,
      (SELECT COALESCE(SUM(amount), 0) FROM transactions
        WHERE toWalletId = w.id AND type = 'TRANSFER') AS incoming,
      (SELECT COALESCE(SUM(feeAmount), 0) FROM transactions
        WHERE toWalletId = w.id AND type = 'TRANSFER' AND feePayer = 'DESTINATION')
        AS incomingFees
    FROM wallets w
    ORDER BY w.sortOrder, w.id
"""

@Dao
interface WalletDao {
    @Query(WALLETS_WITH_TOTALS)
    fun observeWithTotals(): Flow<List<WalletWithTotals>>

    @Query(WALLETS_WITH_TOTALS)
    suspend fun getWithTotals(): List<WalletWithTotals>

    /** Every wallet, archived included, to follow as it changes. */
    @Query("SELECT * FROM wallets ORDER BY sortOrder, id")
    fun observeEntities(): Flow<List<WalletEntity>>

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

    /** Transactions that move money in or out of the wallet: transfers, and splits. */
    @Query(
        "SELECT (SELECT COUNT(*) FROM transactions WHERE walletId = :id OR toWalletId = :id) + " +
            "(SELECT COUNT(DISTINCT transactionId) FROM transaction_splits WHERE walletId = :id)",
    )
    suspend fun transactionCount(id: Long): Int

    @Query("DELETE FROM wallets WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE wallets SET lastUsedAt = :at WHERE id IN (:ids)")
    suspend fun markUsed(ids: Collection<Long>, at: Long)

    @Query("UPDATE wallets SET isArchived = :archived WHERE id = :id")
    suspend fun setArchived(id: Long, archived: Boolean)
}
