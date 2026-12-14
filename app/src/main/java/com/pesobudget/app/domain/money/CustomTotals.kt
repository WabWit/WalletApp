package com.pesobudget.app.domain.money

import com.pesobudget.app.domain.model.CustomTotalMode
import com.pesobudget.app.domain.model.WalletType

/** A wallet as a custom total sees it: its derived balance and what decides whether it counts. */
data class TotalWallet(
    val id: Long,
    val type: WalletType,
    val isArchived: Boolean,
    /** The raw derived balance, from [WalletBalance.derive]. Negative for a debt that is owed. */
    val balance: Long,
)

/** Which wallets a custom total adds up. Only the set for [mode] is read. */
data class CustomTotalRule(
    val mode: CustomTotalMode,
    val types: Set<WalletType> = emptySet(),
    val walletIds: Set<Long> = emptySet(),
) {
    val isEmpty: Boolean
        get() = when (mode) {
            CustomTotalMode.BY_TYPE -> types.isEmpty()
            CustomTotalMode.BY_WALLET -> walletIds.isEmpty()
        }

    /** Archived wallets never count, even when a rule still names them. */
    fun matches(wallet: TotalWallet): Boolean = !wallet.isArchived && when (mode) {
        CustomTotalMode.BY_TYPE -> wallet.type in types
        CustomTotalMode.BY_WALLET -> wallet.id in walletIds
    }
}

/**
 * Adds up balances that [WalletBalance.derive] has already produced; it has no balance
 * formula of its own. Whether a transaction is hidden from statistics does not matter here.
 */
object CustomTotals {
    fun matched(rule: CustomTotalRule, wallets: Iterable<TotalWallet>): List<TotalWallet> =
        if (rule.isEmpty) emptyList() else wallets.filter(rule::matches)

    /** The sum of the matching wallets' balances; zero when the rule is empty. */
    fun value(rule: CustomTotalRule, wallets: Iterable<TotalWallet>): Long =
        matched(rule, wallets).sumOf { it.balance }

    fun matchedWalletCount(rule: CustomTotalRule, wallets: Iterable<TotalWallet>): Int =
        matched(rule, wallets).size
}
