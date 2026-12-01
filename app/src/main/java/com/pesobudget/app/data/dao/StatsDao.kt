package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import com.pesobudget.app.data.entity.TransactionWithDetails
import kotlinx.coroutines.flow.Flow

data class PeriodTotals(val income: Long, val expense: Long, val fees: Long) {
    val net: Long get() = income - expense
}

data class CategoryTotal(
    val categoryId: Long,
    val name: String,
    val color: Long,
    val icon: String,
    val total: Long,
)

/**
 * Everything Statistics reads about a period. The totals and chart queries skip transactions
 * hidden from statistics; balance and budget queries elsewhere do not.
 */
@Dao
interface StatsDao {
    /** With a wallet filter, a transfer fee belongs to whichever wallet paid it. */
    @Query(
        """
        SELECT
          COALESCE(SUM(CASE WHEN type = 'INCOME'
            AND (:walletId IS NULL OR walletId = :walletId) THEN amount ELSE 0 END), 0) AS income,
          COALESCE(SUM(CASE WHEN type = 'EXPENSE'
            AND (:walletId IS NULL OR walletId = :walletId) THEN amount ELSE 0 END), 0) AS expense,
          COALESCE(SUM(CASE WHEN type = 'TRANSFER'
            AND (:walletId IS NULL
              OR (feePayer = 'SOURCE' AND walletId = :walletId)
              OR (feePayer = 'DESTINATION' AND toWalletId = :walletId))
            THEN feeAmount ELSE 0 END), 0) AS fees
        FROM transactions
        WHERE dateTime >= :start AND dateTime < :end AND excludedFromStatistics = 0
        """,
    )
    fun observeTotals(start: Long, end: Long, walletId: Long?): Flow<PeriodTotals>

    @Query(
        """
        SELECT c.id AS categoryId, c.name AS name, c.color AS color, c.icon AS icon,
          SUM(s.amount) AS total
        FROM transaction_splits s
        INNER JOIN transactions t ON t.id = s.transactionId
        INNER JOIN categories c ON c.id = s.categoryId
        WHERE t.type = 'EXPENSE' AND t.dateTime >= :start AND t.dateTime < :end
          AND (:walletId IS NULL OR t.walletId = :walletId)
          AND t.excludedFromStatistics = 0
        GROUP BY c.id
        ORDER BY total DESC, c.name
        """,
    )
    fun observeExpenseByCategory(start: Long, end: Long, walletId: Long?): Flow<List<CategoryTotal>>

    @Query(
        """
        SELECT dateTime, type, amount FROM transactions
        WHERE type = 'EXPENSE' AND dateTime >= :start AND dateTime < :end
          AND (:walletId IS NULL OR walletId = :walletId)
          AND excludedFromStatistics = 0
        """,
    )
    fun observeExpenses(start: Long, end: Long, walletId: Long?): Flow<List<AmountRow>>

    /** How many expenses and income the queries above are skipping. */
    @Query(
        """
        SELECT COUNT(*) FROM transactions
        WHERE excludedFromStatistics = 1 AND type IN ('EXPENSE', 'INCOME')
          AND dateTime >= :start AND dateTime < :end
          AND (:walletId IS NULL OR walletId = :walletId)
        """,
    )
    fun observeHiddenCount(start: Long, end: Long, walletId: Long?): Flow<Int>

    /** The transactions [observeHiddenCount] counts, newest first. */
    @Transaction
    @Query(
        """
        SELECT * FROM transactions
        WHERE excludedFromStatistics = 1 AND type IN ('EXPENSE', 'INCOME')
          AND dateTime >= :start AND dateTime < :end
          AND (:walletId IS NULL OR walletId = :walletId)
        ORDER BY dateTime DESC, id DESC
        """,
    )
    fun observeHidden(start: Long, end: Long, walletId: Long?): Flow<List<TransactionWithDetails>>
}
