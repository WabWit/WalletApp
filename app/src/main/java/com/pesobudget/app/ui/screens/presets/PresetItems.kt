package com.pesobudget.app.ui.screens.presets

import com.pesobudget.app.data.entity.PresetWithSplits
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.data.repository.PresetRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.money.Money
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** A preset as lists show it: its name and one line saying what it would record. */
class PresetItem(
    val id: Long,
    val name: String,
    val type: TransactionType,
    /** When a transaction started from it was last saved; null if none was. */
    val lastUsedAt: Long?,
    private val describe: () -> String,
) {
    /** Worked out each time it is read, so it follows hidden balances while composing. */
    val summary: String get() = describe()
}

/** Presets in the order the person arranged them, with their summary lines. */
fun presetItemsFlow(
    presets: PresetRepository,
    wallets: WalletRepository,
    categories: CategoryRepository,
): Flow<List<PresetItem>> = combine(
    presets.observePresets(),
    wallets.observeAll(),
    categories.observeAll(),
) { all, walletList, categoryList -> presetItems(all, walletList, categoryList) }

fun presetItems(
    presets: List<PresetWithSplits>,
    wallets: List<WalletWithBalance>,
    categories: List<CategoryWithTags>,
): List<PresetItem> {
    val walletNames = wallets.associate { it.wallet.id to it.wallet.name }
    val categoryNames = categories.associate { it.category.id to it.category.name }
    return presets.map {
        PresetItem(it.preset.id, it.preset.name, it.preset.type, it.preset.lastUsedAt) {
            presetSummary(it, walletNames, categoryNames)
        }
    }
}

private fun TransactionType.label() = when (this) {
    TransactionType.EXPENSE -> "Expense"
    TransactionType.INCOME -> "Income"
    TransactionType.TRANSFER -> "Transfer"
}

/**
 * `Expense · ₱5,000.00 · Bank → Rent`, `Transfer · ₱5,000.00 · Bank → Savings · fee ₱0.00`,
 * or, for several splits, `Split expense · ₱5,000.00 · Bank → 2 categories`.
 */
fun presetSummary(
    preset: PresetWithSplits,
    walletNames: Map<Long, String>,
    categoryNames: Map<Long, String>,
): String {
    val p = preset.preset
    val from = walletNames[p.walletId] ?: "Unknown wallet"
    val amount = Money.format(p.amount)
    if (p.type == TransactionType.TRANSFER) {
        val to = p.toWalletId?.let { walletNames[it] } ?: "Unknown wallet"
        return "Transfer · $amount · $from → $to · fee ${Money.format(p.feeAmount)}"
    }
    val splits = preset.orderedSplits()
    val categories = splits.map { it.split.categoryId }.distinct()
    val where = when {
        categories.size == 1 -> categoryNames[categories.single()] ?: "Unknown category"
        else -> "${categories.size} categories"
    }
    val kind = if (splits.size > 1) "Split ${p.type.label().lowercase()}" else p.type.label()
    return "$kind · $amount · $from → $where"
}
