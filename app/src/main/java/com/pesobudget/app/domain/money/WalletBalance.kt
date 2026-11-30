package com.pesobudget.app.domain.money

import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType

/** The parts of a transaction that affect wallet balances. */
data class LedgerEntry(
    val type: TransactionType,
    val walletId: Long,
    val toWalletId: Long? = null,
    val amount: Long,
    val fee: Long = 0,
    val feePayer: FeePayer = FeePayer.SOURCE,
)

/** One field per aggregate line of the balance formula, for a single wallet. */
data class BalanceTotals(
    /** SUM(amount) of INCOME where walletId = w. */
    val income: Long = 0,
    /** SUM(amount) of EXPENSE where walletId = w. */
    val expense: Long = 0,
    /** SUM(amount + feeAmount) of TRANSFER where walletId = w and feePayer = SOURCE. */
    val outSourcePays: Long = 0,
    /** SUM(amount) of TRANSFER where walletId = w and feePayer = DESTINATION. */
    val outDestinationPays: Long = 0,
    /** SUM(amount) of TRANSFER where toWalletId = w. */
    val incoming: Long = 0,
    /** SUM(feeAmount) of TRANSFER where toWalletId = w and feePayer = DESTINATION. */
    val incomingFees: Long = 0,
)

/** A transfer that would bring a wallet to exactly zero. */
data class ZeroingTransfer(val fromWalletId: Long?, val toWalletId: Long?, val amount: Long)

/** The only place balance rules are combined. Balances are derived, never stored. */
object WalletBalance {

    fun derive(initialBalance: Long, totals: BalanceTotals): Long =
        initialBalance +
            totals.income -
            totals.expense -
            totals.outSourcePays -
            totals.outDestinationPays +
            totals.incoming -
            totals.incomingFees

    /** In-memory equivalent of the SQL aggregates, used for previews and tests. */
    fun totalsFor(walletId: Long, entries: Iterable<LedgerEntry>): BalanceTotals {
        var income = 0L
        var expense = 0L
        var outSourcePays = 0L
        var outDestinationPays = 0L
        var incoming = 0L
        var incomingFees = 0L
        for (e in entries) {
            when (e.type) {
                TransactionType.INCOME -> if (e.walletId == walletId) income += e.amount
                TransactionType.EXPENSE -> if (e.walletId == walletId) expense += e.amount
                TransactionType.TRANSFER -> {
                    if (e.walletId == walletId) {
                        when (e.feePayer) {
                            FeePayer.SOURCE -> outSourcePays += e.amount + e.fee
                            FeePayer.DESTINATION -> outDestinationPays += e.amount
                        }
                    }
                    if (e.toWalletId == walletId) {
                        incoming += e.amount
                        if (e.feePayer == FeePayer.DESTINATION) incomingFees += e.fee
                    }
                }
            }
        }
        return BalanceTotals(
            income, expense, outSourcePays, outDestinationPays, incoming, incomingFees,
        )
    }

    fun of(walletId: Long, initialBalance: Long, entries: Iterable<LedgerEntry>): Long =
        derive(initialBalance, totalsFor(walletId, entries))

    /** Balance after additionally applying [entry]; drives the live transfer preview. */
    fun after(walletId: Long, currentBalance: Long, entry: LedgerEntry): Long =
        of(walletId, currentBalance, listOf(entry))

    /** Balance as if the already saved [entry] did not exist; used while editing it. */
    fun without(walletId: Long, currentBalance: Long, entry: LedgerEntry): Long =
        currentBalance - of(walletId, 0, listOf(entry))

    fun canArchive(balance: Long): Boolean = balance == 0L

    /** Pre-fill for "transfer the remaining balance" when archiving is blocked. */
    fun zeroingTransfer(walletId: Long, balance: Long): ZeroingTransfer? = when {
        balance > 0 -> ZeroingTransfer(fromWalletId = walletId, toWalletId = null, amount = balance)
        balance < 0 -> ZeroingTransfer(fromWalletId = null, toWalletId = walletId, amount = -balance)
        else -> null
    }
}

data class WalletStanding(
    val type: WalletType,
    val isArchived: Boolean,
    val balance: Long,
    /** The sum of the wallet's savings buckets. */
    val earmarked: Long = 0,
)

/** Totals over the wallets that are not archived. */
data class BalanceSummary(
    /** Everything except savings and debt wallets, less what is earmarked in them. */
    val available: Long,
    /** The savings wallets' balances added up. */
    val savingsWallets: Long,
    /** Money set aside in savings buckets that the wallets' balances still cover. */
    val earmarked: Long = 0,
    /** The debt wallets' balances added up: negative while money is owed. */
    val debtBalance: Long = 0,
    val hasDebtWallet: Boolean = false,
) {
    val savings: Long get() = savingsWallets + earmarked

    /** Every balance added up. Savings buckets only move money between the first two. */
    val netWorth: Long get() = available + savings + debtBalance

    /** What is owed; zero when the debt wallets are paid off or overpaid altogether. */
    val totalDebt: Long get() = maxOf(0L, -debtBalance)

    companion object {
        fun of(wallets: Iterable<WalletStanding>): BalanceSummary {
            var available = 0L
            var savingsWallets = 0L
            var earmarked = 0L
            var debt = 0L
            var hasDebt = false
            for (w in wallets) {
                if (w.isArchived) continue
                available += Earmark.available(w.type, w.balance, w.earmarked)
                when (w.type) {
                    WalletType.SAVINGS ->
                        savingsWallets += Earmark.savings(w.type, w.balance, w.earmarked)
                    WalletType.DEBT -> {
                        debt += w.balance
                        hasDebt = true
                    }
                    WalletType.CASH,
                    WalletType.BANK,
                    WalletType.E_WALLET,
                    WalletType.CREDIT,
                    WalletType.OTHER,
                    -> earmarked += Earmark.capped(w.type, w.balance, w.earmarked)
                }
            }
            return BalanceSummary(available, savingsWallets, earmarked, debt, hasDebt)
        }
    }
}
