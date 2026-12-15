package com.pesobudget.app.data.entity

import androidx.room.Embedded
import androidx.room.Junction
import androidx.room.Relation

data class SplitWithDetails(
    @Embedded val split: SplitEntity,
    @Relation(parentColumn = "categoryId", entityColumn = "id")
    val category: CategoryEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "id",
        associateBy = Junction(
            value = SplitTagCrossRef::class,
            parentColumn = "splitId",
            entityColumn = "tagId",
        ),
    )
    val tags: List<TagEntity>,
)

data class TransactionWithDetails(
    @Embedded val transaction: TransactionEntity,
    @Relation(parentColumn = "walletId", entityColumn = "id")
    val wallet: WalletEntity,
    @Relation(parentColumn = "toWalletId", entityColumn = "id")
    val toWallet: WalletEntity?,
    @Relation(entity = SplitEntity::class, parentColumn = "id", entityColumn = "transactionId")
    val splits: List<SplitWithDetails>,
    @Relation(parentColumn = "id", entityColumn = "transactionId")
    val attachments: List<AttachmentEntity>,
)

/** Some split is left out of Statistics. A transfer has no splits, so it never is. */
val TransactionWithDetails.anySplitHidden: Boolean
    get() = splits.any { it.split.excludedFromStatistics }

/** Every split is left out of Statistics. False for a transfer, which has none. */
val TransactionWithDetails.allSplitsHidden: Boolean
    get() = splits.isNotEmpty() && splits.all { it.split.excludedFromStatistics }

/** Splits in the order the user entered them. */
fun TransactionWithDetails.orderedSplits(): List<SplitWithDetails> =
    splits.sortedWith(compareBy({ it.split.sortOrder }, { it.split.id }))

data class CategoryWithTags(
    @Embedded val category: CategoryEntity,
    @Relation(parentColumn = "id", entityColumn = "categoryId")
    val tags: List<TagEntity>,
)

data class BudgetWithCategory(
    @Embedded val budget: BudgetEntity,
    @Relation(parentColumn = "categoryId", entityColumn = "id")
    val category: CategoryEntity,
)
