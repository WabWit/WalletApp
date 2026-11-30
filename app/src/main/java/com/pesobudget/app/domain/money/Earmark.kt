package com.pesobudget.app.domain.money

import com.pesobudget.app.domain.model.WalletType

/**
 * How savings buckets split a wallet's balance into available and saved money. `balance` is
 * the derived balance and `earmarked` the sum of the wallet's buckets. Nothing here changes
 * a balance or a stored bucket amount.
 */
object Earmark {

    /** Savings wallets are savings already, and debt wallets hold nothing to set aside. */
    fun mayHold(type: WalletType): Boolean =
        type != WalletType.SAVINGS && type != WalletType.DEBT

    /** The most that may be earmarked in total at the time a bucket is saved. */
    fun ceiling(balance: Long): Long = maxOf(0L, balance)

    /** The part of the earmarked total the balance still covers. */
    fun capped(type: WalletType, balance: Long, earmarked: Long): Long =
        if (mayHold(type)) minOf(earmarked, ceiling(balance)) else 0

    /** What this wallet adds to the available balance. */
    fun available(type: WalletType, balance: Long, earmarked: Long): Long =
        if (mayHold(type)) balance - capped(type, balance, earmarked) else 0

    /** What this wallet adds to the savings balance. */
    fun savings(type: WalletType, balance: Long, earmarked: Long): Long = when (type) {
        WalletType.SAVINGS -> balance
        WalletType.DEBT -> 0
        else -> capped(type, balance, earmarked)
    }

    /** How much of the wallet's earmarked money has been spent. */
    fun overdrawn(type: WalletType, balance: Long, earmarked: Long): Long =
        if (mayHold(type)) maxOf(0L, earmarked - ceiling(balance)) else 0

    /** Saved money that taking the balance from [before] to [after] would spend. */
    fun spent(type: WalletType, before: Long, after: Long, earmarked: Long): Long =
        maxOf(0L, capped(type, before, earmarked) - capped(type, after, earmarked))
}
