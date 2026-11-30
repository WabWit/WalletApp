package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.pesobudget.app.data.entity.SavingsBucketEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface SavingsBucketDao {
    @Query("SELECT * FROM savings_buckets WHERE walletId = :walletId ORDER BY createdAt, id")
    fun observeForWallet(walletId: Long): Flow<List<SavingsBucketEntity>>

    @Query("SELECT * FROM savings_buckets WHERE walletId = :walletId ORDER BY createdAt, id")
    suspend fun getForWallet(walletId: Long): List<SavingsBucketEntity>

    @Query("SELECT * FROM savings_buckets WHERE id = :id")
    suspend fun getById(id: Long): SavingsBucketEntity?

    @Insert
    suspend fun insert(bucket: SavingsBucketEntity): Long

    @Update
    suspend fun update(bucket: SavingsBucketEntity)

    @Query("DELETE FROM savings_buckets WHERE id = :id")
    suspend fun delete(id: Long)
}
