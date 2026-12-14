package com.pesobudget.app.ui.screens.settings.totals

import com.pesobudget.app.data.repository.CustomTotal
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.domain.model.CustomTotalMode
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.CustomTotalRule
import com.pesobudget.app.domain.money.CustomTotals
import com.pesobudget.app.domain.money.TotalWallet
import com.pesobudget.app.ui.components.label

/**
 * A custom total as the screens show it: the wallets it matches now and what they add up to.
 * Both come from [CustomTotals], over the balances the wallet list shows, so a card never
 * disagrees with the wallets under it.
 */
data class CustomTotalItem(
    val total: CustomTotal,
    /** The wallets that count: never archived. */
    val wallets: List<WalletWithBalance>,
) {
    val id: Long get() = total.total.id
    val name: String get() = total.total.name
    val isVisible: Boolean get() = total.total.isVisible
    val value: Long get() = wallets.sumOf { it.balance }
    val subtitle: String get() = customTotalSubtitle(total.rule, wallets)
}

fun customTotalItems(
    totals: List<CustomTotal>,
    wallets: List<WalletWithBalance>,
): List<CustomTotalItem> = totals.map { total ->
    CustomTotalItem(total, matchedWallets(total.rule, wallets))
}

/** The wallets a rule counts, found with [CustomTotals.matched]. */
fun matchedWallets(rule: CustomTotalRule, wallets: List<WalletWithBalance>): List<WalletWithBalance> {
    val standings = wallets.map {
        TotalWallet(it.wallet.id, it.wallet.type, it.wallet.isArchived, it.balance)
    }
    val byId = wallets.associateBy { it.wallet.id }
    return CustomTotals.matched(rule, standings).mapNotNull { byId[it.id] }
}

/** `2 wallets · Bank, Savings`, or the wallets' names when they were chosen one by one. */
fun customTotalSubtitle(rule: CustomTotalRule, matched: List<WalletWithBalance>): String {
    if (matched.isEmpty()) return "no matching wallets"
    val count = if (matched.size == 1) "1 wallet" else "${matched.size} wallets"
    val what = when (rule.mode) {
        CustomTotalMode.BY_TYPE ->
            WalletType.entries.filter { it in rule.types }.joinToString { it.label() }
        CustomTotalMode.BY_WALLET -> matched.joinToString { it.wallet.name }
    }
    return "$count · $what"
}
