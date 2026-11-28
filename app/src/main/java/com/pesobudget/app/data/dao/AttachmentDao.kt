package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import com.pesobudget.app.data.entity.AttachmentEntity

@Dao
interface AttachmentDao {
    @Insert
    suspend fun insert(attachment: AttachmentEntity): Long

    @Query("SELECT * FROM attachments WHERE transactionId = :transactionId ORDER BY createdAt, id")
    suspend fun getFor(transactionId: Long): List<AttachmentEntity>

    @Query("SELECT localPath FROM attachments")
    suspend fun allPaths(): List<String>

    @Query("DELETE FROM attachments WHERE id = :id")
    suspend fun delete(id: Long)
}
