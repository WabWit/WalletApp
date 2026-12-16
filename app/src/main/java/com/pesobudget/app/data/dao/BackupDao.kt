package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.pesobudget.app.data.entity.AttachmentEntity
import com.pesobudget.app.data.entity.BudgetEntity
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.CustomTotalEntity
import com.pesobudget.app.data.entity.CustomTotalTypeCrossRef
import com.pesobudget.app.data.entity.CustomTotalWalletCrossRef
import com.pesobudget.app.data.entity.PresetEntity
import com.pesobudget.app.data.entity.PresetSplitEntity
import com.pesobudget.app.data.entity.PresetSplitTagCrossRef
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

    @Query("SELECT * FROM custom_totals ORDER BY id")
    suspend fun customTotals(): List<CustomTotalEntity>

    @Query("SELECT * FROM custom_total_types ORDER BY totalId, walletType")
    suspend fun customTotalTypes(): List<CustomTotalTypeCrossRef>

    @Query("SELECT * FROM custom_total_wallets ORDER BY totalId, walletId")
    suspend fun customTotalWallets(): List<CustomTotalWalletCrossRef>

    @Query("SELECT * FROM transaction_presets ORDER BY id")
    suspend fun presets(): List<PresetEntity>

    @Query("SELECT * FROM preset_splits ORDER BY id")
    suspend fun presetSplits(): List<PresetSplitEntity>

    @Query("SELECT * FROM preset_split_tag_cross_ref ORDER BY presetSplitId, tagId")
    suspend fun presetSplitTags(): List<PresetSplitTagCrossRef>

    @Insert
    suspend fun insertPresets(rows: List<PresetEntity>)

    @Insert
    suspend fun insertPresetSplits(rows: List<PresetSplitEntity>)

    @Insert
    suspend fun insertPresetSplitTags(rows: List<PresetSplitTagCrossRef>)

    @Insert
    suspend fun insertWallets(rows: List<WalletEntity>)

    @Insert
    suspend fun insertCustomTotals(rows: List<CustomTotalEntity>)

    @Insert
    suspend fun insertCustomTotalTypes(rows: List<CustomTotalTypeCrossRef>)

    @Insert
    suspend fun insertCustomTotalWallets(rows: List<CustomTotalWalletCrossRef>)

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

    // Delete order matters: transactions, splits and presets restrict their parents. Presets
    // and custom totals go first; their splits, tag, type and wallet rows go with them.
    @Query("DELETE FROM transaction_presets")
    suspend fun deletePresets()

    @Query("DELETE FROM custom_totals")
    suspend fun deleteCustomTotals()

    @Query("DELETE FROM transactions")
    suspend fun deleteTransactions()

    @Query("DELETE FROM budgets")
    suspend fun deleteBudgets()

    @Query("DELETE FROM categories")
    suspend fun deleteCategories()

    @Query("DELETE FROM wallets")
    suspend fun deleteWallets()
}
