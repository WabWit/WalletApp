package com.pesobudget.app.domain.csv

import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.CsvTransaction
import com.pesobudget.app.domain.model.TransactionType

data class CsvCategoryRef(val type: CategoryType, val name: String)

/** Names an import refers to that do not exist yet, shown in the preview. */
data class MissingReferences(
    val wallets: List<String>,
    val categories: List<CsvCategoryRef>,
)

object CsvImportPlanner {

    /** Mirrors SQLite NOCASE, which folds ASCII letters only. */
    fun nameKey(name: String): String = buildString {
        for (c in name.trim()) append(if (c in 'A'..'Z') c + 32 else c)
    }

    /**
     * Rows to add in Merge mode. Matching is by multiset: if a transaction exists twice and
     * the file holds it three times, one is added.
     */
    fun newForMerge(
        existing: List<CsvTransaction>,
        incoming: List<CsvTransaction>,
    ): List<CsvTransaction> {
        val remaining = existing.groupingBy { it.identity() }.eachCount().toMutableMap()
        return incoming.filter { transaction ->
            val key = transaction.identity()
            val count = remaining[key] ?: 0
            if (count > 0) remaining[key] = count - 1
            count == 0
        }
    }

    fun missingReferences(
        incoming: List<CsvTransaction>,
        walletNames: Collection<String>,
        categories: Collection<CsvCategoryRef>,
    ): MissingReferences {
        val knownWallets = walletNames.map(::nameKey).toSet()
        val knownCategories = categories.map { it.type to nameKey(it.name) }.toSet()

        val wallets = incoming
            .flatMap { listOfNotNull(it.wallet, it.toWallet) }
            .distinctBy(::nameKey)
            .filter { nameKey(it) !in knownWallets }

        val missingCategories = incoming
            .filter { it.type != TransactionType.TRANSFER }
            .flatMap { t ->
                val type = if (t.type == TransactionType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
                t.splits.map { CsvCategoryRef(type, it.category) }
            }
            .distinctBy { it.type to nameKey(it.name) }
            .filter { (it.type to nameKey(it.name)) !in knownCategories }

        return MissingReferences(wallets, missingCategories)
    }

    private fun CsvTransaction.identity(): List<Any?> = listOf(
        dateTime,
        type,
        nameKey(wallet),
        toWallet?.let(::nameKey),
        amount,
        fee,
        if (type == TransactionType.TRANSFER) feePayer else null,
        note,
        splits.map { split ->
            listOf(
                nameKey(split.category),
                split.amount,
                split.note,
                split.tags.map(::nameKey).sorted(),
            )
        },
    )
}
