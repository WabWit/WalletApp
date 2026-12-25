package com.pesobudget.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInputSelection
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.text.TextRange
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.WalletType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Quick arithmetic in money fields, through the real activity, database and screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class MoneyFieldUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun openAddScreen() {
        UiData.wallet("Cash", 100_000)
        UiData.category("Food")
        UiData.finishOnboarding()
        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
    }

    /** Focuses the field, as a tap would, then replaces its text. */
    private fun SemanticsNodeInteraction.typeIn(text: String) {
        performScrollTo()
        performSemanticsAction(SemanticsActions.RequestFocus)
        performTextReplacement(text)
    }

    private fun amount() = compose.onNodeWithTag("amount")

    private fun preview(text: String) = hasText(text)

    private fun noPreview() =
        compose.onAllNodes(hasText("= ₱", substring = true)).assertCountEquals(0)

    @Test
    fun plainNumberShowsNoPreviewChip() {
        openAddScreen()
        // First an expression, so the chip is known to appear and the check below is not vacuous.
        amount().typeIn("100+50")
        compose.awaitText("= ₱150.00")
        amount().typeIn("150")
        compose.awaitGone(preview("= ₱150.00"))
        noPreview()
        amount().typeIn("150.5")
        compose.awaitText("150.5")
        noPreview()
    }

    @Test
    fun expressionShowsLivePreview() {
        openAddScreen()
        amount().typeIn("100+50")
        compose.awaitText("= ₱150.00")
        amount().typeIn("(2+3)*4")
        compose.awaitText("= ₱20.00")
        amount().typeIn("100/3")
        compose.awaitText("= ₱33.33")
    }

    @Test
    fun savingStoresEvaluatedAmount() {
        openAddScreen()
        amount().typeIn("100+50")
        compose.choose("Category", "Food")
        compose.onNodeWithTag("save").performClick()
        compose.awaitGone(hasTestTag("save"))
        assertEquals(15_000L, UiData.latest().transaction.amount)

        compose.tap("History")
        compose.await(button("Food", substring = true))
        compose.onNode(button("Food", substring = true)).performClick()
        compose.awaitText("Edit transaction")
        compose.await(hasTestTag("amount"))
        amount().assertTextContains("150.00", substring = true)
        compose.onAllNodes(hasText("100+50", substring = true)).assertCountEquals(0)
        noPreview()
    }

    @Test
    fun invalidExpressionBlocksSave() {
        openAddScreen()
        compose.choose("Category", "Food")
        amount().typeIn("5++")
        compose.awaitText("Enter a valid amount")
        compose.onNodeWithTag("save").performClick()
        compose.awaitText("Enter a valid amount")
        compose.await(hasTestTag("amount"))
        assertEquals(0, UiData.transactionCount())

        amount().typeIn("999999999999.99+1")
        compose.awaitText("Amount too large")
        compose.onNodeWithTag("save").performClick()
        compose.await(hasTestTag("amount"))
        assertEquals(0, UiData.transactionCount())
    }

    @Test
    fun zeroOrNegativeResultBlocksSave() {
        openAddScreen()
        compose.choose("Category", "Food")
        amount().typeIn("5-5")
        compose.awaitText("Amount must be greater than zero")
        compose.onNodeWithTag("save").performClick()
        compose.await(hasTestTag("amount"))
        assertEquals(0, UiData.transactionCount())

        amount().typeIn("5-10")
        compose.awaitText("Amount must be greater than zero")
        compose.onNodeWithTag("save").performClick()
        compose.await(hasTestTag("amount"))
        assertEquals(0, UiData.transactionCount())

        amount().typeIn("10-5")
        compose.awaitGone(hasText("Amount must be greater than zero"))
        compose.onNodeWithTag("save").performClick()
        compose.awaitGone(hasTestTag("save"))
        assertEquals(500L, UiData.latest().transaction.amount)
    }

    @OptIn(ExperimentalTestApi::class)
    @Test
    fun operatorButtonsInsertAtCursor() {
        openAddScreen()
        amount().typeIn("12")
        amount().performTextInputSelection(TextRange(1))
        compose.tapDescribed("Plus")
        compose.await(hasText("1+2", substring = true) and hasTestTag("amount"))

        compose.tapDescribed("Open parenthesis")
        compose.await(hasText("1+(2", substring = true) and hasTestTag("amount"))

        amount().performTextInputSelection(TextRange(4))
        compose.tapDescribed("Close parenthesis")
        compose.await(hasText("1+(2)", substring = true) and hasTestTag("amount"))
        compose.awaitText("= ₱3.00")

        // The buttons type the plain operators.
        amount().typeIn("6")
        compose.tapDescribed("Times")
        compose.tapDescribed("Minus")
        compose.await(hasText("6*-", substring = true) and hasTestTag("amount"))
    }

    @Test
    fun focusLossNormalizesTextToFormattedAmount() {
        openAddScreen()
        amount().typeIn("100+50")
        compose.awaitText("= ₱150.00")

        compose.onNodeWithTag("note").performScrollTo().performSemanticsAction(SemanticsActions.RequestFocus)
        amount().assertTextContains("150.00", substring = true)
        compose.awaitGone(preview("= ₱150.00"))
        compose.onAllNodes(hasText("100+50", substring = true)).assertCountEquals(0)

        // Text that is not an amount is left alone, with its error showing.
        amount().typeIn("5++")
        compose.onNodeWithTag("note").performSemanticsAction(SemanticsActions.RequestFocus)
        amount().assertTextContains("5++", substring = true)
        compose.awaitText("Enter a valid amount")
    }

    @Test
    fun appliesToAllMoneyFields() {
        val cash = UiData.wallet("Cash", 100_000)
        UiData.wallet("Bank", 0, WalletType.BANK)
        UiData.category("Food")
        UiData.finishOnboarding()

        // Wallet initial balance.
        compose.tap("Settings")
        compose.scrollAndTap("Wallets")
        compose.tapDescribed("Add wallet")
        compose.field("Wallet name").performTextReplacement("Pouch")
        compose.field("Initial balance").typeIn("1000+500")
        compose.awaitText("= ₱1,500.00")
        compose.scrollAndTap("Save wallet")
        compose.await(hasContentDescription("Add wallet"))
        assertEquals(150_000L, pouchBalance())

        // Budget amount.
        compose.tapDescribed("Back")
        compose.await(button("Appearance"))
        compose.scrollAndTap("Budgets")
        compose.tapDescribed("Add budget")
        compose.choose("Expense category", "Food")
        compose.field("Budget amount per period").typeIn("200*3")
        compose.awaitText("= ₱600.00")
        compose.scrollAndTap("Save budget")
        compose.await(hasContentDescription("Add budget"))
        assertEquals(60_000L, budgetAmount())

        // Fee on a transfer.
        compose.tapDescribed("Back")
        compose.await(button("Appearance"))
        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
        compose.tap("Transfer")
        amount().typeIn("200")
        compose.choose("To wallet", "Bank")
        compose.onNodeWithTag("fee").typeIn("10+5")
        compose.awaitText("= ₱15.00")
        compose.onNodeWithTag("save").performClick()
        compose.awaitGone(hasTestTag("save"))
        assertEquals(1_500L, UiData.latest().transaction.feeAmount)
        assertEquals(100_000L - 20_000L - 1_500L, UiData.balanceOf(cash))

        // Split amounts, added up on what they come to.
        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
        amount().typeIn("1500")
        compose.scrollAndTap("Split into categories")
        compose.await(hasTestTag("split_amount_1"))
        compose.onNodeWithTag("split_amount_0").typeIn("1000+250")
        compose.awaitText("= ₱1,250.00")
        compose.onNodeWithTag("split_amount_1").typeIn("125*2")
        compose.awaitText("= ₱250.00")
        compose.await(hasText("Splits match.", substring = true))
    }

    private fun budgetAmount(): Long =
        runBlocking { container().budgets.observeStatuses().first().single().budget.amount }

    private fun pouchBalance(): Long = runBlocking {
        val id = container().wallets.getAll().single { it.wallet.name == "Pouch" }.wallet.id
        container().wallets.get(id)!!.balance
    }
}
