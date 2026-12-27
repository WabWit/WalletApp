package com.pesobudget.app.data.dao

import androidx.paging.PagingSource
import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.RawQuery
import androidx.room.Transaction
import androidx.room.Update
import androidx.sqlite.db.SupportSQLiteQuery
import com.pesobudget.app.data.entity.AttachmentEntity
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.SplitEntity
import com.pesobudget.app.data.entity.SplitTagCrossRef
import com.pesobudget.app.data.entity.TagEntity
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.domain.model.TransactionType
import kotlinx.coroutines.flow.Flow

/** Just enough of a transaction to total it. */
data class AmountRow(val dateTime: Long, val type: TransactionType, val amount: Long)

@Dao
interface TransactionDao {
    @Insert
    suspend fun insert(transaction: TransactionEntity): Long

    @Update
    suspend fun update(transaction: TransactionEntity)

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM transactions")
    suspend fun deleteAll()

    @Insert
    suspend fun insertSplit(split: SplitEntity): Long

    @Query("SELECT transactionId FROM transaction_splits WHERE id = :splitId")
    suspend fun transactionIdOfSplit(splitId: Long): Long?

    /** Sets the flag on one split if it does not have it yet; returns how many changed. */
    @Query(
        "UPDATE transaction_splits SET excludedFromStatistics = :excluded " +
            "WHERE id = :splitId AND excludedFromStatistics != :excluded",
    )
    suspend fun setSplitExcluded(splitId: Long, excluded: Boolean): Int

    /** Sets the flag on the splits that do not have it yet; returns how many changed. */
    @Query(
        "UPDATE transaction_splits SET excludedFromStatistics = :excluded " +
            "WHERE transactionId = :transactionId AND excludedFromStatistics != :excluded",
    )
    suspend fun setSplitsExcluded(transactionId: Long, excluded: Boolean): Int

    @Query("DELETE FROM transaction_splits WHERE transactionId = :transactionId")
    suspend fun deleteSplits(transactionId: Long)

    @Insert
    suspend fun insertSplitTags(refs: List<SplitTagCrossRef>)

    @Transaction
    @Query("SELECT * FROM transactions WHERE id = :id")
    suspend fun getDetails(id: Long): TransactionWithDetails?

    /** The transaction with what it is made of; null when it does not exist (any more). */
    @Transaction
    @Query("SELECT * FROM transactions WHERE id = :id")
    fun observeDetails(id: Long): Flow<TransactionWithDetails?>

    @Transaction
    @Query("SELECT * FROM transactions ORDER BY dateTime, id")
    suspend fun getAllDetails(): List<TransactionWithDetails>

    @Transaction
    @Query("SELECT * FROM transactions ORDER BY dateTime DESC, id DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<TransactionWithDetails>>

    @Query("SELECT COUNT(*) FROM transactions")
    fun observeCount(): Flow<Int>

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
    fun pagingSource(query: SupportSQLiteQuery): PagingSource<Int, TransactionWithDetails>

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

    /** One look at the rows a query gives, for pickers; see [TransactionQuery.rows]. */
    @Transaction
    @RawQuery
    suspend fun listRows(query: SupportSQLiteQuery): List<TransactionWithDetails>

    /** The ids of the splits of one transaction that a filter matches; see [ExpandedQuery]. */
    @RawQuery
    suspend fun matchingSplitIds(query: SupportSQLiteQuery): List<Long>
}
