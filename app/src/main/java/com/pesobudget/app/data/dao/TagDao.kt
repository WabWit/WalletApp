package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Update
import com.pesobudget.app.data.entity.TagEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TagDao {
    @Query("SELECT * FROM tags ORDER BY name")
    fun observeAll(): Flow<List<TagEntity>>

    @Query("SELECT * FROM tags WHERE categoryId = :categoryId ORDER BY name")
    suspend fun getByCategory(categoryId: Long): List<TagEntity>

    @Query("SELECT * FROM tags WHERE id = :id")
    suspend fun getById(id: Long): TagEntity?

    @Query("SELECT * FROM tags WHERE categoryId = :categoryId AND name = :name LIMIT 1")
    suspend fun findByName(categoryId: Long, name: String): TagEntity?

    @Insert
    suspend fun insert(tag: TagEntity): Long

    @Update
    suspend fun update(tag: TagEntity)

    @Query("UPDATE tags SET lastUsedAt = :at WHERE id IN (:ids)")
    suspend fun markUsed(ids: Collection<Long>, at: Long)

    @Query("DELETE FROM tags WHERE id = :id")
    suspend fun delete(id: Long)
}
