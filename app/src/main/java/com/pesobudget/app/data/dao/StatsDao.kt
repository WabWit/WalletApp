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
 * Everything Statistics reads about a period. Income, expenses, the category breakdown and the
 * trend add up splits, and skip the splits hidden from statistics; so a transaction with some
 * splits hidden counts only for the rest. Balance and budget queries elsewhere do not skip them.
 */
@Dao
interface StatsDao {
    /**
     * Income and expenses are the sums of their visible splits. With a wallet filter, each split
     * counts for its own wallet, and a transfer fee belongs to whichever wallet paid it. A transfer has no splits, so it is never hidden.
     */
    @Query(
        """
        SELECT
          COALESCE((SELECT SUM(s.amount) FROM transaction_splits s
            INNER JOIN transactions t ON t.id = s.transactionId
            WHERE t.type = 'INCOME' AND t.dateTime >= :start AND t.dateTime < :end
              AND (:walletId IS NULL OR s.walletId = :walletId)
              AND s.excludedFromStatistics = 0), 0) AS income,
          COALESCE((SELECT SUM(s.amount) FROM transaction_splits s
            INNER JOIN transactions t ON t.id = s.transactionId
            WHERE t.type = 'EXPENSE' AND t.dateTime >= :start AND t.dateTime < :end
              AND (:walletId IS NULL OR s.walletId = :walletId)
              AND s.excludedFromStatistics = 0), 0) AS expense,
          COALESCE((SELECT SUM(t.feeAmount) FROM transactions t
            WHERE t.type = 'TRANSFER' AND t.dateTime >= :start AND t.dateTime < :end
              AND (:walletId IS NULL
                OR (t.feePayer = 'SOURCE' AND t.walletId = :walletId)
                OR (t.feePayer = 'DESTINATION' AND t.toWalletId = :walletId))), 0) AS fees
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
          AND (:walletId IS NULL OR s.walletId = :walletId)
          AND s.excludedFromStatistics = 0
        GROUP BY c.id
        ORDER BY total DESC, c.name
        """,
    )
    fun observeExpenseByCategory(start: Long, end: Long, walletId: Long?): Flow<List<CategoryTotal>>

    /** Income per category, over the visible income splits only; see [observeExpenseByCategory]. */
    @Query(
        """
        SELECT c.id AS categoryId, c.name AS name, c.color AS color, c.icon AS icon,
          SUM(s.amount) AS total
        FROM transaction_splits s
        INNER JOIN transactions t ON t.id = s.transactionId
        INNER JOIN categories c ON c.id = s.categoryId
        WHERE t.type = 'INCOME' AND t.dateTime >= :start AND t.dateTime < :end
          AND (:walletId IS NULL OR s.walletId = :walletId)
          AND s.excludedFromStatistics = 0
        GROUP BY c.id
        ORDER BY total DESC, c.name
        """,
    )
    fun observeIncomeByCategory(start: Long, end: Long, walletId: Long?): Flow<List<CategoryTotal>>

    /** One row per visible income split, for the income trend and the summary figures. */
    @Query(
        """
        SELECT t.dateTime AS dateTime, t.type AS type, s.amount AS amount
        FROM transaction_splits s
        INNER JOIN transactions t ON t.id = s.transactionId
        WHERE t.type = 'INCOME' AND t.dateTime >= :start AND t.dateTime < :end
          AND (:walletId IS NULL OR s.walletId = :walletId)
          AND s.excludedFromStatistics = 0
        """,
    )
    fun observeIncomes(start: Long, end: Long, walletId: Long?): Flow<List<AmountRow>>

    /** One row per visible expense split, for the trend chart. */
    @Query(
        """
        SELECT t.dateTime AS dateTime, t.type AS type, s.amount AS amount
        FROM transaction_splits s
        INNER JOIN transactions t ON t.id = s.transactionId
        WHERE t.type = 'EXPENSE' AND t.dateTime >= :start AND t.dateTime < :end
          AND (:walletId IS NULL OR s.walletId = :walletId)
          AND s.excludedFromStatistics = 0
        """,
    )
    fun observeExpenses(start: Long, end: Long, walletId: Long?): Flow<List<AmountRow>>

    /** How many splits of expenses and income the queries above are skipping. */
    @Query(
        """
        SELECT COUNT(*) FROM transaction_splits s
        INNER JOIN transactions t ON t.id = s.transactionId
        WHERE s.excludedFromStatistics = 1
          AND t.dateTime >= :start AND t.dateTime < :end
          AND (:walletId IS NULL OR s.walletId = :walletId)
        """,
    )
    fun observeHiddenSplitCount(start: Long, end: Long, walletId: Long?): Flow<Int>

    /** The transactions that have at least one split [observeHiddenSplitCount] counts. */
    @Transaction
    @Query(
        """
        SELECT * FROM transactions t
        WHERE EXISTS (SELECT 1 FROM transaction_splits s
            WHERE s.transactionId = t.id AND s.excludedFromStatistics = 1
              AND (:walletId IS NULL OR s.walletId = :walletId))
          AND t.dateTime >= :start AND t.dateTime < :end
        ORDER BY t.dateTime DESC, t.id DESC
        """,
    )
    fun observeHidden(start: Long, end: Long, walletId: Long?): Flow<List<TransactionWithDetails>>
}
