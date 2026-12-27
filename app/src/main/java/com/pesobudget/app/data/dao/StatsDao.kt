package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Transaction
import com.pesobudget.app.data.entity.TransactionWithDetails
import kotlinx.coroutines.flow.Flow

data class PeriodTotals(val income: Long, val expense: Long, val fees: Long) {
    val net: Long get() = income - expense
}

/** How many visible income and expense splits a period has. */
data class SplitCounts(val incomeCount: Int, val expenseCount: Int) {
    val total: Int get() = incomeCount + expenseCount
}

data class CategoryTotal(
    val categoryId: Long,
    val name: String,
    val color: Long,
    val icon: String,
    val total: Long,
)

/**
 * Everything Statistics reads about a period. Every query takes the same filter arguments: a
 * wallet, categories, tags and the types to include. A count of 0 means that list is not
 * filtering, and the include flags are 1 or 0; the lists are then not looked at. A split passes
 * only when it passes every filter that is set.
 *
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
              AND (:categoryCount = 0 OR s.categoryId IN (:categoryIds))
              AND (:tagCount = 0 OR EXISTS (SELECT 1 FROM split_tag_cross_ref x
                WHERE x.splitId = s.id AND x.tagId IN (:tagIds)))
              AND (:searchPattern = '' OR t.note LIKE :searchPattern ESCAPE '\'
                OR s.note LIKE :searchPattern ESCAPE '\'
                OR EXISTS (SELECT 1 FROM categories sc WHERE sc.id = s.categoryId
                  AND sc.name LIKE :searchPattern ESCAPE '\')
                OR EXISTS (SELECT 1 FROM split_tag_cross_ref sx
                  INNER JOIN tags sg ON sg.id = sx.tagId
                  WHERE sx.splitId = s.id AND sg.name LIKE :searchPattern ESCAPE '\')
                OR EXISTS (SELECT 1 FROM wallets sw WHERE sw.id = s.walletId
                  AND sw.name LIKE :searchPattern ESCAPE '\')
                OR (:amountDigits <> ''
                  AND printf('%d.%02d', s.amount / 100, s.amount % 100) LIKE '%' || :amountDigits || '%'))
              AND (:amountMin IS NULL OR s.amount >= :amountMin)
              AND (:amountMax IS NULL OR s.amount <= :amountMax)
              AND :includeIncome = 1
              AND s.excludedFromStatistics = 0), 0) AS income,
          COALESCE((SELECT SUM(s.amount) FROM transaction_splits s
            INNER JOIN transactions t ON t.id = s.transactionId
            WHERE t.type = 'EXPENSE' AND t.dateTime >= :start AND t.dateTime < :end
              AND (:walletId IS NULL OR s.walletId = :walletId)
              AND (:categoryCount = 0 OR s.categoryId IN (:categoryIds))
              AND (:tagCount = 0 OR EXISTS (SELECT 1 FROM split_tag_cross_ref x
                WHERE x.splitId = s.id AND x.tagId IN (:tagIds)))
              AND (:searchPattern = '' OR t.note LIKE :searchPattern ESCAPE '\'
                OR s.note LIKE :searchPattern ESCAPE '\'
                OR EXISTS (SELECT 1 FROM categories sc WHERE sc.id = s.categoryId
                  AND sc.name LIKE :searchPattern ESCAPE '\')
                OR EXISTS (SELECT 1 FROM split_tag_cross_ref sx
                  INNER JOIN tags sg ON sg.id = sx.tagId
                  WHERE sx.splitId = s.id AND sg.name LIKE :searchPattern ESCAPE '\')
                OR EXISTS (SELECT 1 FROM wallets sw WHERE sw.id = s.walletId
                  AND sw.name LIKE :searchPattern ESCAPE '\')
                OR (:amountDigits <> ''
                  AND printf('%d.%02d', s.amount / 100, s.amount % 100) LIKE '%' || :amountDigits || '%'))
              AND (:amountMin IS NULL OR s.amount >= :amountMin)
              AND (:amountMax IS NULL OR s.amount <= :amountMax)
              AND :includeExpense = 1
              AND s.excludedFromStatistics = 0), 0) AS expense,
          COALESCE((SELECT SUM(t.feeAmount) FROM transactions t
            WHERE t.type = 'TRANSFER' AND t.dateTime >= :start AND t.dateTime < :end
              AND :includeFees = 1
              AND (:walletId IS NULL
                OR (t.feePayer = 'SOURCE' AND t.walletId = :walletId)
                OR (t.feePayer = 'DESTINATION' AND t.toWalletId = :walletId))), 0) AS fees
        """,
    )
    fun observeTotals(
        start: Long,
        end: Long,
        walletId: Long?,
        categoryCount: Int,
        categoryIds: List<Long>,
        tagCount: Int,
        tagIds: List<Long>,
        searchPattern: String,
        amountDigits: String,
        amountMin: Long?,
        amountMax: Long?,
        includeIncome: Int,
        includeExpense: Int,
        includeFees: Int,
    ): Flow<PeriodTotals>

    /** Every visible split of the period, whatever a filter would leave out. */
    @Query(
        """
        SELECT
          (SELECT COUNT(*) FROM transaction_splits s
            INNER JOIN transactions t ON t.id = s.transactionId
            WHERE t.type = 'INCOME' AND t.dateTime >= :start AND t.dateTime < :end
              AND s.excludedFromStatistics = 0) AS incomeCount,
          (SELECT COUNT(*) FROM transaction_splits s
            INNER JOIN transactions t ON t.id = s.transactionId
            WHERE t.type = 'EXPENSE' AND t.dateTime >= :start AND t.dateTime < :end
              AND s.excludedFromStatistics = 0) AS expenseCount
        """,
    )
    fun observeSplitCounts(start: Long, end: Long): Flow<SplitCounts>

    @Query(
        """
        SELECT c.id AS categoryId, c.name AS name, c.color AS color, c.icon AS icon,
          SUM(s.amount) AS total
        FROM transaction_splits s
        INNER JOIN transactions t ON t.id = s.transactionId
        INNER JOIN categories c ON c.id = s.categoryId
        WHERE t.type = 'EXPENSE' AND t.dateTime >= :start AND t.dateTime < :end
          AND (:walletId IS NULL OR s.walletId = :walletId)
          AND (:categoryCount = 0 OR s.categoryId IN (:categoryIds))
          AND (:tagCount = 0 OR EXISTS (SELECT 1 FROM split_tag_cross_ref x
            WHERE x.splitId = s.id AND x.tagId IN (:tagIds)))
          AND (:searchPattern = '' OR t.note LIKE :searchPattern ESCAPE '\'
            OR s.note LIKE :searchPattern ESCAPE '\'
            OR EXISTS (SELECT 1 FROM categories sc WHERE sc.id = s.categoryId
              AND sc.name LIKE :searchPattern ESCAPE '\')
            OR EXISTS (SELECT 1 FROM split_tag_cross_ref sx
              INNER JOIN tags sg ON sg.id = sx.tagId
              WHERE sx.splitId = s.id AND sg.name LIKE :searchPattern ESCAPE '\')
            OR EXISTS (SELECT 1 FROM wallets sw WHERE sw.id = s.walletId
              AND sw.name LIKE :searchPattern ESCAPE '\')
            OR (:amountDigits <> ''
              AND printf('%d.%02d', s.amount / 100, s.amount % 100) LIKE '%' || :amountDigits || '%'))
          AND (:amountMin IS NULL OR s.amount >= :amountMin)
          AND (:amountMax IS NULL OR s.amount <= :amountMax)
          AND :includeExpense = 1
          AND s.excludedFromStatistics = 0
        GROUP BY c.id
        ORDER BY total DESC, c.name
        """,
    )
    fun observeExpenseByCategory(
        start: Long,
        end: Long,
        walletId: Long?,
        categoryCount: Int,
        categoryIds: List<Long>,
        tagCount: Int,
        tagIds: List<Long>,
        searchPattern: String,
        amountDigits: String,
        amountMin: Long?,
        amountMax: Long?,
        includeExpense: Int,
    ): Flow<List<CategoryTotal>>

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
          AND (:categoryCount = 0 OR s.categoryId IN (:categoryIds))
          AND (:tagCount = 0 OR EXISTS (SELECT 1 FROM split_tag_cross_ref x
            WHERE x.splitId = s.id AND x.tagId IN (:tagIds)))
          AND (:searchPattern = '' OR t.note LIKE :searchPattern ESCAPE '\'
            OR s.note LIKE :searchPattern ESCAPE '\'
            OR EXISTS (SELECT 1 FROM categories sc WHERE sc.id = s.categoryId
              AND sc.name LIKE :searchPattern ESCAPE '\')
            OR EXISTS (SELECT 1 FROM split_tag_cross_ref sx
              INNER JOIN tags sg ON sg.id = sx.tagId
              WHERE sx.splitId = s.id AND sg.name LIKE :searchPattern ESCAPE '\')
            OR EXISTS (SELECT 1 FROM wallets sw WHERE sw.id = s.walletId
              AND sw.name LIKE :searchPattern ESCAPE '\')
            OR (:amountDigits <> ''
              AND printf('%d.%02d', s.amount / 100, s.amount % 100) LIKE '%' || :amountDigits || '%'))
          AND (:amountMin IS NULL OR s.amount >= :amountMin)
          AND (:amountMax IS NULL OR s.amount <= :amountMax)
          AND :includeIncome = 1
          AND s.excludedFromStatistics = 0
        GROUP BY c.id
        ORDER BY total DESC, c.name
        """,
    )
    fun observeIncomeByCategory(
        start: Long,
        end: Long,
        walletId: Long?,
        categoryCount: Int,
        categoryIds: List<Long>,
        tagCount: Int,
        tagIds: List<Long>,
        searchPattern: String,
        amountDigits: String,
        amountMin: Long?,
        amountMax: Long?,
        includeIncome: Int,
    ): Flow<List<CategoryTotal>>

    /** One row per visible income split, for the income trend and the summary figures. */
    @Query(
        """
        SELECT t.dateTime AS dateTime, t.type AS type, s.amount AS amount
        FROM transaction_splits s
        INNER JOIN transactions t ON t.id = s.transactionId
        WHERE t.type = 'INCOME' AND t.dateTime >= :start AND t.dateTime < :end
          AND (:walletId IS NULL OR s.walletId = :walletId)
          AND (:categoryCount = 0 OR s.categoryId IN (:categoryIds))
          AND (:tagCount = 0 OR EXISTS (SELECT 1 FROM split_tag_cross_ref x
            WHERE x.splitId = s.id AND x.tagId IN (:tagIds)))
          AND (:searchPattern = '' OR t.note LIKE :searchPattern ESCAPE '\'
            OR s.note LIKE :searchPattern ESCAPE '\'
            OR EXISTS (SELECT 1 FROM categories sc WHERE sc.id = s.categoryId
              AND sc.name LIKE :searchPattern ESCAPE '\')
            OR EXISTS (SELECT 1 FROM split_tag_cross_ref sx
              INNER JOIN tags sg ON sg.id = sx.tagId
              WHERE sx.splitId = s.id AND sg.name LIKE :searchPattern ESCAPE '\')
            OR EXISTS (SELECT 1 FROM wallets sw WHERE sw.id = s.walletId
              AND sw.name LIKE :searchPattern ESCAPE '\')
            OR (:amountDigits <> ''
              AND printf('%d.%02d', s.amount / 100, s.amount % 100) LIKE '%' || :amountDigits || '%'))
          AND (:amountMin IS NULL OR s.amount >= :amountMin)
          AND (:amountMax IS NULL OR s.amount <= :amountMax)
          AND :includeIncome = 1
          AND s.excludedFromStatistics = 0
        """,
    )
    fun observeIncomes(
        start: Long,
        end: Long,
        walletId: Long?,
        categoryCount: Int,
        categoryIds: List<Long>,
        tagCount: Int,
        tagIds: List<Long>,
        searchPattern: String,
        amountDigits: String,
        amountMin: Long?,
        amountMax: Long?,
        includeIncome: Int,
    ): Flow<List<AmountRow>>

    /** One row per visible expense split, for the trend chart. */
    @Query(
        """
        SELECT t.dateTime AS dateTime, t.type AS type, s.amount AS amount
        FROM transaction_splits s
        INNER JOIN transactions t ON t.id = s.transactionId
        WHERE t.type = 'EXPENSE' AND t.dateTime >= :start AND t.dateTime < :end
          AND (:walletId IS NULL OR s.walletId = :walletId)
          AND (:categoryCount = 0 OR s.categoryId IN (:categoryIds))
          AND (:tagCount = 0 OR EXISTS (SELECT 1 FROM split_tag_cross_ref x
            WHERE x.splitId = s.id AND x.tagId IN (:tagIds)))
          AND (:searchPattern = '' OR t.note LIKE :searchPattern ESCAPE '\'
            OR s.note LIKE :searchPattern ESCAPE '\'
            OR EXISTS (SELECT 1 FROM categories sc WHERE sc.id = s.categoryId
              AND sc.name LIKE :searchPattern ESCAPE '\')
            OR EXISTS (SELECT 1 FROM split_tag_cross_ref sx
              INNER JOIN tags sg ON sg.id = sx.tagId
              WHERE sx.splitId = s.id AND sg.name LIKE :searchPattern ESCAPE '\')
            OR EXISTS (SELECT 1 FROM wallets sw WHERE sw.id = s.walletId
              AND sw.name LIKE :searchPattern ESCAPE '\')
            OR (:amountDigits <> ''
              AND printf('%d.%02d', s.amount / 100, s.amount % 100) LIKE '%' || :amountDigits || '%'))
          AND (:amountMin IS NULL OR s.amount >= :amountMin)
          AND (:amountMax IS NULL OR s.amount <= :amountMax)
          AND :includeExpense = 1
          AND s.excludedFromStatistics = 0
        """,
    )
    fun observeExpenses(
        start: Long,
        end: Long,
        walletId: Long?,
        categoryCount: Int,
        categoryIds: List<Long>,
        tagCount: Int,
        tagIds: List<Long>,
        searchPattern: String,
        amountDigits: String,
        amountMin: Long?,
        amountMax: Long?,
        includeExpense: Int,
    ): Flow<List<AmountRow>>

    /** How many splits of expenses and income the queries above are skipping. */
    @Query(
        """
        SELECT COUNT(*) FROM transaction_splits s
        INNER JOIN transactions t ON t.id = s.transactionId
        WHERE s.excludedFromStatistics = 1
          AND t.dateTime >= :start AND t.dateTime < :end
          AND (:walletId IS NULL OR s.walletId = :walletId)
          AND (:categoryCount = 0 OR s.categoryId IN (:categoryIds))
          AND (:tagCount = 0 OR EXISTS (SELECT 1 FROM split_tag_cross_ref x
            WHERE x.splitId = s.id AND x.tagId IN (:tagIds)))
          AND (:searchPattern = '' OR t.note LIKE :searchPattern ESCAPE '\'
            OR s.note LIKE :searchPattern ESCAPE '\'
            OR EXISTS (SELECT 1 FROM categories sc WHERE sc.id = s.categoryId
              AND sc.name LIKE :searchPattern ESCAPE '\')
            OR EXISTS (SELECT 1 FROM split_tag_cross_ref sx
              INNER JOIN tags sg ON sg.id = sx.tagId
              WHERE sx.splitId = s.id AND sg.name LIKE :searchPattern ESCAPE '\')
            OR EXISTS (SELECT 1 FROM wallets sw WHERE sw.id = s.walletId
              AND sw.name LIKE :searchPattern ESCAPE '\')
            OR (:amountDigits <> ''
              AND printf('%d.%02d', s.amount / 100, s.amount % 100) LIKE '%' || :amountDigits || '%'))
          AND (:amountMin IS NULL OR s.amount >= :amountMin)
          AND (:amountMax IS NULL OR s.amount <= :amountMax)
          AND ((t.type = 'INCOME' AND :includeIncome = 1)
            OR (t.type = 'EXPENSE' AND :includeExpense = 1))
        """,
    )
    fun observeHiddenSplitCount(
        start: Long,
        end: Long,
        walletId: Long?,
        categoryCount: Int,
        categoryIds: List<Long>,
        tagCount: Int,
        tagIds: List<Long>,
        searchPattern: String,
        amountDigits: String,
        amountMin: Long?,
        amountMax: Long?,
        includeIncome: Int,
        includeExpense: Int,
    ): Flow<Int>

    /** The transactions that have at least one split [observeHiddenSplitCount] counts. */
    @Transaction
    @Query(
        """
        SELECT * FROM transactions t
        WHERE EXISTS (SELECT 1 FROM transaction_splits s
            WHERE s.transactionId = t.id AND s.excludedFromStatistics = 1
              AND (:walletId IS NULL OR s.walletId = :walletId)
              AND (:categoryCount = 0 OR s.categoryId IN (:categoryIds))
              AND (:tagCount = 0 OR EXISTS (SELECT 1 FROM split_tag_cross_ref x
                WHERE x.splitId = s.id AND x.tagId IN (:tagIds)))
              AND (:searchPattern = '' OR t.note LIKE :searchPattern ESCAPE '\'
                OR s.note LIKE :searchPattern ESCAPE '\'
                OR EXISTS (SELECT 1 FROM categories sc WHERE sc.id = s.categoryId
                  AND sc.name LIKE :searchPattern ESCAPE '\')
                OR EXISTS (SELECT 1 FROM split_tag_cross_ref sx
                  INNER JOIN tags sg ON sg.id = sx.tagId
                  WHERE sx.splitId = s.id AND sg.name LIKE :searchPattern ESCAPE '\')
                OR EXISTS (SELECT 1 FROM wallets sw WHERE sw.id = s.walletId
                  AND sw.name LIKE :searchPattern ESCAPE '\')
                OR (:amountDigits <> ''
                  AND printf('%d.%02d', s.amount / 100, s.amount % 100) LIKE '%' || :amountDigits || '%'))
              AND (:amountMin IS NULL OR s.amount >= :amountMin)
              AND (:amountMax IS NULL OR s.amount <= :amountMax)
              AND ((t.type = 'INCOME' AND :includeIncome = 1)
                OR (t.type = 'EXPENSE' AND :includeExpense = 1)))
          AND t.dateTime >= :start AND t.dateTime < :end
        ORDER BY t.dateTime DESC, t.id DESC
        """,
    )
    fun observeHidden(
        start: Long,
        end: Long,
        walletId: Long?,
        categoryCount: Int,
        categoryIds: List<Long>,
        tagCount: Int,
        tagIds: List<Long>,
        searchPattern: String,
        amountDigits: String,
        amountMin: Long?,
        amountMax: Long?,
        includeIncome: Int,
        includeExpense: Int,
    ): Flow<List<TransactionWithDetails>>
}
