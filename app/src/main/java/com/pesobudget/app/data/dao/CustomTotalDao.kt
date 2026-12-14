package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.pesobudget.app.data.entity.CustomTotalEntity
import com.pesobudget.app.data.entity.CustomTotalTypeCrossRef
import com.pesobudget.app.data.entity.CustomTotalWalletCrossRef
import kotlinx.coroutines.flow.Flow

@Dao
interface CustomTotalDao {
    @Query("SELECT * FROM custom_totals ORDER BY sortOrder, id")
    fun observeAll(): Flow<List<CustomTotalEntity>>

    @Query("SELECT * FROM custom_totals ORDER BY sortOrder, id")
    suspend fun getAll(): List<CustomTotalEntity>

    @Query("SELECT * FROM custom_totals WHERE id = :id")
    suspend fun getById(id: Long): CustomTotalEntity?

    /** Compares with the column's collation, so the case of English letters does not matter. */
    @Query("SELECT * FROM custom_totals WHERE name = :name LIMIT 1")
    suspend fun findByName(name: String): CustomTotalEntity?

    @Query("SELECT COALESCE(MAX(sortOrder) + 1, 0) FROM custom_totals")
    suspend fun nextSortOrder(): Int

    @Insert
    suspend fun insert(total: CustomTotalEntity): Long

    @Update
    suspend fun update(total: CustomTotalEntity)

    @Query("DELETE FROM custom_totals WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("UPDATE custom_totals SET sortOrder = :sortOrder WHERE id = :id")
    suspend fun setSortOrder(id: Long, sortOrder: Int)

    @Query("UPDATE custom_totals SET isVisible = :visible, updatedAt = :now WHERE id = :id")
    suspend fun setVisible(id: Long, visible: Boolean, now: Long)

    @Query("SELECT * FROM custom_total_types ORDER BY totalId, walletType")
    fun observeTypes(): Flow<List<CustomTotalTypeCrossRef>>

    @Query("SELECT * FROM custom_total_types ORDER BY totalId, walletType")
    suspend fun getTypes(): List<CustomTotalTypeCrossRef>

    @Query("SELECT * FROM custom_total_wallets ORDER BY totalId, walletId")
    fun observeWalletRefs(): Flow<List<CustomTotalWalletCrossRef>>

    @Query("SELECT * FROM custom_total_wallets ORDER BY totalId, walletId")
    suspend fun getWalletRefs(): List<CustomTotalWalletCrossRef>

    @Insert
    suspend fun insertTypes(rows: List<CustomTotalTypeCrossRef>)

    @Insert
    suspend fun insertWalletRefs(rows: List<CustomTotalWalletCrossRef>)

    @Query("DELETE FROM custom_total_types WHERE totalId = :id")
    suspend fun deleteTypes(id: Long)

    @Query("DELETE FROM custom_total_wallets WHERE totalId = :id")
    suspend fun deleteWalletRefs(id: Long)
}
