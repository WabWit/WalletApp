package com.pesobudget.app.data.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.pesobudget.app.domain.model.CustomTotalMode
import com.pesobudget.app.domain.model.WalletType

/**
 * A named sum of wallet balances. Nothing about its value is stored: it is worked out from the
 * wallets it matches every time.
 */
@Entity(tableName = "custom_totals", indices = [Index(value = ["name"], unique = true)])
data class CustomTotalEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val mode: CustomTotalMode,
    val sortOrder: Int,
    val isVisible: Boolean = true,
    val createdAt: Long,
    val updatedAt: Long,
)

/** A wallet type a BY_TYPE total adds up. */
@Entity(
    tableName = "custom_total_types",
    primaryKeys = ["totalId", "walletType"],
    foreignKeys = [
        ForeignKey(
            entity = CustomTotalEntity::class,
            parentColumns = ["id"],
            childColumns = ["totalId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class CustomTotalTypeCrossRef(
    val totalId: Long,
    val walletType: WalletType,
)

/** A wallet a BY_WALLET total adds up. Deleting either side removes the row. */
@Entity(
    tableName = "custom_total_wallets",
    primaryKeys = ["totalId", "walletId"],
    foreignKeys = [
        ForeignKey(
            entity = CustomTotalEntity::class,
            parentColumns = ["id"],
            childColumns = ["totalId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = WalletEntity::class,
            parentColumns = ["id"],
            childColumns = ["walletId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["walletId"])],
)
data class CustomTotalWalletCrossRef(
    val totalId: Long,
    val walletId: Long,
)
