package com.pesobudget.app.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import kotlinx.coroutines.runBlocking

/** Enough data for every list, card and chart to have something in it. */
fun populateForTour() {
    val cash = UiData.wallet("Cash", 100_000)
    val bank = UiData.wallet("Bank", 123_456_789, WalletType.BANK)
    val savings = UiData.wallet("Ipon", 0, WalletType.SAVINGS)
    UiData.wallet("Utang", -250_000, WalletType.DEBT)
    val old = UiData.wallet("Old", 0)
    runBlocking { container().wallets.archive(old) }
    val food = UiData.category("Food")
    val bills = UiData.category("Bills")
    val salary = UiData.category("Salary", CategoryType.INCOME)
    val lunch = UiData.tag(food, "lunch")
    UiData.monthlyBudget(food, 50_000)
    UiData.expense(cash, food, 12_345, note = "Siomai", tagIds = setOf(lunch))
    // One hidden expense, so the lists, Statistics and its sheet have it to show.
    UiData.expense(bank, bills, 250_000, hidden = true)
    UiData.expense(bank, salary, 4_500_000, type = TransactionType.INCOME)
    // A savings bucket, so the wallet list, wallet editor and Dashboard show it.
    UiData.bucket(cash, "Emergency", 20_000)
    UiData.transfer(bank, savings, 100_000, fee = 1_500)
    // A second bucket, then spending into both, for the dashboard warning.
    UiData.bucket(cash, "Trip", 60_000)
    UiData.expense(cash, food, 10_000, note = "Taho")
    UiData.finishOnboarding()
}

/** Walks the first-launch setup, calling [check] on each step. */
fun ComposeTestRule.tourSetup(check: (screen: String) -> Unit) {
    awaitText("Know what you can spend")
    check("Welcome")
    tap("Get started")
    awaitText("Create your first wallet")
    check("First wallet")
    onNode(button("Type")).performScrollTo()
    check("First wallet, middle")
    field("Wallet name").performScrollTo().performTextInput("Pocket")
    tap("Next")
    awaitText("Pick your categories")
    check("Categories setup")
    onNode(hasText("Category name") and hasSetTextAction()).performScrollTo()
    check("Categories setup, lower")
}

/**
 * Opens every screen, calling [check] with a name for each view. Dialogs that need a system
 * file picker are the only things left out.
 */
fun ComposeTestRule.tourEveryScreen(check: (screen: String) -> Unit) {
    await(hasTestTag("available"), unmerged = true)
    check("Dashboard")
    onNodeWithTag("wallet_strip").performScrollToNode(hasContentDescription("See all wallets"))
    check("Dashboard, last wallets")
    tapDescribed("Hide dashboard details")
    await(hasContentDescription("Show dashboard details"))
    check("Dashboard, compact")
    tapDescribed("Show dashboard details")
    await(hasContentDescription("Hide dashboard details"))
    onNodeWithTag("dashboard").performScrollToNode(hasText("Recent transactions"))
    check("Dashboard, lower")

    tap("History")
    await(hasText("Fee ₱15.00", substring = true))
    check("History")
    // The oldest row; with large text it starts below the fold.
    onNodeWithTag("history_list").performScrollToNode(hasText("Siomai", substring = true))
    check("History, lower")
    tapDescribed("Filters", substring = true)
    await(button("Done"))
    check("Filters")
    scrollAndTap("Done")
    awaitGone(button("Done"))
    onNode(button("Siomai", substring = true)).performClick()
    await(hasTestTag("amount"))
    check("Edit transaction")
    tapDescribed("Back")
    await(hasTestTag("history_list"))

    tap("Statistics")
    await(hasTestTag("statistics"))
    check("Statistics")
    scrollAndTap("1 hidden")
    await(button("Show in statistics"))
    check("Hidden sheet")
    tap("Show in statistics")
    awaitGone(hasTestTag("hidden_sheet"))
    onNode(hasText("Expenses by category")).performScrollTo()
    check("Statistics, categories")
    onNode(hasText("Current wallet balances")).performScrollTo()
    check("Statistics, balances")

    tap("Settings")
    await(button("Appearance"))
    check("Settings")

    fun backToSettings() {
        tapDescribed("Back")
        await(button("Appearance"))
    }

    scrollAndTap("Wallets")
    await(hasContentDescription("Options for Cash"))
    check("Wallets")
    tapDescribed("Options for Cash")
    check("Wallet menu")
    tap("Edit")
    awaitText("Edit wallet")
    await(button("Save wallet"))
    check("Wallet editor")
    await(button("Emergency", substring = true))
    onNode(button("Emergency", substring = true)).performScrollTo()
    check("Wallet editor, buckets")
    onNode(button("Emergency", substring = true)).performClick()
    await(hasTestTag("bucket_amount"))
    onNodeWithTag("bucket_amount").performScrollTo()
    check("Bucket editor")
    scrollAndTap("Cancel")
    awaitGone(hasTestTag("bucket_amount"))
    onNode(button("Archive wallet")).performScrollTo()
    check("Wallet editor, lower")
    tapDescribed("Back")
    await(hasContentDescription("Options for Cash"))
    backToSettings()

    scrollAndTap("Categories")
    tapDescribed("Show tags of Food")
    awaitText("New tag")
    check("Categories")
    tapDescribed("Options for Food")
    tap("Edit")
    awaitText("Edit category")
    await(button("Save category"))
    check("Category editor")
    tapDescribed("Back")
    await(hasContentDescription("Options for Food"))
    backToSettings()

    scrollAndTap("Budgets")
    await(button("Food", substring = true))
    check("Budgets")
    onNode(button("Food", substring = true)).performClick()
    awaitText("Edit budget")
    await(button("Save budget"))
    check("Budget editor")
    tapDescribed("Back")
    await(hasContentDescription("Add budget"))
    backToSettings()

    for ((entry, expected) in listOf(
        "Appearance" to "Dark (default)",
        "Data" to "Export CSV",
        "About" to "All data stays on this device.",
    )) {
        scrollAndTap(entry)
        awaitText(expected)
        check(entry)
        backToSettings()
    }

    tapDescribed("Add transaction")
    await(hasTestTag("amount"))
    check("Add expense")
    onNodeWithTag("note").performScrollTo()
    check("Add expense, lower")
    onNodeWithTag("hide_from_statistics").performScrollTo().performClick()
    onNodeWithTag("hide_from_statistics").performScrollTo()
    check("Add expense, hidden")
    scrollAndTap("Transfer")
    onNodeWithTag("amount").performScrollTo().performTextInput("12345.67")
    choose("To wallet", "Bank")
    onNodeWithTag("fee").performScrollTo().performTextInput("15")
    check("Add transfer")
    onNodeWithTag("note").performScrollTo()
    check("Add transfer, lower")
    scrollAndTap("Expense")
    scrollAndTap("Split into categories")
    await(hasTestTag("split_amount_1"))
    check("Split")
    onNode(button("Add split")).performScrollTo()
    check("Split, lower")
    tapDescribed("Back")
    awaitText("Discard changes?")
    check("Discard dialog")
    tap("Discard")
    await(button("Appearance"))
}
