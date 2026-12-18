package com.pesobudget.app.domain.usecase

import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.LedgerEntry
import com.pesobudget.app.domain.money.WalletBalance

/** Why an expense has to be confirmed before it is recorded. */
enum class SpendingWarning { SAVINGS, DEBT }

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
     * The confirmation saving needs, if any: an expense newly drawn from a savings or debt
     * wallet. Re-saving one that was already confirmed does not ask again.
     */
    fun spendingWarning(
        type: TransactionType,
        walletId: Long,
        walletType: WalletType,
        original: LedgerEntry?,
    ): SpendingWarning? {
        val warning = when (walletType) {
            WalletType.SAVINGS -> SpendingWarning.SAVINGS
            WalletType.DEBT -> SpendingWarning.DEBT
            else -> return null
        }
        val newlyDrawn = type == TransactionType.EXPENSE && (
            original == null || original.type != TransactionType.EXPENSE ||
                walletId !in original.walletIds()
            )
        return warning.takeIf { newlyDrawn }
    }

    /**
     * Income cannot go into a debt wallet; money arriving there is a transfer. Income already
     * saved to a wallet that was turned into a debt wallet afterwards can still be edited.
     */
    fun mayReceiveIncome(walletId: Long, walletType: WalletType, original: LedgerEntry?): Boolean =
        walletType != WalletType.DEBT ||
            (original?.type == TransactionType.INCOME && walletId in original.walletIds())
}
