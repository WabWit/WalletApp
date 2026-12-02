package com.pesobudget.app.ui.screens.addedit

import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.domain.money.Earmark
import com.pesobudget.app.domain.money.LedgerEntry
import com.pesobudget.app.domain.money.WalletBalance

/**
 * How much more of the wallet's saved money (what its savings buckets still hold) saving
 * [entry] would spend, as a positive amount, or zero. [original] is the transaction being
 * edited, if any.
 *
 * Editing a transaction that already spent saved money is not asked about again, so a
 * transaction is confirmed at most once.
 */
fun savedMoneySpent(wallet: WalletWithBalance, original: LedgerEntry?, entry: LedgerEntry): Long {
    if (wallet.earmarked <= 0) return 0
    val type = wallet.wallet.type
    val id = wallet.wallet.id
    val savedNow = Earmark.capped(type, wallet.balance, wallet.earmarked)
    val without = original?.let { WalletBalance.without(id, wallet.balance, it) } ?: wallet.balance
    val alreadySpent = Earmark.capped(type, without, wallet.earmarked) - savedNow
    if (alreadySpent > 0) return 0
    val after = WalletBalance.after(id, without, entry)
    return maxOf(0L, savedNow - Earmark.capped(type, after, wallet.earmarked))
}
