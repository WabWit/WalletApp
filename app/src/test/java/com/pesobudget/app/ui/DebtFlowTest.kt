package com.pesobudget.app.ui

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.WalletType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Debt wallets through the real activity, database and screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class DebtFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun cash(balance: Long = 100_000) = UiData.wallet("Cash", balance)

    private fun debt() = UiData.wallet("Card", -300_000, WalletType.DEBT)

    private fun openAddScreen() {
        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
    }

    private fun enterAmount(text: String) =
        compose.onNodeWithTag("amount").performTextReplacement(text)

    private fun save() = compose.onNodeWithTag("save").performClick()

    @Test
    fun creatingADebtWalletShowsWhatIsOwed() {
        cash()
        UiData.finishOnboarding()
        compose.awaitAmount("available", "₱1,000.00")
        // No debt wallet, no debt figure.
        compose.onNodeWithTag("total_debt", useUnmergedTree = true).assertDoesNotExist()

        compose.tap("Settings")
        compose.scrollAndTap("Wallets")
        compose.tapDescribed("Add wallet")
        compose.awaitText("New wallet")
        compose.field("Wallet name").performTextInput("Card")
        compose.choose("Type", "Debt")
        compose.await(hasText("Money you owe.", substring = true))
        compose.field("Initial balance").performScrollTo().performTextInput("3000")
        compose.scrollAndTap("Save wallet")

        compose.await(hasText("Owe ₱3,000.00"), unmerged = true)
        compose.awaitText("Total debt")
        compose.tapDescribed("Back")
        compose.await(button("Appearance"))

        compose.tap("Dashboard")
        compose.awaitAmount("total_debt", "₱3,000.00")
        compose.awaitAmount("available", "₱1,000.00")
        compose.awaitAmount("net_worth", "-₱2,000.00")
        compose.tap("Statistics")
        compose.awaitAmount("stats_debt", "₱3,000.00")
    }

    @Test
    fun setupOffersADebtWallet() {
        compose.tap("Get started")
        compose.awaitText("Create your first wallet")
        compose.field("Wallet name").performTextInput("Utang")
        compose.choose("Type", "Debt")
        compose.field("Initial balance").performScrollTo().performTextInput("500")
        compose.tap("Next")
        compose.awaitText("Pick your categories")
        compose.scrollAndTap("Groceries")
        compose.tap("Finish")

        compose.awaitAmount("total_debt", "₱500.00")
        compose.awaitAmount("available", "₱0.00")
        compose.awaitAmount("net_worth", "-₱500.00")
    }

    @Test
    fun spendingFromDebtWarnsOnceThenRecords() {
        cash()
        val card = debt()
        UiData.monthlyBudget(UiData.category("Food"), 100_000)
        UiData.finishOnboarding()
        compose.awaitAmount("safe_to_spend", "₱0.00")

        openAddScreen()
        enterAmount("400")
        compose.choose("Wallet", "Card")
        compose.choose("Category", "Food")
        save()
        compose.awaitText("Add to debt?")
        compose.awaitText("This records an increase in debt.")
        assertEquals(0, UiData.transactionCount())

        compose.tap("Record expense")
        compose.awaitAmount("total_debt", "₱3,400.00")
        compose.awaitAmount("available", "₱1,000.00")
        compose.awaitAmount("net_worth", "-₱2,400.00")
        compose.awaitAmount("safe_to_spend", "₱400.00")
        assertEquals(-340_000, UiData.balanceOf(card))

        // Editing the confirmed expense saves without asking again.
        compose.tap("History")
        compose.await(button("Food", substring = true))
        compose.onNode(button("Food", substring = true)).performClick()
        compose.awaitText("Edit transaction")
        compose.await(hasTestTag("amount"))
        enterAmount("500")
        save()
        compose.await(hasTestTag("history_list"))
        assertEquals(-350_000, UiData.balanceOf(card))
        assertEquals(1, UiData.transactionCount())
    }

    @Test
    fun incomeDoesNotOfferDebtWallets() {
        cash()
        debt()
        UiData.finishOnboarding()
        openAddScreen()
        compose.choose("Wallet", "Card")

        // Switching to income drops the debt wallet and leaves it out of the picker.
        compose.tap("Income")
        compose.awaitGone(hasText("Card · ", substring = true))
        compose.scrollAndTap("Wallet")
        compose.await(button("Cash · ", substring = true))
        compose.awaitGone(button("Card · ", substring = true))
    }

    @Test
    fun borrowingIsATransferOutOfTheDebtWallet() {
        cash(0)
        debt()
        UiData.finishOnboarding()
        openAddScreen()
        compose.tap("Transfer")
        enterAmount("3000")
        compose.choose("From wallet", "Card")
        compose.choose("To wallet", "Cash")
        compose.awaitText("Owe ₱3,000.00 → Owe ₱6,000.00")
        compose.awaitText("₱0.00 → ₱3,000.00")
        save()

        compose.awaitAmount("available", "₱3,000.00")
        compose.awaitAmount("total_debt", "₱6,000.00")
        compose.awaitAmount("net_worth", "-₱3,000.00")
    }

    @Test
    fun aDebtWalletThatStillOwesCannotBeArchived() {
        cash()
        debt()
        UiData.finishOnboarding()
        compose.tap("Settings")
        compose.scrollAndTap("Wallets")
        compose.tapDescribed("Options for Card")
        compose.tap("Archive")

        compose.awaitText("Can’t archive yet")
        compose.awaitText(
            "“Card” still owes ₱3,000.00. Pay it off with a transfer from another wallet, " +
                "then archive.",
        )
    }
}
