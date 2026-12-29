package com.pesobudget.app.data.entity

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Junction
import androidx.room.PrimaryKey
import androidx.room.Relation
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType

/**
 * A saved starting point for a transaction. It has the same shape as a transaction, without a
 * date. A preset's wallets cannot be deleted while it exists, so it never loses its meaning.
 * For an expense or income, [PresetEntity.walletId] is the wallet of its first split, and each
 * split names its own.
 */
@Entity(
    tableName = "transaction_presets",
    foreignKeys = [
        ForeignKey(
            entity = WalletEntity::class,
            parentColumns = ["id"],
            childColumns = ["walletId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = WalletEntity::class,
            parentColumns = ["id"],
            childColumns = ["toWalletId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [
        Index(value = ["name"], unique = true),
        Index("walletId"),
        Index("toWalletId"),
    ],
)
data class PresetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String,
    val type: TransactionType,
    val walletId: Long,
    /** Transfers only. */
    val toWalletId: Long? = null,
    val amount: Long,
    /** Transfers only; zero otherwise. */
    @ColumnInfo(defaultValue = "0") val feeAmount: Long = 0,
    /** Transfers only; [FeePayer.SOURCE] otherwise. */
    @ColumnInfo(defaultValue = "'SOURCE'") val feePayer: FeePayer = FeePayer.SOURCE,
    val note: String? = null,
    val sortOrder: Int,
    val createdAt: Long,
    val updatedAt: Long,
    /** When a transaction started from this preset was last saved; null if none was. */
    val lastUsedAt: Long? = null,
)

/** One line of an expense or income preset. A transfer preset has none. */
@Entity(
    tableName = "preset_splits",
    foreignKeys = [
        ForeignKey(
            entity = PresetEntity::class,
            parentColumns = ["id"],
            childColumns = ["presetId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.RESTRICT,
        ),
        ForeignKey(
            entity = WalletEntity::class,
            parentColumns = ["id"],
            childColumns = ["walletId"],
            onDelete = ForeignKey.RESTRICT,
        ),
    ],
    indices = [Index("presetId"), Index("categoryId"), Index("walletId")],
)
data class PresetSplitEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val presetId: Long,
    val categoryId: Long,
    /** The wallet this line's amount comes out of or goes into. */
    val walletId: Long,
    val amount: Long,
    val note: String? = null,
    @ColumnInfo(defaultValue = "0") val excludedFromStatistics: Boolean = false,
    val sortOrder: Int = 0,
)

/** A tag on a preset split. Deleting either side removes the row. */
@Entity(
    tableName = "preset_split_tag_cross_ref",
    primaryKeys = ["presetSplitId", "tagId"],
    foreignKeys = [
        ForeignKey(
            entity = PresetSplitEntity::class,
            parentColumns = ["id"],
            childColumns = ["presetSplitId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["id"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index("tagId")],
)
data class PresetSplitTagCrossRef(
    val presetSplitId: Long,
    val tagId: Long,
)

data class PresetSplitWithTags(
    @Embedded val split: PresetSplitEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = PresetSplitTagCrossRef::class,
            parentColumn = "presetSplitId",
            entityColumn = "tagId",
        ),
    )
    val tags: List<TagEntity>,
)

data class PresetWithSplits(
    @Embedded val preset: PresetEntity,
    @Relation(entity = PresetSplitEntity::class, parentColumn = "id", entityColumn = "presetId")
    val splits: List<PresetSplitWithTags>,
)

/** Splits in the order the user entered them. */
fun PresetWithSplits.orderedSplits(): List<PresetSplitWithTags> =
    splits.sortedWith(compareBy({ it.split.sortOrder }, { it.split.id }))
