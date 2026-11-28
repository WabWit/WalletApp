package com.pesobudget.app.ui.nav

import com.pesobudget.app.domain.model.TransactionType

/** Navigation routes. An id of -1 means "create new". */
object Routes {
    const val DASHBOARD = "dashboard"
    const val TRANSACTIONS = "transactions"
    const val STATISTICS = "statistics"
    const val SETTINGS = "settings"
    const val ONBOARDING = "onboarding"

    const val WALLETS = "wallets"
    const val WALLET_EDIT = "wallet?id={id}"

    fun walletEdit(id: Long = -1) = "wallet?id=$id"

    const val ADD = "add?id={id}&type={type}&from={from}&to={to}&amount={amount}"

    /** The add or edit screen; the optional values pre-fill a new transaction. */
    fun add(
        id: Long = -1,
        type: TransactionType = TransactionType.EXPENSE,
        from: Long = -1,
        to: Long = -1,
        amount: Long = 0,
    ) = "add?id=$id&type=${type.name}&from=$from&to=$to&amount=$amount"
}
