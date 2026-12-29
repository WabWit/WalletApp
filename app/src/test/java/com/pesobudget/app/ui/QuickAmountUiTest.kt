package com.pesobudget.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import com.pesobudget.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The quick amount buttons of money fields, through the real activity and screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class QuickAmountUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val quickAmounts = listOf("₱50", "₱100", "₱500", "₱1,000")

    private fun openAddScreen() {
        UiData.wallet("Cash", 100_000)
        UiData.wallet("Bank", 100_000)
        UiData.category("Food")
        UiData.finishOnboarding()
        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
    }

    private fun SemanticsNodeInteraction.focus(): SemanticsNodeInteraction {
        performScrollTo()
        performSemanticsAction(SemanticsActions.RequestFocus)
        return this
    }

    private fun SemanticsNodeInteraction.typeIn(text: String) {
        focus().performTextReplacement(text)
    }

    private fun SemanticsNodeInteraction.text(): String? =
        fetchSemanticsNode().config.getOrNull(SemanticsProperties.EditableText)?.text

    private fun amount() = compose.onNodeWithTag("amount")

    private fun assertQuickAmounts(present: Boolean) {
        for (pesos in listOf(50, 100, 500, 1000)) {
            compose.onAllNodes(hasTestTag("quick_amount_$pesos"))
                .assertCountEquals(if (present) 1 else 0)
        }
        if (present) for (label in quickAmounts) compose.await(button(label))
    }

    private fun assertFocusedWithOperators() = compose.await(hasContentDescription("Plus"))

    private fun hasContentDescription(text: String) =
        androidx.compose.ui.test.hasContentDescription(text)

    @Test
    fun tapReplacesFieldContent() {
        openAddScreen()
        amount().typeIn("250+500")
        compose.awaitText("= ₱750.00")

        compose.tap("₱100")
        compose.await(hasTestTag("amount"))
        assertEquals("100", amount().text())
        // As if "100" had been typed: no expression, so no preview chip.
        compose.awaitGone(hasText("= ₱", substring = true))

        compose.tap("₱1,000")
        assertEquals("1000", amount().text())
        compose.tap("₱50")
        assertEquals("50", amount().text())
        compose.tap("₱500")
        assertEquals("500", amount().text())
        compose.onAllNodes(hasText("= ₱", substring = true)).assertCountEquals(0)
    }

    @Test
    fun operatorButtonsStillAppend() {
        openAddScreen()
        amount().typeIn("250")
        compose.tapDescribed("Plus")
        assertEquals("250+", amount().text())
        // After an operator, the quick amount is the next number of the expression.
        compose.tap("₱100")
        assertEquals("250+100", amount().text())
        compose.awaitText("= ₱350.00")

        // The operators carry on appending as before.
        compose.tapDescribed("Times")
        assertEquals("250+100*", amount().text())
    }

    @Test
    fun buttonsAbsentOnSetupScreens() {
        UiData.wallet("Cash", 100_000)
        UiData.category("Food")
        UiData.finishOnboarding()
        compose.tap("Settings")

        // Wallet initial balance.
        compose.scrollAndTap("Wallets")
        compose.tapDescribed("Add wallet")
        compose.awaitText("New wallet")
        compose.field("Initial balance").focus()
        assertFocusedWithOperators()
        assertQuickAmounts(present = false)
        compose.tapDescribed("Back")
        compose.tapDescribed("Back")
        compose.await(button("Appearance"))

        // Budget amount.
        compose.scrollAndTap("Budgets")
        compose.tapDescribed("Add budget")
        compose.field("Budget amount per period").focus()
        assertFocusedWithOperators()
        assertQuickAmounts(present = false)
        compose.tapDescribed("Back")
        compose.tapDescribed("Back")
        compose.await(button("Appearance"))

        // Preset amount.
        compose.scrollAndTap("Presets")
        compose.tapDescribed("Add preset")
        compose.await(hasTestTag("amount"))
        amount().focus()
        assertFocusedWithOperators()
        assertQuickAmounts(present = false)
    }

    @Test
    fun buttonsPresentOnTransactionSplitAndFee() {
        openAddScreen()
        amount().focus()
        assertFocusedWithOperators()
        assertQuickAmounts(present = true)

        // Split amounts.
        compose.scrollAndTap("Split into categories")
        compose.await(hasTestTag("split_amount_0"))
        compose.onNodeWithTag("split_amount_0").focus()
        assertFocusedWithOperators()
        assertQuickAmounts(present = true)
        compose.onNodeWithTag("split_amount_0").typeIn("250+500")
        compose.tap("₱500")
        assertEquals("500", compose.onNodeWithTag("split_amount_0").text())

        // The fee of a transfer.
        compose.tap("Transfer")
        compose.await(hasTestTag("fee"))
        compose.onNodeWithTag("fee").focus()
        assertFocusedWithOperators()
        assertQuickAmounts(present = true)
        compose.tap("₱50")
        assertEquals("50", compose.onNodeWithTag("fee").text())
    }
}
