package com.pesobudget.app.domain.money

import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType

/** [amount] of an expense or income that comes out of, or goes into, one wallet. */
data class WalletAmount(val walletId: Long, val amount: Long)

/**
 * The parts of a transaction that affect wallet balances.
 *
 * A transfer's money moves from [walletId] to [toWalletId]. An expense or income moves
 * through the wallets of its [legs], one per split. Without any legs it is a single split for
 * the whole [amount] in [walletId], which is how the Add screen describes one that is not split.
 */
data class LedgerEntry(
    val type: TransactionType,
    val walletId: Long?,
    val toWalletId: Long? = null,
    val amount: Long,
    val fee: Long = 0,
    val feePayer: FeePayer = FeePayer.SOURCE,
    val legs: List<WalletAmount> = emptyList(),
) {
    /** What an expense or income draws from or pays into each wallet. Empty for a transfer. */
    fun walletLegs(): List<WalletAmount> = when {
        type == TransactionType.TRANSFER -> emptyList()
        legs.isNotEmpty() -> legs
        walletId != null -> listOf(WalletAmount(walletId, amount))
        else -> emptyList()
    }

    /** Every wallet this entry changes the balance of. */
    fun walletIds(): Set<Long> = when (type) {
        TransactionType.TRANSFER -> setOfNotNull(walletId, toWalletId)
        else -> walletLegs().map { it.walletId }.toSet()
    }
}

/** One field per aggregate line of the balance formula, for a single wallet. */
data class BalanceTotals(
    /** SUM(split.amount) of INCOME splits where split.walletId = w. */
    val income: Long = 0,
    /** SUM(split.amount) of EXPENSE splits where split.walletId = w. */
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

/** The two totals added line by line, as the balance formula adds them. */
operator fun BalanceTotals.plus(other: BalanceTotals) = BalanceTotals(
    income + other.income,
    expense + other.expense,
    outSourcePays + other.outSourcePays,
    outDestinationPays + other.outDestinationPays,
    incoming + other.incoming,
    incomingFees + other.incomingFees,
)

/** A [LedgerEntry] and the moment (epoch millis) it is dated. */
data class DatedLedgerEntry(val dateTime: Long, val entry: LedgerEntry)

/** What a wallet held before any transaction. */
data class WalletOpening(val walletId: Long, val initialBalance: Long)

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

    /**
     * The balance as it stood at [cutoffMillis]: only entries dated before it count (an entry
     * at exactly that moment does not). Everything still goes through [derive]. A cutoff past
     * every entry gives today's balance.
     */
    fun deriveAt(
        walletId: Long,
        initialBalance: Long,
        entries: Iterable<DatedLedgerEntry>,
        cutoffMillis: Long,
    ): Long = derive(
        initialBalance,
        totalsFor(walletId, entries.filter { it.dateTime < cutoffMillis }.map { it.entry }),
    )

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
                TransactionType.INCOME ->
                    income += e.walletLegs().filter { it.walletId == walletId }.sumOf { it.amount }
                TransactionType.EXPENSE ->
                    expense += e.walletLegs().filter { it.walletId == walletId }.sumOf { it.amount }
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
)

/** Totals over the wallets that are not archived. */
data class BalanceSummary(
    /** Everything except savings and debt wallets. */
    val available: Long,
    /** The savings wallets' balances added up. */
    val savings: Long,
    /** The debt wallets' balances added up: negative while money is owed. */
    val debtBalance: Long = 0,
    val hasDebtWallet: Boolean = false,
) {
    /** Every balance added up. */
    val netWorth: Long get() = available + savings + debtBalance

    /** What is owed; zero when the debt wallets are paid off or overpaid altogether. */
    val totalDebt: Long get() = maxOf(0L, -debtBalance)

    companion object {
        fun of(wallets: Iterable<WalletStanding>): BalanceSummary {
            var available = 0L
            var savings = 0L
            var debt = 0L
            var hasDebt = false
            for (w in wallets) {
                if (w.isArchived) continue
                when (w.type) {
                    WalletType.SAVINGS -> savings += w.balance
                    WalletType.DEBT -> {
                        debt += w.balance
                        hasDebt = true
                    }
                    WalletType.CASH,
                    WalletType.BANK,
                    WalletType.E_WALLET,
                    WalletType.CREDIT,
                    WalletType.OTHER,
                    -> available += w.balance
                }
            }
            return BalanceSummary(available, savings, debt, hasDebt)
        }
    }
}
