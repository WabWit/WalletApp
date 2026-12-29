package com.pesobudget.app.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.pesobudget.app.domain.model.CategoryType

@Entity(tableName = "categories", indices = [Index(value = ["type", "name"], unique = true)])
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val type: CategoryType,
    val icon: String,
    val color: Long,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    /** When a saved transaction last used this category; null if none has. Orders pickers. */
    val lastUsedAt: Long? = null,
)
