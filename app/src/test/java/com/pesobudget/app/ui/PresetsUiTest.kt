package com.pesobudget.app.ui

import android.os.Looper
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.ComposeTimeoutException
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.longClick
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import com.pesobudget.app.MainActivity
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** Transaction presets through the real activity, database and screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class PresetsUiTest {
    val compose = createAndroidComposeRule<MainActivity>()

    // TEMPORARY DIAGNOSTICS (removed before the fix is committed).
    private val diagnostics = org.junit.rules.TestRule { base, _ ->
        object : org.junit.runners.model.Statement() {
            override fun evaluate() {
                try {
                    base.evaluate()
                } catch (t: Throwable) {
                    throw AssertionError("${t.message}\nDIAG: ${diagnose()}", t)
                }
            }
        }
    }

    @get:Rule
    val chain: org.junit.rules.RuleChain =
        org.junit.rules.RuleChain.outerRule(compose).around(diagnostics)

    private fun dump(node: androidx.compose.ui.semantics.SemanticsNode, depth: Int, out: StringBuilder) {
        out.append("\n").append("  ".repeat(depth)).append(node.boundsInRoot)
        for ((key, value) in node.config) {
            val text = value.toString().take(80)
            out.append(" ").append(key.name).append("=").append(text)
        }
        for (child in node.children) dump(child, depth + 1, out)
    }

    private fun diagnose(): String = buildString {
        val looper = shadowOf(Looper.getMainLooper())
        append("looper idle=").append(looper.isIdle).append(" next=").append(looper.nextScheduledTaskTime)
        append(" activity=").append(compose.activity.lifecycle.currentState)
        try {
            val roots = compose.onAllNodes(androidx.compose.ui.test.isRoot(), useUnmergedTree = true)
                .fetchSemanticsNodes()
            append("\nroots=").append(roots.size)
            for (root in roots) {
                val view = (root.root as? androidx.compose.ui.node.RootForTest)?.view
                append("\nROOT lifecycle=")
                append(view?.let { androidx.lifecycle.findViewTreeLifecycleOwner(it)?.lifecycle?.currentState })
                append(" size=").append(view?.width).append("x").append(view?.height)
                if (view?.let { androidx.lifecycle.findViewTreeLifecycleOwner(it) } != null) {
                    // Only the sheet window's tree is of interest.
                }
                val tree = StringBuilder()
                dump(root, 1, tree)
                if (tree.contains("preset_sheet")) append(tree.toString().take(3500))
            }
        } catch (e: Throwable) {
            append("\ndiag failed: $e")
        }
    }

    private val addButton = hasContentDescription("Add transaction")
    private val sheet = hasTestTag("preset_sheet")
    private val prompt = hasTestTag("name_prompt")

    /**
     * Long presses the Add button until [ready] is on screen. A gesture that lands while the
     * activity is still settling can be lost, so it is repeated rather than waited on.
     */
    private fun openSheet(ready: SemanticsMatcher = sheet) {
        compose.await(addButton)
        repeat(3) {
            if (compose.onAllNodes(sheet).fetchSemanticsNodes().isEmpty()) {
                compose.onNode(addButton).performTouchInput { longClick() }
            }
            try {
                compose.waitUntil(8_000) {
                    compose.onAllNodes(ready).fetchSemanticsNodes().isNotEmpty()
                }
                return
            } catch (_: ComposeTimeoutException) {
                // Try the gesture again.
            }
        }
        compose.await(ready)
    }

    /** Long press, then the preset with this id. */
    private fun startFromPreset(id: Long) {
        openSheet(hasTestTag("preset_$id"))
        compose.onNodeWithTag("preset_$id").performClick()
        compose.awaitGone(sheet)
        compose.awaitText("Add transaction")
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        try {
            compose.waitUntil(20_000) {
                shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))
                condition()
            }
        } catch (e: Throwable) {
            throw AssertionError("Never happened: $what. On screen: ${compose.textOnScreen()}", e)
        }
    }

    @Test
    fun longPressAddOpensPresetSheet() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        val bank = UiData.wallet("Bank", 100_000, WalletType.BANK)
        UiData.simplePreset("Lunch", cash, food, 15_000)
        UiData.preset(
            "Top up", TransactionType.TRANSFER, bank, 50_000, toWalletId = cash, fee = 2_500,
        )
        UiData.finishOnboarding()

        openSheet()
        // In their saved order, each with what it would record.
        compose.await(hasText("Lunch") and hasClickAction())
        compose.await(hasText("Expense · ₱150.00 · Cash → Food", substring = true))
        compose.await(hasText("Transfer · ₱500.00 · Bank → Cash · fee ₱25.00", substring = true))
        // Nothing was opened by the long press itself.
        compose.onNodeWithTag("save").assertDoesNotExist()
    }

    @Test
    fun tapPresetPrefillsAddScreenAndSavesAsTransaction() {
        val cash = UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val food = UiData.category("Food")
        // 50.00 in all: 40.00 of rent, hidden from statistics, and 10.00 of food.
        val id = UiData.preset(
            "Monthly", TransactionType.EXPENSE, cash, 5_000, note = "Month",
            splits = listOf(
                SplitDraft(rent, 4_000, excludedFromStatistics = true),
                SplitDraft(food, 1_000),
            ),
        )
        UiData.finishOnboarding()

        startFromPreset(id)
        compose.await(button("From preset: Monthly"))
        compose.await(hasTestTag("amount"))
        compose.onNodeWithTag("amount").assertTextContains("50", substring = true)
        compose.onNodeWithTag("note").assertTextContains("Month", substring = true)
        compose.onNodeWithTag("hide_split_0").performScrollTo().assertIsOn()
        compose.onNodeWithTag("hide_split_1").performScrollTo().assertIsOff()
        compose.onNode(hasTestTag("hide_from_statistics")).assertDoesNotExist()

        // Removing the chip leaves what the preset filled in.
        compose.onNode(button("From preset: Monthly")).performScrollTo().performClick()
        compose.awaitGone(button("From preset: Monthly"))
        compose.onNodeWithTag("amount").assertTextContains("50", substring = true)
        compose.onNodeWithTag("hide_split_0").performScrollTo().assertIsOn()

        compose.onNodeWithTag("save").performClick()
        compose.awaitGone(hasTestTag("save"))
        assertEquals(1, UiData.transactionCount())
        assertEquals(listOf(true, false), UiData.splitFlags(UiData.latest().transaction.id))
        // The preset itself is unchanged.
        assertEquals(listOf("Monthly"), UiData.presetNames())

        compose.tap("Statistics")
        compose.awaitAmount("expense", "₱10.00")
        compose.awaitText("1 hidden")
    }

    @Test
    fun transferPresetPrefillsFeeFields() {
        val bank = UiData.wallet("Bank", 100_000, WalletType.BANK)
        val cash = UiData.wallet("Cash", 0)
        val id = UiData.preset(
            "Top up", TransactionType.TRANSFER, bank, 50_000, toWalletId = cash, fee = 2_500,
            feePayer = FeePayer.DESTINATION,
        )
        UiData.finishOnboarding()

        startFromPreset(id)
        compose.await(button("From preset: Top up"))
        compose.await(hasTestTag("fee"))
        compose.onNodeWithTag("amount").assertTextContains("500", substring = true)
        compose.onNodeWithTag("fee").performScrollTo().assertTextContains("25", substring = true)
        compose.onNode(button("Destination")).performScrollTo().assertIsSelected()
        compose.await(hasText("Bank", substring = true))
        compose.await(hasText("Cash", substring = true))

        compose.onNodeWithTag("save").performClick()
        compose.awaitGone(hasTestTag("save"))
        val saved = UiData.latest().transaction
        assertEquals(TransactionType.TRANSFER, saved.type)
        assertEquals(2_500L, saved.feeAmount)
        assertEquals(FeePayer.DESTINATION, saved.feePayer)
        assertEquals(50_000L, saved.amount)
    }

    @Test
    fun saveAsPresetFromAddDoesNotSaveTheTransaction() {
        UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.finishOnboarding()

        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
        compose.onNodeWithTag("amount").performTextReplacement("100")
        compose.choose("Category", "Food")
        compose.onNodeWithTag("note").performTextReplacement("Lunch out")
        compose.tapDescribed("More options")
        compose.tap("Save as preset")
        compose.await(prompt)
        // The name starts from the note, and can be changed.
        compose.onNodeWithTag("name_prompt_field").assertTextContains("Lunch out")
        compose.tap("Save preset")
        compose.awaitText("Preset saved")

        assertEquals(listOf("Lunch out"), UiData.presetNames())
        val saved = UiData.presets().single()
        assertEquals(10_000L, saved.preset.amount)
        assertEquals(listOf(food), saved.orderedSplits().map { it.split.categoryId })
        // The transaction was not saved, and the screen is still open for it.
        assertEquals(0, UiData.transactionCount())
        compose.onNodeWithTag("amount").assertTextContains("100", substring = true)
        // The message sits over the Save button until it times out.
        compose.awaitGone(hasText("Preset saved"))
        compose.onNodeWithTag("save").performClick()
        compose.awaitGone(hasTestTag("save"))
        assertEquals(1, UiData.transactionCount())
        assertEquals(1, UiData.presets().size)
    }

    @Test
    fun saveAsPresetFromHistoryCopiesSplitsAndFlags() {
        val cash = UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val food = UiData.category("Food")
        val lunch = UiData.tag(food, "lunch")
        UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Month",
            SplitDraft(rent, 4_000, excludedFromStatistics = true),
            SplitDraft(food, 1_000, tagIds = setOf(lunch)),
        )
        UiData.finishOnboarding()

        compose.tap("History")
        val row = button("Month", substring = true)
        compose.await(row)
        compose.onNode(row).performTouchInput { longClick() }
        compose.tap("Save as preset")
        compose.await(prompt)
        compose.onNodeWithTag("name_prompt_field").assertTextContains("Month")
        compose.tap("Save preset")
        compose.awaitText("Preset saved")

        val preset = UiData.presets().single()
        assertEquals("Month", preset.preset.name)
        assertEquals(cash, preset.preset.walletId)
        assertEquals(5_000L, preset.preset.amount)
        val splits = preset.orderedSplits()
        assertEquals(listOf(rent, food), splits.map { it.split.categoryId })
        assertEquals(listOf(4_000L, 1_000L), splits.map { it.split.amount })
        // The flag is per split: only the rent split is hidden.
        assertEquals(listOf(true, false), splits.map { it.split.excludedFromStatistics })
        assertEquals(listOf(emptyList(), listOf(lunch)), splits.map { s -> s.tags.map { it.id } })
        // The transaction itself is as it was.
        assertEquals(1, UiData.transactionCount())
    }

    @Test
    fun archivedWalletInPresetLeavesFieldEmptyWithHint() {
        val bank = UiData.wallet("Bank", 0, WalletType.BANK)
        UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val id = UiData.simplePreset("Rent", bank, rent, 5_000)
        UiData.archiveWallet(bank)
        UiData.archiveCategory(rent)
        UiData.finishOnboarding()

        startFromPreset(id)
        compose.await(button("From preset: Rent"))
        compose.awaitText("Wallet 'Bank' is archived — choose another")
        compose.awaitText("Category 'Rent' is archived — choose another")
        // Nothing was substituted: neither wallet nor category is chosen.
        compose.onNode(hasText("Bank · ", substring = true)).assertDoesNotExist()
        compose.onNode(hasText("Cash · ", substring = true)).assertDoesNotExist()
        compose.onNodeWithTag("amount").assertTextContains("50", substring = true)
        // The usual checks still run on Save.
        compose.onNodeWithTag("save").performClick()
        compose.awaitText("Choose a wallet")
        assertEquals(0, UiData.transactionCount())
        assertEquals(listOf("Rent"), UiData.presetNames())

        // Choosing another wallet clears its hint.
        compose.choose("Wallet", "Cash")
        compose.awaitGone(hasText("Wallet 'Bank' is archived — choose another"))
    }

    @Test
    fun presetsEmptyStateOffersCreateShortcut() {
        UiData.wallet("Cash", 100_000)
        UiData.finishOnboarding()

        openSheet()
        compose.awaitText("No presets yet")
        compose.awaitText("Save one from the Add screen, or create it in Settings → Presets")
        compose.tap("Create preset")
        // Settings → Presets, whose own list is empty too.
        compose.await(hasContentDescription("Add preset"))
        compose.awaitGone(sheet)
        compose.awaitText("Presets")
    }

    @Test
    fun reorderPresetsPersistsAcrossRestart() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        val a = UiData.simplePreset("A", cash, food)
        val b = UiData.simplePreset("B", cash, food)
        val c = UiData.simplePreset("C", cash, food)
        UiData.finishOnboarding()

        compose.tap("Settings")
        compose.tap("Presets")
        compose.await(hasTestTag("preset_row_$a"))
        compose.tapDescribed("Options for A")
        compose.tap("Move down")
        waitFor("A after B") { UiData.presetNames() == listOf("B", "A", "C") }

        compose.activityRule.scenario.recreate()
        compose.await(hasTestTag("preset_row_$a"))
        assertEquals(listOf("B", "A", "C"), UiData.presetNames())
        fun top(id: Long) = compose.onNodeWithTag("preset_row_$id").fetchSemanticsNode()
            .boundsInRoot.top
        assertTrue(top(b) < top(a))
        assertTrue(top(a) < top(c))
    }
}
