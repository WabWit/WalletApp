package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.sqlite.db.SupportSQLiteQuery
import com.pesobudget.app.data.entity.AttachmentEntity
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.SplitEntity
import com.pesobudget.app.data.entity.SplitTagCrossRef
import com.pesobudget.app.data.entity.TagEntity
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType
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

/** What a transaction does to wallet balances, and when. */
data class LedgerTransactionRow(
    val id: Long,
    val type: TransactionType,
    val dateTime: Long,
    val walletId: Long?,
    val toWalletId: Long?,
    val amount: Long,
    val feeAmount: Long,
    val feePayer: FeePayer,
)

/** What one split pays out of, or into, its own wallet. */
data class LedgerSplitRow(val transactionId: Long, val walletId: Long, val amount: Long)

/** The visible splits of one tag, added up; see [StatsQuery.tagTotals]. */
data class TagTotal(val tagId: Long, val name: String, val total: Long)

/** The visible splits that have no tag at all; see [StatsQuery.untagged]. */
data class UntaggedTotal(val count: Int, val total: Long)

/**
 * Everything Statistics reads about a period. The queries are built by [StatsQuery] from a
 * [com.pesobudget.app.domain.model.TransactionFilter], the same model and the same conditions
 * History uses. Income, expenses, the category breakdown and the trend add up splits, and skip
 * the splits hidden from statistics; so a transaction with some splits hidden counts only for
 * the rest. Balance and budget queries elsewhere do not skip them.
 */
@Dao
interface StatsDao {
    /** Income, expenses and transfer fees; see [StatsQuery.totals]. */
    @RawQuery(
        observedEntities = [
            TransactionEntity::class,
            SplitEntity::class,
            SplitTagCrossRef::class,
            TagEntity::class,
            CategoryEntity::class,
            WalletEntity::class,
        ],
    )
    fun observeTotals(query: SupportSQLiteQuery): Flow<PeriodTotals>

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

    /** Every transaction, as little as balances need; for net worth over time. */
    @Query(
        "SELECT id, type, dateTime, walletId, toWalletId, amount, feeAmount, feePayer FROM transactions",
    )
    fun observeLedgerTransactions(): Flow<List<LedgerTransactionRow>>

    /** Every split, as little as balances need. */
    @Query("SELECT transactionId, walletId, amount FROM transaction_splits")
    fun observeLedgerSplits(): Flow<List<LedgerSplitRow>>

    /** Visible splits per tag; see [StatsQuery.tagTotals]. */
    @RawQuery(
        observedEntities = [
            TransactionEntity::class,
            SplitEntity::class,
            SplitTagCrossRef::class,
            TagEntity::class,
            CategoryEntity::class,
            WalletEntity::class,
        ],
    )
    fun observeTagTotals(query: SupportSQLiteQuery): Flow<List<TagTotal>>

    /** Visible splits with no tag; see [StatsQuery.untagged]. */
    @RawQuery(
        observedEntities = [
            TransactionEntity::class,
            SplitEntity::class,
            SplitTagCrossRef::class,
            TagEntity::class,
            CategoryEntity::class,
            WalletEntity::class,
        ],
    )
    fun observeUntagged(query: SupportSQLiteQuery): Flow<UntaggedTotal>

    /** Income or expense per category; see [StatsQuery.categoryTotals]. */
    @RawQuery(
        observedEntities = [
            TransactionEntity::class,
            SplitEntity::class,
            SplitTagCrossRef::class,
            TagEntity::class,
            CategoryEntity::class,
            WalletEntity::class,
        ],
    )
    fun observeCategoryTotals(query: SupportSQLiteQuery): Flow<List<CategoryTotal>>

    /** One row per visible income or expense split; see [StatsQuery.amounts]. */
    @RawQuery(
        observedEntities = [
            TransactionEntity::class,
            SplitEntity::class,
            SplitTagCrossRef::class,
            TagEntity::class,
            CategoryEntity::class,
            WalletEntity::class,
        ],
    )
    fun observeAmounts(query: SupportSQLiteQuery): Flow<List<AmountRow>>

    /** How many splits of expenses and income the queries above are skipping. */
    @RawQuery(
        observedEntities = [
            TransactionEntity::class,
            SplitEntity::class,
            SplitTagCrossRef::class,
            TagEntity::class,
            CategoryEntity::class,
            WalletEntity::class,
        ],
    )
    fun observeHiddenSplitCount(query: SupportSQLiteQuery): Flow<Int>

    /** The transactions that have at least one split [observeHiddenSplitCount] counts. */
    @Transaction
    @RawQuery(
        observedEntities = [
            TransactionEntity::class,
            SplitEntity::class,
            SplitTagCrossRef::class,
            TagEntity::class,
            CategoryEntity::class,
            WalletEntity::class,
            AttachmentEntity::class,
        ],
    )
    fun observeHidden(query: SupportSQLiteQuery): Flow<List<TransactionWithDetails>>
}
