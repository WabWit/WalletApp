package com.pesobudget.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import com.pesobudget.app.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Reconciling a wallet from its edit screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class ReconcileUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val mark = hasContentDescription("Hidden from statistics")

    private fun openWalletEditor(name: String) {
        UiData.finishOnboarding()
        compose.tap("Settings")
        compose.scrollAndTap("Wallets")
        compose.await(button(name, substring = true))
        compose.onNode(button(name, substring = true)).performClick()
        compose.awaitText("Edit wallet")
    }

    private fun openPrompt(name: String) {
        compose.onNode(hasTestTag("reconcile")).performScrollTo().performClick()
        compose.awaitText("Enter your actual balance for $name")
    }

    private fun typeActual(text: String) {
        val field = compose.field("Actual balance")
        field.performSemanticsAction(SemanticsActions.RequestFocus)
        field.performTextReplacement(text)
    }

    @Test
    fun reconcileFromTheWalletScreenCreatesTheAdjustment() {
        val cash = UiData.wallet("Cash", 1_200_000)
        UiData.category("Food")
        openWalletEditor("Cash")

        openPrompt("Cash")
        typeActual("12432")
        compose.tap("Adjust balance")

        compose.await(hasText("Reconciled", substring = true))
        assertEquals(1_243_200L, UiData.balanceOf(cash))
        assertEquals(1, UiData.transactionCount())
        assertTrue(UiData.latestHidden())
    }

    @Test
    fun matchingBalanceSaysSoAndChangesNothing() {
        val cash = UiData.wallet("Cash", 1_200_000)
        openWalletEditor("Cash")

        openPrompt("Cash")
        typeActual("12000")
        compose.tap("Adjust balance")

        compose.awaitText("Already matches")
        assertEquals(1_200_000L, UiData.balanceOf(cash))
        assertEquals(0, UiData.transactionCount())
    }

    @Test
    fun cancelLeavesTheWalletAlone() {
        val cash = UiData.wallet("Cash", 1_200_000)
        openWalletEditor("Cash")

        openPrompt("Cash")
        typeActual("5")
        compose.tap("Cancel")

        compose.awaitGone(hasText("Enter your actual balance for Cash"))
        assertEquals(1_200_000L, UiData.balanceOf(cash))
        assertEquals(0, UiData.transactionCount())
    }

    @Test
    fun adjustmentTransactionAppearsInHistoryWithEyeSlash() {
        val cash = UiData.wallet("Cash", 100_000)
        runBlocking { container().reconciliation.reconcile(cash, 90_000) }
        UiData.finishOnboarding()
        compose.tap("History")

        compose.await(hasText("Reconciliation: Cash", substring = true))
        compose.onAllNodes(mark, useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodes(hasText("Reconciliation: Cash", substring = true)).assertCountEquals(1)
    }
}
