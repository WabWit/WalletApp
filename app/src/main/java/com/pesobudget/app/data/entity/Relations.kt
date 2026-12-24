package com.pesobudget.app.data.entity

import androidx.room.Embedded
import androidx.room.Junction
import androidx.room.Relation

data class SplitWithDetails(
    @Embedded val split: SplitEntity,
    @Relation(parentColumn = "categoryId", entityColumn = "id")
    val category: CategoryEntity,
    @Relation(parentColumn = "walletId", entityColumn = "id")
    val wallet: WalletEntity,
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
    /** A transfer's source. Null for an expense or income: see [splitWallets]. */
    @Relation(parentColumn = "walletId", entityColumn = "id")
    val wallet: WalletEntity?,
    @Relation(parentColumn = "toWalletId", entityColumn = "id")
    val toWallet: WalletEntity?,
    @Relation(entity = SplitEntity::class, parentColumn = "id", entityColumn = "transactionId")
    val splits: List<SplitWithDetails>,
    @Relation(parentColumn = "id", entityColumn = "transactionId")
    val attachments: List<AttachmentEntity>,
)

/**
 * The wallet that stands for the transaction where only one can be named: a transfer's source,
 * or the wallet of an expense's or income's first split.
 */
val TransactionWithDetails.primaryWallet: WalletEntity
    get() = wallet ?: orderedSplits().first().wallet

/** The wallets an expense or income's splits use, in split order, each once. */
val TransactionWithDetails.splitWallets: List<WalletEntity>
    get() = orderedSplits().map { it.wallet }.distinctBy { it.id }

/** Some split is left out of Statistics. A transfer has no splits, so it never is. */
val TransactionWithDetails.anySplitHidden: Boolean
    get() = splits.any { it.split.excludedFromStatistics }

/** Every split is left out of Statistics. False for a transfer, which has none. */
val TransactionWithDetails.allSplitsHidden: Boolean
    get() = splits.isNotEmpty() && splits.all { it.split.excludedFromStatistics }

/**
 * The transaction as if [splitId] were all of it: that split, with its amount. This is how one
 * split is listed as a row of its own, and it renders like a transaction of a single split.
 */
fun TransactionWithDetails.onlySplit(splitId: Long): TransactionWithDetails {
    val one = splits.first { it.split.id == splitId }
    return copy(transaction = transaction.copy(amount = one.split.amount), splits = listOf(one))
}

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
