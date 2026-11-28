package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Query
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
        WHERE dateTime >= :start AND dateTime < :end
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
        """,
    )
    fun observeExpenses(start: Long, end: Long, walletId: Long?): Flow<List<AmountRow>>
}
