package com.pesobudget.app.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.pesobudget.app.domain.model.WalletType

@Entity(tableName = "wallets", indices = [Index(value = ["name"], unique = true)])
data class WalletEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val type: WalletType,
    /** Centavos. The only money stored on a wallet; the balance is always derived. */
    val initialBalance: Long,
    val color: Long,
    val icon: String,
    val isArchived: Boolean = false,
    val sortOrder: Int = 0,
    val createdAt: Long,
    /** When a saved transaction last used this wallet; null if none has. Orders pickers. */
    val lastUsedAt: Long? = null,
)
