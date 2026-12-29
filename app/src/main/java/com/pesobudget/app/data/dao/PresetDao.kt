package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.pesobudget.app.data.entity.PresetEntity
import com.pesobudget.app.data.entity.PresetSplitEntity
import com.pesobudget.app.data.entity.PresetSplitTagCrossRef
import com.pesobudget.app.data.entity.PresetWithSplits
import kotlinx.coroutines.flow.Flow

@Dao
interface PresetDao {
    @Transaction
    @Query("SELECT * FROM transaction_presets ORDER BY sortOrder, id")
    fun observeAll(): Flow<List<PresetWithSplits>>

    @Transaction
    @Query("SELECT * FROM transaction_presets ORDER BY sortOrder, id")
    suspend fun getAll(): List<PresetWithSplits>

    @Transaction
    @Query("SELECT * FROM transaction_presets WHERE id = :id")
    suspend fun getById(id: Long): PresetWithSplits?

    /** Compares with the column's collation, so the case of English letters does not matter. */
    @Query("SELECT * FROM transaction_presets WHERE name = :name LIMIT 1")
    suspend fun findByName(name: String): PresetEntity?

    @Query("SELECT COALESCE(MAX(sortOrder) + 1, 0) FROM transaction_presets")
    suspend fun nextSortOrder(): Int

    /**
     * The first preset, in list order, that has [walletId] as its wallet or destination, or as
     * the wallet of one of its splits.
     */
    @Query(
        "SELECT p.name FROM transaction_presets p " +
            "WHERE p.walletId = :walletId OR p.toWalletId = :walletId OR EXISTS " +
            "(SELECT 1 FROM preset_splits s WHERE s.presetId = p.id AND s.walletId = :walletId) " +
            "ORDER BY p.sortOrder, p.id LIMIT 1",
    )
    suspend fun firstNameUsingWallet(walletId: Long): String?

    /** The first preset, in list order, with a split in [categoryId]. */
    @Query(
        "SELECT p.name FROM transaction_presets p " +
            "WHERE EXISTS (SELECT 1 FROM preset_splits s " +
            "WHERE s.presetId = p.id AND s.categoryId = :categoryId) " +
            "ORDER BY p.sortOrder, p.id LIMIT 1",
    )
    suspend fun firstNameUsingCategory(categoryId: Long): String?

    @Insert
    suspend fun insert(preset: PresetEntity): Long

    @Update
    suspend fun update(preset: PresetEntity)

    @Insert
    suspend fun insertSplit(split: PresetSplitEntity): Long

    @Insert
    suspend fun insertSplitTags(rows: List<PresetSplitTagCrossRef>)

    /** Tag rows go with their splits. */
    @Query("DELETE FROM preset_splits WHERE presetId = :presetId")
    suspend fun deleteSplits(presetId: Long)

    /** Splits and their tag rows go with the preset. */
    @Query("DELETE FROM transaction_presets WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE transaction_presets SET lastUsedAt = :at WHERE id = :id")
    suspend fun markUsed(id: Long, at: Long)

    @Query("UPDATE transaction_presets SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun setSortOrder(id: Long, sortOrder: Int)
}
