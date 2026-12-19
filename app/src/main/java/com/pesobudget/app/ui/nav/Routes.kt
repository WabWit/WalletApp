package com.pesobudget.app.ui.nav

import com.pesobudget.app.domain.model.CategoryType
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

    const val BUDGETS = "budgets"
    const val BUDGET_EDIT = "budget?id={id}"

    fun budgetEdit(id: Long = -1) = "budget?id=$id"

    const val CUSTOM_TOTALS = "custom_totals"
    const val CUSTOM_TOTAL_EDIT = "custom_total?id={id}"

    fun customTotalEdit(id: Long = -1) = "custom_total?id=$id"

    const val PRESETS = "presets"
    const val PRESET_EDIT = "preset?id={id}"

    fun presetEdit(id: Long = -1) = "preset?id=$id"

    const val APPEARANCE = "appearance"
    const val DATA = "data"
    const val MANUAL = "manual"
    const val ABOUT = "about"

    const val CATEGORIES = "categories"
    const val CATEGORY_EDIT = "category?id={id}&type={type}"

    fun categoryEdit(id: Long = -1, type: CategoryType = CategoryType.EXPENSE) =
        "category?id=$id&type=${type.name}"

    const val ADD = "add?id={id}&type={type}&from={from}&to={to}&amount={amount}&preset={preset}"

    /**
     * The add or edit screen; the optional values pre-fill a new transaction, and [preset] is
     * the id of a preset to start from.
     */
    fun add(
        id: Long = -1,
        type: TransactionType = TransactionType.EXPENSE,
        from: Long = -1,
        to: Long = -1,
        amount: Long = 0,
        preset: Long = -1,
    ) = "add?id=$id&type=${type.name}&from=$from&to=$to&amount=$amount&preset=$preset"
}
