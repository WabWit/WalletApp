package com.pesobudget.app.ui

import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Hiding single splits from statistics, through the real activity, database and screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class HiddenFromStatsUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val mark = hasContentDescription("Hidden from statistics")
    private val sheet = hasTestTag("hidden_sheet")

    private fun split(category: Long, amount: Long, hidden: Boolean = false) =
        SplitDraft(category, amount, excludedFromStatistics = hidden)

    /** History → the transaction with this note, in the editor. */
    private fun openFromHistory(note: String) {
        compose.tap("History")
        val row = button(note, substring = true)
        compose.await(row)
        compose.onNode(row).performClick()
        compose.awaitText("Edit transaction")
    }

    private fun flip(tag: String) = compose.onNodeWithTag(tag).performScrollTo().performClick()

    private fun inSheetRow(splitId: Long) = hasTestTag("hidden_split_$splitId")

    @Test
    fun hidingOneSplitOfATwoSplitExpenseHidesOnlyThatAmount() {
        val cash = UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val food = UiData.category("Food")
        // 50.00 in all: 40.00 of rent and 10.00 of food.
        val id = UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Month", split(rent, 4_000), split(food, 1_000),
        )
        UiData.finishOnboarding()

        openFromHistory("Month")
        // The transaction has splits, so the switches are on the splits.
        compose.await(hasTestTag("hide_split_0"))
        compose.onNode(hasTestTag("hide_from_statistics")).assertDoesNotExist()
        compose.onNodeWithTag("hide_split_0").performScrollTo().assertIsOff()
        compose.onNodeWithTag("hide_split_1").performScrollTo().assertIsOff()
        flip("hide_split_0")
        compose.onNodeWithTag("hide_split_0").assertIsOn()
        compose.onNodeWithTag("hide_split_1").assertIsOff()
        compose.onNodeWithTag("save").performClick()
        compose.await(mark)

        assertEquals(listOf(true, false), UiData.splitFlags(id))
        compose.tap("Statistics")
        compose.awaitAmount("expense", "₱10.00")
        compose.awaitAmount("net", "-₱10.00")
        compose.awaitText("1 hidden")
        // The wallet still paid all of it.
        assertEquals(95_000, UiData.balanceOf(cash))
    }

    @Test
    fun splitIncomeCategoryAndFlags() {
        val bank = UiData.wallet("Bank", 0)
        val rent = UiData.category("Rent", CategoryType.INCOME)
        val gifts = UiData.category("Gifts", CategoryType.INCOME)
        // 50.00 received: 40.00 of rent income hidden, 10.00 of gifts shown.
        val id = UiData.splitTransaction(
            bank, TransactionType.INCOME, "Pay day",
            split(rent, 4_000, hidden = true), split(gifts, 1_000),
        )
        UiData.finishOnboarding()

        compose.tap("Statistics")
        compose.awaitAmount("income", "₱10.00")
        compose.awaitText("1 hidden")
        // Only the rent split is in the sheet.
        compose.scrollAndTap("1 hidden")
        compose.await(sheet)
        val splitIds = UiData.splitIds(id)
        compose.await(inSheetRow(splitIds[0]))
        compose.onNode(inSheetRow(splitIds[1])).assertDoesNotExist()
        compose.onNode(hasText("Rent") and hasAnyAncestor(inSheetRow(splitIds[0]))).assertExists()
        compose.onNode(hasText("+₱40.00") and hasAnyAncestor(inSheetRow(splitIds[0]))).assertExists()
        compose.onNode(hasText("Gifts") and hasAnyAncestor(sheet)).assertDoesNotExist()

        // The shown split is Gifts, with 10.00; Rent has nothing in statistics.
        val visible = runBlockingSplits(id).filter { !it.second }
            .groupBy({ it.first }, { it.third }).mapValues { it.value.sum() }
        assertEquals(mapOf("Gifts" to 1_000L), visible)

        // The editor shows the same: Rent's switch is on and Gifts' is off.
        compose.onNode(button("Edit") and hasAnyAncestor(inSheetRow(splitIds[0]))).performClick()
        compose.awaitText("Edit transaction")
        compose.await(hasTestTag("hide_split_0"))
        compose.onNodeWithTag("hide_split_0").performScrollTo().assertIsOn()
        compose.onNodeWithTag("hide_split_1").performScrollTo().assertIsOff()
    }

    /** Category, hidden flag and amount of each split of a transaction. */
    private fun runBlockingSplits(id: Long): List<Triple<String, Boolean, Long>> =
        kotlinx.coroutines.runBlocking {
            container().transactions.get(id)!!.splits.map {
                Triple(it.category.name, it.split.excludedFromStatistics, it.split.amount)
            }
        }

    @Test
    fun hiddenSheetListsHiddenSplits() {
        val cash = UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val bills = UiData.category("Bills")
        val food = UiData.category("Food")
        val big = UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Month",
            split(rent, 4_000, hidden = true), split(bills, 2_000, hidden = true),
            split(food, 1_000),
        )
        val kape = UiData.expense(cash, food, 300, note = "Kape", hidden = true)
        UiData.expense(cash, food, 500, note = "Plain")
        UiData.finishOnboarding()

        compose.tap("Statistics")
        // Three hidden splits in two transactions.
        compose.awaitText("3 hidden")
        compose.awaitAmount("expense", "₱15.00")
        compose.scrollAndTap("3 hidden")
        compose.await(sheet)

        val (rentId, billsId, foodId) = UiData.splitIds(big)
        val kapeId = UiData.splitIds(kape).single()
        // Two hidden splits of one transaction are two rows; the shown one is not listed.
        compose.await(inSheetRow(rentId))
        compose.await(inSheetRow(billsId))
        compose.await(inSheetRow(kapeId))
        compose.onNode(inSheetRow(foodId)).assertDoesNotExist()
        fun inRow(id: Long, text: String) =
            hasText(text) and hasAnyAncestor(inSheetRow(id))
        compose.onNode(inRow(rentId, "Rent")).assertExists()
        compose.onNode(inRow(rentId, "-₱40.00")).assertExists()
        compose.onNode(inRow(rentId, "Month")).assertExists()
        compose.onNode(inRow(rentId, "Cash")).assertExists()
        compose.onNode(inRow(billsId, "Bills")).assertExists()
        compose.onNode(inRow(billsId, "-₱20.00")).assertExists()
        compose.onNode(inRow(kapeId, "Kape")).assertExists()
        compose.onNode(inRow(kapeId, "-₱3.00")).assertExists()
        assertEquals(
            3,
            compose.onAllNodes(
                androidx.compose.ui.test.SemanticsMatcher("tag starts with hidden_split_") {
                    it.config.getOrNull(androidx.compose.ui.semantics.SemanticsProperties.TestTag)
                        ?.startsWith("hidden_split_") == true
                },
            ).fetchSemanticsNodes().size,
        )
    }

    @Test
    fun showInStatisticsUnhidesOnlyThatSplit() {
        val cash = UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val bills = UiData.category("Bills")
        val food = UiData.category("Food")
        val id = UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Month",
            split(rent, 4_000, hidden = true), split(bills, 2_000, hidden = true),
            split(food, 1_000),
        )
        UiData.finishOnboarding()

        compose.tap("Statistics")
        compose.awaitAmount("expense", "₱10.00")
        compose.scrollAndTap("2 hidden")
        compose.await(sheet)
        val (rentId, billsId, _) = UiData.splitIds(id)
        compose.await(inSheetRow(billsId))
        compose.onNode(button("Show in statistics") and hasAnyAncestor(inSheetRow(billsId)))
            .performClick()

        // The sheet closes, Bills (20.00) counts again and Rent (40.00) still does not.
        compose.awaitGone(sheet)
        compose.awaitAmount("expense", "₱30.00")
        compose.awaitText("1 hidden")
        assertEquals(listOf(true, false, false), UiData.splitFlags(id))

        compose.scrollAndTap("1 hidden")
        compose.await(inSheetRow(rentId))
        compose.onNode(inSheetRow(billsId)).assertDoesNotExist()
        // Balances never depended on the flag.
        assertEquals(93_000, UiData.balanceOf(cash))
    }

    @Test
    fun historyEyeSlashShowsOnPartialHide() {
        val cash = UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val food = UiData.category("Food")
        val partial = UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Partial",
            split(rent, 4_000, hidden = true), split(food, 1_000),
        )
        UiData.expense(cash, food, 300, note = "Plain")
        UiData.finishOnboarding()

        compose.tap("History")
        val markButton = mark and hasClickAction()
        compose.await(markButton)
        // One mark, on the partly hidden transaction only.
        assertEquals(1, compose.onAllNodes(mark, useUnmergedTree = true).fetchSemanticsNodes().size)

        fun filterBy(choice: String) {
            compose.tapDescribed("Filters", substring = true)
            compose.scrollAndTap(choice)
            compose.scrollAndTap("Done")
            compose.awaitGone(button("Done"))
        }
        filterBy("Only hidden")
        compose.awaitGone(button("Plain", substring = true))
        compose.await(button("Partial", substring = true))
        filterBy("Only shown")
        compose.awaitGone(button("Partial", substring = true))
        compose.await(button("Plain", substring = true))
        compose.tap("Only shown")
        compose.await(button("Partial", substring = true))

        // Tapping the mark shows the whole transaction; Undo hides just what was hidden.
        compose.onNode(markButton).performClick()
        compose.awaitText("Shown in statistics")
        compose.awaitGone(mark)
        assertEquals(listOf(false, false), UiData.splitFlags(partial))
        compose.tap("Undo")
        compose.await(markButton)
        assertEquals(listOf(true, false), UiData.splitFlags(partial))
    }

    @Test
    fun hideAllInSplitModeTogglesAllSplits() {
        UiData.wallet("Cash", 100_000)
        UiData.category("Food")
        UiData.finishOnboarding()
        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
        compose.onNodeWithTag("amount").performTextReplacement("100")
        compose.scrollAndTap("Split into categories")
        compose.await(hasTestTag("split_amount_1"))
        compose.onNode(hasTestTag("hide_from_statistics")).assertDoesNotExist()

        val hideAll = hasTestTag("hide_all_splits")
        for (tag in listOf("hide_split_0", "hide_split_1")) {
            compose.onNodeWithTag(tag).performScrollTo().assertIsOff()
        }
        compose.onNode(hideAll).performScrollTo().assert(hasText("Hide all"))
        compose.onNode(hideAll).performClick()
        for (tag in listOf("hide_split_0", "hide_split_1")) {
            compose.onNodeWithTag(tag).performScrollTo().assertIsOn()
        }
        compose.onNode(hideAll).performScrollTo().assert(hasText("Show all"))

        // Turning one back on its own makes the action "Hide all" again.
        flip("hide_split_1")
        compose.onNodeWithTag("hide_split_0").performScrollTo().assertIsOn()
        compose.onNodeWithTag("hide_split_1").performScrollTo().assertIsOff()
        compose.onNode(hideAll).performScrollTo().assert(hasText("Hide all"))
        compose.onNode(hideAll).performClick()
        compose.onNodeWithTag("hide_split_1").performScrollTo().assertIsOn()
        compose.onNode(hideAll).performClick()
        for (tag in listOf("hide_split_0", "hide_split_1")) {
            compose.onNodeWithTag(tag).performScrollTo().assertIsOff()
        }
    }
}
