package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.pesobudget.app.data.entity.AttachmentEntity
import com.pesobudget.app.data.entity.BudgetEntity
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.SavingsBucketEntity
import com.pesobudget.app.data.entity.SplitEntity
import com.pesobudget.app.data.entity.SplitTagCrossRef
import com.pesobudget.app.data.entity.TagEntity
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.entity.WalletEntity

/** Whole-table access for backup and restore. */
@Dao
interface BackupDao {
    @Query("SELECT * FROM wallets ORDER BY id")
    suspend fun wallets(): List<WalletEntity>

    @Query("SELECT * FROM categories ORDER BY id")
    suspend fun categories(): List<CategoryEntity>

    @Query("SELECT * FROM tags ORDER BY id")
    suspend fun tags(): List<TagEntity>

    @Query("SELECT * FROM transactions ORDER BY id")
    suspend fun transactions(): List<TransactionEntity>

    @Query("SELECT * FROM transaction_splits ORDER BY id")
    suspend fun splits(): List<SplitEntity>

    @Query("SELECT * FROM split_tag_cross_ref ORDER BY splitId, tagId")
    suspend fun splitTags(): List<SplitTagCrossRef>

    @Query("SELECT * FROM attachments ORDER BY id")
    suspend fun attachments(): List<AttachmentEntity>

    @Query("SELECT * FROM budgets ORDER BY id")
    suspend fun budgets(): List<BudgetEntity>

    @Query("SELECT * FROM savings_buckets ORDER BY id")
    suspend fun savingsBuckets(): List<SavingsBucketEntity>

    @Insert
    suspend fun insertWallets(rows: List<WalletEntity>)

    @Insert
    suspend fun insertCategories(rows: List<CategoryEntity>)

    @Insert
    suspend fun insertTags(rows: List<TagEntity>)

    @Insert
    suspend fun insertTransactions(rows: List<TransactionEntity>)

    @Insert
    suspend fun insertSplits(rows: List<SplitEntity>)

    @Insert
    suspend fun insertSplitTags(rows: List<SplitTagCrossRef>)

    @Insert
    suspend fun insertAttachments(rows: List<AttachmentEntity>)

    @Insert
    suspend fun insertBudgets(rows: List<BudgetEntity>)

    @Insert
    suspend fun insertSavingsBuckets(rows: List<SavingsBucketEntity>)

    // Delete order matters: transactions and splits restrict their parents. Savings buckets
    // go with their wallets.
    @Query("DELETE FROM transactions")
    suspend fun deleteTransactions()

    @Query("DELETE FROM budgets")
    suspend fun deleteBudgets()

    @Query("DELETE FROM categories")
    suspend fun deleteCategories()

    @Query("DELETE FROM wallets")
    suspend fun deleteWallets()
}
