package com.pesobudget.app.ui

import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "Hide from statistics" through the real activity, database and screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class HiddenFromStatsFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val toggle = hasTestTag("hide_from_statistics")
    private val mark = hasContentDescription("Hidden from statistics")
    private val secondHint = hasText("If this money is earmarked", substring = true)

    private fun openTransaction(note: String) {
        val row = button(note, substring = true)
        compose.await(row)
        compose.onNode(row).performClick()
        compose.awaitText("Edit transaction")
        compose.await(toggle)
    }

    private fun save() = compose.onNodeWithTag("save").performClick()

    private fun flipToggle() = compose.onNode(toggle).performScrollTo().performClick()

    @Test
    fun togglingFlagRecomputesStatisticsImmediately() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.expense(cash, food, 3_000, note = "Kape")
        UiData.expense(cash, food, 12_000, note = "Siomai")
        UiData.finishOnboarding()

        compose.tap("Statistics")
        compose.awaitAmount("expense", "₱150.00")
        compose.onNode(button("1 hidden")).assertDoesNotExist()

        // Hide one in the editor.
        compose.tap("History")
        openTransaction("Siomai")
        compose.onNode(toggle).assertIsOff()
        compose.awaitText("Balances and budgets still update. Statistics will ignore it.")
        compose.onNode(secondHint).assertDoesNotExist()
        flipToggle()
        compose.onNode(toggle).assertIsOn()
        compose.await(secondHint, unmerged = true)
        save()
        compose.await(mark)

        compose.tap("Statistics")
        compose.awaitAmount("expense", "₱30.00")
        compose.awaitAmount("net", "-₱30.00")

        // Show it again from the sheet, which closes.
        compose.scrollAndTap("1 hidden")
        compose.awaitText("Hidden from statistics")
        compose.tap("Show in statistics")
        compose.awaitGone(hasTestTag("hidden_sheet"))
        compose.awaitAmount("expense", "₱150.00")
        compose.awaitGone(button("1 hidden"))

        assertFalse(UiData.latestHidden())
        assertEquals(85_000, UiData.balanceOf(cash))
    }

    @Test
    fun emptyStateWhenAllTransactionsAreHidden() {
        val cash = UiData.wallet("Cash", 100_000)
        val bank = UiData.wallet("Bank", 100_000, WalletType.BANK)
        val food = UiData.category("Food")
        val salary = UiData.category("Salary", CategoryType.INCOME)
        UiData.transfer(bank, cash, 10_000, fee = 1_500)
        UiData.expense(cash, salary, 50_000, "Bonus", type = TransactionType.INCOME, hidden = true)
        UiData.expense(cash, food, 2_500, note = "Siomai", hidden = true)
        UiData.finishOnboarding()

        compose.tap("Statistics")
        compose.awaitText("Everything in this period is hidden")
        compose.awaitText("2 hidden")
        // No blank charts and no zero totals; the fee, which cannot be hidden, stays.
        compose.onNode(hasText("Expenses by category")).assertDoesNotExist()
        compose.onNode(hasText("Daily spending")).assertDoesNotExist()
        for (tag in listOf("income", "expense", "net")) {
            assertTrue(tag, compose.onAllNodesWithTag(tag, true).fetchSemanticsNodes().isEmpty())
        }
        compose.awaitAmount("fees", "₱15.00")
        compose.onNode(hasText("Current wallet balances")).assertExists()

        compose.scrollAndTap("Show hidden")
        compose.await(hasTestTag("hidden_sheet"))
        compose.awaitText("Hidden from statistics")
        compose.await(hasText("Siomai", substring = true))
        compose.await(hasText("Bonus", substring = true))

        // Newest first, so the first action shows the expense again.
        val show = button("Show in statistics")
        compose.onAllNodes(show)[0].performClick()
        compose.awaitGone(hasTestTag("hidden_sheet"))
        compose.awaitGone(hasText("Everything in this period is hidden"))
        compose.awaitAmount("expense", "₱25.00")
        compose.awaitAmount("income", "₱0.00")
        compose.onNode(hasText("Expenses by category")).assertExists()
        compose.awaitText("1 hidden")

        // The sheet also leads to the editor.
        compose.scrollAndTap("1 hidden")
        compose.tap("Edit")
        compose.awaitText("Edit transaction")
        compose.await(toggle)
        compose.onNode(toggle).assertIsOn()
    }

    @Test
    fun theEditorOffersTheSwitchForExpensesAndIncomeOnly() {
        UiData.wallet("Cash", 100_000)
        UiData.category("Food")
        UiData.finishOnboarding()
        compose.tapDescribed("Add transaction")
        compose.await(toggle)
        compose.onNode(toggle).assertIsOff()
        flipToggle()

        compose.scrollAndTap("Transfer")
        compose.awaitGone(toggle)
        compose.scrollAndTap("Income")
        compose.await(toggle)
        compose.scrollAndTap("Expense")
        compose.await(toggle)
        // With splits, each split has its own switch instead of one for the transaction.
        compose.scrollAndTap("Split into categories")
        compose.await(hasTestTag("split_amount_1"))
        compose.awaitGone(toggle)
        compose.await(hasTestTag("hide_split_0"))
        compose.await(hasTestTag("hide_split_1"))
        compose.onNode(hasTestTag("hide_all_splits")).assertExists()
    }

    @Test
    fun aNewExpenseCanBeSavedHidden() {
        val cash = UiData.wallet("Cash", 100_000)
        UiData.category("Food")
        UiData.finishOnboarding()
        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
        compose.onNodeWithTag("amount").performTextReplacement("40")
        compose.choose("Category", "Food")
        flipToggle()
        save()

        compose.awaitAmount("available", "₱960.00")
        assertTrue(UiData.latestHidden())
        assertEquals(96_000, UiData.balanceOf(cash))
        // The dashboard marks it, without a button.
        compose.onNodeWithTag("dashboard").performScrollToNode(mark)
        compose.onNode(mark and hasText("Food", substring = true)).assertExists()
    }

    @Test
    fun theHistoryMarkShowsTheRowAgainWithUndoAndTheListCanBeFiltered() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.expense(cash, food, 3_000, note = "Kape")
        UiData.expense(cash, food, 12_000, note = "Siomai", hidden = true)
        UiData.finishOnboarding()
        compose.tap("History")
        val markButton = mark and hasClickAction()
        val shown = button("Kape", substring = true)
        val hidden = button("Siomai", substring = true)
        compose.await(markButton)

        compose.onNode(markButton).performClick()
        compose.awaitText("Shown in statistics")
        compose.awaitGone(mark)
        assertFalse(UiData.latestHidden())

        compose.tap("Undo")
        compose.await(markButton)
        assertTrue(UiData.latestHidden())

        fun filterBy(choice: String) {
            compose.tapDescribed("Filters", substring = true)
            compose.scrollAndTap(choice)
            compose.scrollAndTap("Done")
            compose.awaitGone(button("Done"))
        }
        filterBy("Only hidden")
        compose.awaitGone(shown)
        compose.await(hidden)
        filterBy("Only shown")
        compose.awaitGone(hidden)
        compose.await(shown)
        // Removing the active filter's chip brings everything back.
        compose.tap("Only shown")
        compose.await(hidden)
        compose.await(shown)
        assertEquals(85_000, UiData.balanceOf(cash))
    }
}
