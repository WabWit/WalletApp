package com.pesobudget.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** History with each split as a row of its own, through the real activity and database. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class HistoryExpandedUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val showSeparately = hasContentDescription("Show splits separately")
    private val group = hasContentDescription("Group transactions")
    private val mark = hasContentDescription("Hidden from statistics")

    private fun openHistory() {
        UiData.finishOnboarding()
        compose.tap("History")
    }

    private fun expand() {
        compose.await(showSeparately)
        compose.onNode(showSeparately).performClick()
        compose.await(group)
    }

    private fun row(tag: String) = hasTestTag(tag)

    private fun parentRow(id: Long) = row("row_t$id")

    private fun splitRow(splitId: Long) = row("row_s$splitId")

    private fun split(category: Long, amount: Long, hidden: Boolean = false) =
        SplitDraft(category, amount, excludedFromStatistics = hidden)

    /** Everything the row says, in order. */
    private fun rowTexts(matcher: androidx.compose.ui.test.SemanticsMatcher): List<String> =
        compose.onNode(matcher).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }

    @Test
    fun multiSplitTransactionRendersAsNAndSplits() {
        val cash = UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val food = UiData.category("Food")
        val fun_ = UiData.category("Fun")
        val id = UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Month",
            split(rent, 40_000), split(food, 10_000), split(fun_, 5_000),
        )
        val splits = UiData.splitIds(id)
        openHistory()

        // Grouped: one row for the transaction.
        compose.await(parentRow(id))
        compose.onNode(hasText("3 splits", substring = true)).assertExists()
        compose.onAllNodes(hasTestTag("row_s${splits[0]}")).assertCountEquals(0)

        expand()
        for (split in splits) compose.await(splitRow(split))
        compose.onNode(hasText("Rent · Month")).assertExists()
        compose.onNode(hasText("Food · Month")).assertExists()
        compose.onNode(hasText("Fun · Month")).assertExists()
        // Each row has the amount of its own split and the wallet of it.
        compose.onNode(hasText("-₱400.00")).assertExists()
        compose.onNode(hasText("-₱100.00")).assertExists()
        compose.onNode(hasText("-₱50.00")).assertExists()
        compose.onAllNodes(hasTestTag("row_s${splits[0]}")).assertCountEquals(1)
        assertTrue(rowTexts(splitRow(splits[0])).any { it.contains("Cash") })
    }

    @Test
    fun singleSplitTransactionRendersSameInBothViews() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        val rent = UiData.category("Rent")
        val lunch = UiData.expense(cash, food, 2_500, note = "Siomai")
        // A split transaction as well, so that the list is seen to change.
        UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Month", split(rent, 4_000), split(food, 1_000),
        )
        val splitId = UiData.splitIds(lunch).single()
        openHistory()

        compose.await(parentRow(lunch))
        val grouped = rowTexts(parentRow(lunch))
        assertTrue(grouped.any { it.contains("Siomai") })

        expand()
        compose.await(splitRow(splitId))
        compose.awaitText("Rent · Month")
        assertEquals(grouped, rowTexts(splitRow(splitId)))
    }

    @Test
    fun transferRendersAsOneRowInExpanded() {
        val cash = UiData.wallet("Cash", 100_000)
        val bank = UiData.wallet("Bank", 100_000)
        val food = UiData.category("Food")
        val rent = UiData.category("Rent")
        val move = UiData.transfer(cash, bank, 5_000)
        UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Month", split(rent, 4_000), split(food, 1_000),
        )
        openHistory()

        compose.await(parentRow(move))
        compose.onAllNodes(hasText("Cash → Bank", substring = true)).assertCountEquals(1)

        expand()
        compose.awaitText("Rent · Month")
        // Still one row, and still from → to.
        compose.onAllNodes(parentRow(move)).assertCountEquals(1)
        compose.onAllNodes(hasText("Cash → Bank", substring = true)).assertCountEquals(1)
    }

    @Test
    fun parentRowHiddenInExpanded() {
        val cash = UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val food = UiData.category("Food")
        val id = UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Month", split(rent, 4_000), split(food, 1_000),
        )
        openHistory()
        compose.await(parentRow(id))
        compose.onNode(hasText("2 splits", substring = true)).assertExists()

        expand()
        compose.awaitText("Rent · Month")
        compose.onAllNodes(parentRow(id)).assertCountEquals(0)
        compose.onAllNodes(hasText("2 splits", substring = true)).assertCountEquals(0)
        compose.onAllNodes(hasText("Month")).assertCountEquals(0)
    }

    @Test
    fun searchFindsSplitsInExpanded() {
        val cash = UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val food = UiData.category("Food")
        UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Month", split(rent, 4_000), split(food, 1_000),
        )
        UiData.expense(cash, food, 2_500, note = "Lunch")
        openHistory()
        expand()
        compose.awaitText("Rent · Month")
        compose.awaitText("Food · Month")
        compose.awaitText("Lunch")

        compose.onNodeWithTag("search").performTextReplacement("Rent")
        compose.awaitGone(hasText("Lunch"))
        // Only the split of Rent is left, not its sibling in the same transaction.
        compose.awaitText("Rent · Month")
        compose.onAllNodes(hasText("Food · Month")).assertCountEquals(0)
    }

    @Test
    fun eyeSlashReflectsSplitFlag() {
        val cash = UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val food = UiData.category("Food")
        val fun_ = UiData.category("Fun")
        // Rent and food are hidden from statistics, fun is not.
        val id = UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Month",
            split(rent, 40_000, hidden = true), split(food, 10_000, hidden = true),
            split(fun_, 5_000),
        )
        val (rentSplit, foodSplit, funSplit) = UiData.splitIds(id)
        openHistory()
        compose.await(parentRow(id))
        // Grouped: one mark, for the transaction.
        compose.onAllNodes(mark, useUnmergedTree = true).assertCountEquals(1)

        expand()
        compose.await(splitRow(rentSplit))
        fun marked(splitId: Long) = mark and hasAnyAncestor(splitRow(splitId))
        compose.onAllNodes(marked(rentSplit), useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodes(marked(foodSplit), useUnmergedTree = true).assertCountEquals(1)
        compose.onAllNodes(marked(funSplit), useUnmergedTree = true).assertCountEquals(0)

        // The mark on a row shows that split in statistics, and no other.
        compose.onNode(marked(rentSplit), useUnmergedTree = true).performClick()
        compose.awaitText("Shown in statistics")
        compose.awaitGone(marked(rentSplit), unmerged = true)
        compose.onAllNodes(marked(foodSplit), useUnmergedTree = true).assertCountEquals(1)
        assertEquals(listOf(false, true, false), UiData.splitFlags(id))

        // Undo hides that split again.
        compose.tap("Undo")
        compose.await(marked(rentSplit), unmerged = true)
        assertEquals(listOf(true, true, false), UiData.splitFlags(id))
    }

    @Test
    fun swipeDeleteInExpandedDeletesWholeTransactionWithUndo() {
        val cash = UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val food = UiData.category("Food")
        val fun_ = UiData.category("Fun")
        val id = UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Month",
            split(rent, 40_000), split(food, 10_000), split(fun_, 5_000),
        )
        val splits = UiData.splitIds(id)
        assertEquals(45_000, UiData.balanceOf(cash))
        openHistory()
        expand()
        for (split in splits) compose.await(splitRow(split))

        compose.onNode(splitRow(splits[1])).performTouchInput { swipeLeft() }
        compose.awaitText("Transaction deleted")
        // All three rows go with the one transaction.
        compose.awaitText("No transactions yet")
        assertEquals(0, UiData.transactionCount())
        assertEquals(100_000, UiData.balanceOf(cash))

        compose.tap("Undo")
        compose.awaitText("Rent · Month")
        compose.awaitText("Food · Month")
        compose.awaitText("Fun · Month")
        assertEquals(1, UiData.transactionCount())
        assertEquals(45_000, UiData.balanceOf(cash))
    }

    @Test
    fun tappingExpandedRowOpensParentTransaction() {
        val cash = UiData.wallet("Cash", 100_000)
        val rent = UiData.category("Rent")
        val food = UiData.category("Food")
        val id = UiData.splitTransaction(
            cash, TransactionType.EXPENSE, "Month", split(rent, 40_000), split(food, 10_000),
        )
        val (_, foodSplit) = UiData.splitIds(id)
        openHistory()
        expand()
        compose.await(splitRow(foodSplit))

        compose.onNode(splitRow(foodSplit)).performClick()
        compose.awaitText("Edit transaction")
        // The whole transaction, with both of its splits, not just the row that was tapped.
        compose.await(hasTestTag("note"))
        compose.onNodeWithTag("note").assertTextContains("Month")
    }
}
