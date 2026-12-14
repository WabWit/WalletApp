package com.pesobudget.app.ui

import android.os.Looper
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.WalletType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** Custom totals through the real activity, database and screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class CustomTotalsUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val add = hasContentDescription("Add custom total")
    private val sheet = hasTestTag("total_sheet")

    /** The card of a total on the Dashboard. */
    private fun card(name: String) = hasText(name) and hasClickAction()

    /** Settings → Custom totals; the list may already be showing. */
    private fun openList() {
        if (compose.onAllNodes(add).fetchSemanticsNodes().isNotEmpty()) return
        compose.tap("Settings")
        compose.await(button("Custom totals") or add)
        if (compose.onAllNodes(button("Custom totals")).fetchSemanticsNodes().isNotEmpty()) {
            compose.onNode(button("Custom totals")).performClick()
        }
        compose.await(add)
    }

    /** Sub-screens have no bottom bar, so back out of them first. */
    private fun openDashboard() {
        val back = hasContentDescription("Back")
        compose.await(button("Dashboard") or back)
        while (compose.onAllNodes(button("Dashboard")).fetchSemanticsNodes().isEmpty()) {
            compose.onNode(back).performClick()
            compose.await(button("Dashboard") or back)
        }
        compose.tap("Dashboard")
        compose.await(hasText("Net worth"))
    }

    private fun check(tag: String) {
        compose.await(hasTestTag(tag))
        compose.onNode(hasTestTag(tag)).performScrollTo().performClick()
    }

    private fun typeName(name: String) {
        compose.await(hasSetTextAction() and hasText("Name"))
        compose.field("Name").performTextReplacement(name)
    }

    @Test
    fun createByTypeTotalShowsCardOnDashboard() {
        UiData.wallet("Purse", 100_000)
        UiData.wallet("Main", 250_000, WalletType.BANK)
        UiData.wallet("Ipon", 50_000, WalletType.SAVINGS)
        UiData.finishOnboarding()
        compose.await(hasText("Net worth"))
        // Nothing to show before a total exists.
        compose.onNode(hasText("My totals")).assertDoesNotExist()

        openList()
        compose.tapDescribed("Add custom total")
        typeName("Liquid")
        check("type_BANK")
        check("type_SAVINGS")
        compose.awaitAmount("total_preview", "₱3,000.00")
        compose.scrollAndTap("Save total")
        compose.awaitText("Liquid")
        assertEquals(listOf("Liquid"), UiData.customTotalNames())

        openDashboard()
        compose.await(card("Liquid"))
        compose.onNode(card("Liquid"))
            .assert(hasText("₱3,000.00"))
            .assert(hasText("2 wallets · Bank, Savings"))
        compose.onNode(hasText("My totals")).assertExists()
    }

    @Test
    fun byTypeTotalUpdatesWhenANewWalletIsCreated() {
        UiData.wallet("Main", 200_000, WalletType.BANK)
        UiData.customTotalByType("Banks", WalletType.BANK)
        UiData.finishOnboarding()
        compose.await(card("Banks"))
        compose.onNode(card("Banks"))
            .assert(hasText("₱2,000.00"))
            .assert(hasText("1 wallet · Bank"))

        UiData.wallet("Second", 30_000, WalletType.BANK)
        UiData.wallet("Purse", 9_900)

        compose.await(card("Banks") and hasText("₱2,300.00"))
        compose.onNode(card("Banks")).assert(hasText("2 wallets · Bank"))
    }

    @Test
    fun hiddenTotalDoesNotRenderOnDashboard() {
        UiData.wallet("Main", 200_000, WalletType.BANK)
        UiData.customTotalByType("Banks", WalletType.BANK)
        UiData.finishOnboarding()
        compose.await(card("Banks"))

        openList()
        val toggle = hasContentDescription("Show Banks on Dashboard")
        compose.await(toggle)
        compose.onNode(toggle).assertIsOn().performClick()
        compose.await(toggle and isOff())
        assertFalse(runBlocking { container().customTotals.getAll().single().total.isVisible })

        openDashboard()
        compose.await(hasText("Net worth"))
        compose.awaitGone(card("Banks"))
        compose.onNode(hasText("My totals")).assertDoesNotExist()
        // The total is still there to be switched back on.
        assertEquals(listOf("Banks"), UiData.customTotalNames())
    }

    @Test
    fun tappingCardListsMatchedWalletsAndSum() {
        UiData.wallet("Purse", 100_000)
        UiData.wallet("Main", 250_000, WalletType.BANK)
        UiData.wallet("Ipon", 50_000, WalletType.SAVINGS)
        val old = UiData.wallet("Old", 0, WalletType.BANK)
        runBlocking { container().wallets.archive(old) }
        UiData.customTotalByType("Liquid", WalletType.BANK, WalletType.SAVINGS)
        UiData.finishOnboarding()
        compose.await(card("Liquid"))

        compose.onNode(card("Liquid")).performClick()
        compose.await(sheet)
        fun inSheet(text: String) = hasText(text) and hasAnyAncestor(sheet)
        compose.await(inSheet("Main"))
        compose.onNode(inSheet("Main")).assert(hasText("₱2,500.00"))
        compose.onNode(inSheet("Ipon")).assert(hasText("₱500.00"))
        compose.onNode(inSheet("Purse")).assertDoesNotExist()
        compose.onNode(inSheet("Old")).assertDoesNotExist()
        compose.awaitAmount("total_sheet_sum", "₱3,000.00")
    }

    @Test
    fun deletingTotalRemovesCardAndSectionWhenLast() {
        UiData.wallet("Main", 200_000, WalletType.BANK)
        UiData.customTotalByType("Banks", WalletType.BANK)
        UiData.customTotalByType("Everything", *WalletType.entries.toTypedArray())
        UiData.finishOnboarding()
        compose.await(card("Banks"))

        deleteFromEditor("Banks")
        openDashboard()
        compose.awaitGone(card("Banks"))
        compose.await(card("Everything"))
        compose.onNode(hasText("My totals")).assertExists()

        deleteFromEditor("Everything")
        openDashboard()
        compose.awaitGone(card("Everything"))
        compose.awaitGone(hasText("My totals"))
        assertEquals(emptyList<String>(), UiData.customTotalNames())
    }

    /** Opens the total from the list, deletes it and confirms. */
    private fun deleteFromEditor(name: String) {
        openList()
        compose.await(hasText(name) and hasClickAction())
        compose.onNode(hasText(name) and hasClickAction()).performClick()
        compose.scrollAndTap("Delete total")
        compose.await(hasText("Delete custom total?"))
        compose.tap("Delete")
        compose.await(add)
    }

    @Test
    fun duplicateNameShowsInlineError() {
        UiData.wallet("Main", 200_000, WalletType.BANK)
        UiData.customTotalByType("Liquid", WalletType.BANK)
        UiData.finishOnboarding()

        openList()
        compose.tapDescribed("Add custom total")
        typeName("liquid")
        check("type_BANK")
        compose.scrollAndTap("Save total")

        compose.await(hasText("already exists", substring = true))
        // Still on the editor, and nothing was saved.
        compose.onNode(button("Save total")).assertExists()
        assertEquals(listOf("Liquid"), UiData.customTotalNames())
    }

    @Test
    fun emptySelectionBlocksSave() {
        UiData.wallet("Main", 200_000, WalletType.BANK)
        UiData.finishOnboarding()

        openList()
        compose.tapDescribed("Add custom total")
        typeName("Nothing yet")
        compose.scrollAndTap("Save total")
        compose.await(hasTestTag("selection_error") and hasText("Choose at least one wallet type."))
        assertEquals(emptyList<String>(), UiData.customTotalNames())

        compose.scrollAndTap("Specific wallets")
        compose.scrollAndTap("Save total")
        compose.await(hasTestTag("selection_error") and hasText("Choose at least one wallet."))
        assertEquals(emptyList<String>(), UiData.customTotalNames())
    }

    @Test
    fun movingATotalDownSavesTheOrder() {
        UiData.wallet("Main", 200_000, WalletType.BANK)
        UiData.customTotalByType("First", WalletType.BANK)
        UiData.customTotalByType("Second", WalletType.BANK)
        UiData.finishOnboarding()

        openList()
        compose.tapDescribed("Options for First")
        compose.tap("Move down")
        compose.waitUntil(20_000) {
            shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
            UiData.customTotalNames() == listOf("Second", "First")
        }
    }
}
