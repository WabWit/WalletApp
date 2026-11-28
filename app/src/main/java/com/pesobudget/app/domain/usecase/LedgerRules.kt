package com.pesobudget.app.domain.usecase

import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.LedgerEntry
import com.pesobudget.app.domain.money.WalletBalance

object LedgerRules {

    /**
     * Archived wallets must stay at exactly zero. Returns the ids of archived wallets whose
     * balance would change if [before] were replaced by [after].
     */
    fun archivedWalletsAffected(
        before: LedgerEntry?,
        after: LedgerEntry?,
        archivedIds: Set<Long>,
    ): Set<Long> = archivedIds.filterTo(mutableSetOf()) { id ->
        val old = WalletBalance.of(id, 0, listOfNotNull(before))
        val new = WalletBalance.of(id, 0, listOfNotNull(after))
        old != new
    }

    /**
     * Whether saving needs the savings-wallet confirmation: an expense newly drawn from a
     * savings wallet. Re-saving one that was already confirmed does not warn again.
     */
    fun needsSavingsWarning(
        type: TransactionType,
        walletId: Long,
        walletType: WalletType,
        original: LedgerEntry?,
    ): Boolean {
        if (type != TransactionType.EXPENSE || walletType != WalletType.SAVINGS) return false
        return original == null || original.type != TransactionType.EXPENSE ||
            original.walletId != walletId
    }
}
