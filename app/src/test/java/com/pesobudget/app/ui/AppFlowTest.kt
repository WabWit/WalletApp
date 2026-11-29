package com.pesobudget.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** The acceptance criteria exercised through the real activity, database and screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class AppFlowTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun assertNothingStored() {
        assertEquals(emptyList<String>(), UiData.walletNames())
        assertEquals(emptyList<String>(), UiData.categoryNames())
        assertEquals(0, UiData.transactionCount())
        assertEquals(0, UiData.budgetCount())
    }

    private fun openAddScreen() {
        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
    }

    private fun enterAmount(text: String) =
        compose.onNodeWithTag("amount").performTextReplacement(text)

    private fun save() = compose.onNodeWithTag("save").performClick()

    @Test
    fun onboardingCreatesOnlyWhatTheUserConfirms() {
        compose.awaitText("Know what you can spend")
        assertNothingStored()

        compose.tap("Get started")
        compose.awaitText("Create your first wallet")
        compose.field("Wallet name").performTextInput("Pocket")
        compose.field("Initial balance").performScrollTo().performTextInput("1500")
        compose.tap("Next")
        compose.awaitText("Pick your categories")
        compose.scrollAndTap("Groceries")
        assertNothingStored()

        compose.tap("Finish")
        compose.awaitAmount("available", "₱1,500.00")
        assertEquals(listOf("Pocket"), UiData.walletNames())
        assertEquals(listOf("Groceries"), UiData.categoryNames())
        assertEquals(0, UiData.transactionCount())
        assertEquals(0, UiData.budgetCount())
    }

    @Test
    fun skippingSetupLeadsToRealEmptyStatesEverywhere() {
        compose.tap("Skip")
        compose.awaitText("No wallets yet")
        compose.onNodeWithTag("dashboard")
            .performScrollToNode(hasText("No transactions yet"))

        compose.tap("History")
        compose.awaitText("No transactions yet")
        compose.tap("Statistics")
        compose.awaitText("No expenses in this period.")
        compose.awaitText("No spending to chart in this period.")
        compose.awaitText("Add a wallet to compare balances.")

        compose.tap("Settings")
        val screens = listOf(
            "Wallets" to "No wallets yet",
            "Categories" to "No categories yet",
            "Budgets" to "No budgets yet",
            "Appearance" to "Dark (default)",
            "Data" to "Export CSV",
            "About" to "All data stays on this device.",
        )
        for ((entry, expected) in screens) {
            compose.scrollAndTap(entry)
            compose.awaitText(expected)
            compose.tapDescribed("Back")
            compose.await(button("Appearance"))
        }

        openAddScreenWithoutWallet()
        assertNothingStored()
    }

    private fun openAddScreenWithoutWallet() {
        compose.tapDescribed("Add transaction")
        compose.awaitText("Add a wallet first")
        compose.tapDescribed("Back")
        compose.await(button("Appearance"))
    }

    @Test
    fun theDashboardPromptReopensSetup() {
        compose.tap("Skip")
        compose.tap("Set up")
        compose.awaitText("Know what you can spend")
        compose.tap("Skip")
        compose.awaitText("No wallets yet")
    }

    @Test
    fun addingAndEditingAnExpenseUpdatesBalancesBudgetsAndStatistics() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.monthlyBudget(food, 30_000)
        UiData.finishOnboarding()
        compose.awaitAmount("available", "₱1,000.00")
        compose.awaitAmount("safe_to_spend", "₱700.00")

        val before = System.currentTimeMillis()
        openAddScreen()
        enterAmount("240")
        compose.choose("Category", "Food")
        save()

        compose.awaitAmount("available", "₱760.00")
        compose.awaitAmount("safe_to_spend", "₱700.00")
        compose.onNodeWithTag("dashboard").performScrollToNode(hasText("80%"))
        assertEquals(76_000, UiData.balanceOf(cash))
        // A new transaction is dated now.
        assertTrue(UiData.latest().transaction.dateTime in before..System.currentTimeMillis())

        compose.tap("Statistics")
        compose.awaitAmount("expense", "₱240.00")

        compose.tap("History")
        compose.await(button("Food", substring = true))
        compose.onNode(button("Food", substring = true)).performClick()
        compose.awaitText("Edit transaction")
        compose.await(hasTestTag("amount"))
        enterAmount("350")
        save()

        compose.await(hasTestTag("history_list"))
        compose.tap("Statistics")
        compose.awaitAmount("expense", "₱350.00")
        compose.tap("Dashboard")
        compose.onNodeWithTag("dashboard").performScrollToNode(hasText("Available balance"))
        compose.awaitAmount("available", "₱650.00")
        // An overspent budget reserves nothing.
        compose.awaitAmount("safe_to_spend", "₱650.00")
        compose.onNodeWithTag("dashboard").performScrollToNode(hasText("116%"))
        assertEquals(1, UiData.transactionCount())
    }

    @Test
    fun aNewTransactionCanBeBackdatedWithTheDatePicker() {
        UiData.wallet("Cash", 100_000)
        UiData.monthlyBudget(UiData.category("Food"), 30_000)
        UiData.finishOnboarding()
        compose.awaitAmount("safe_to_spend", "₱700.00")

        openAddScreen()
        enterAmount("240")
        compose.choose("Category", "Food")
        // Far enough back to fall outside the current month.
        val earlier = LocalDate.now().minusDays(40)
        compose.onNode(hasContentDescription("Change date")).performScrollTo().performClick()
        compose.tapDescribed("Switch to text input mode")
        val dateField = hasSetTextAction() and hasAnyAncestor(isDialog())
        compose.await(dateField)
        compose.onNode(dateField)
            .performTextReplacement(earlier.format(DateTimeFormatter.ofPattern("MMddyyyy")))
        compose.tap("OK")
        compose.awaitGone(isDialog())
        save()

        // The balance moves, but this month's budget and spending do not.
        compose.awaitAmount("available", "₱760.00")
        compose.awaitAmount("safe_to_spend", "₱460.00")
        val saved = Instant.ofEpochMilli(UiData.latest().transaction.dateTime)
            .atZone(ZoneId.systemDefault())
            .toLocalDate()
        assertEquals(earlier, saved)
        compose.tap("Statistics")
        compose.awaitAmount("expense", "₱0.00")
    }

    @Test
    fun spendingFromSavingsWarnsOnceThenRecords() {
        val savings = UiData.wallet("Ipon", 50_000, WalletType.SAVINGS)
        UiData.category("Food")
        UiData.finishOnboarding()
        compose.awaitAmount("available", "₱0.00")
        compose.awaitAmount("net_worth", "₱500.00")

        openAddScreen()
        enterAmount("100")
        compose.choose("Category", "Food")
        save()
        compose.awaitText("Spend from savings?")
        assertEquals(0, UiData.transactionCount())

        compose.tap("Record expense")
        compose.awaitAmount("savings", "₱400.00")
        compose.awaitAmount("available", "₱0.00")
        compose.awaitAmount("net_worth", "₱400.00")
        assertEquals(1, UiData.transactionCount())
        assertEquals(40_000, UiData.balanceOf(savings))
    }

    @Test
    fun aTransferWithAFeeShowsAndAppliesItsEffectForEitherPayer() {
        val cash = UiData.wallet("Cash", 100_000)
        val bank = UiData.wallet("Bank", 50_000, WalletType.BANK)
        UiData.finishOnboarding()
        compose.awaitAmount("available", "₱1,500.00")

        openAddScreen()
        compose.tap("Transfer")
        enterAmount("200")
        compose.choose("To wallet", "Bank")
        compose.onNodeWithTag("fee").performScrollTo().performTextInput("15")
        compose.awaitText("₱1,000.00 → ₱785.00")
        compose.awaitText("₱500.00 → ₱700.00")

        compose.scrollAndTap("Destination")
        compose.awaitText("₱1,000.00 → ₱800.00")
        compose.awaitText("₱500.00 → ₱685.00")
        save()

        compose.awaitAmount("available", "₱1,485.00")
        assertEquals(80_000, UiData.balanceOf(cash))
        assertEquals(68_500, UiData.balanceOf(bank))
    }

    @Test
    fun splitsMustAddUpBeforeSaving() {
        UiData.wallet("Cash", 100_000)
        UiData.category("Food")
        UiData.finishOnboarding()
        openAddScreen()
        enterAmount("100")
        compose.scrollAndTap("Split into categories")
        compose.await(hasTestTag("split_amount_1"))

        compose.onNodeWithTag("split_amount_0").performScrollTo().performTextReplacement("60")
        compose.onNodeWithTag("split_amount_1").performScrollTo().performTextReplacement("30")
        compose.onNodeWithTag("save").assertIsNotEnabled()
        compose.onNodeWithTag("split_amount_1").performTextReplacement("41")
        compose.onNodeWithTag("save").assertIsNotEnabled()
        compose.onNodeWithTag("split_amount_1").performTextReplacement("40")
        compose.onNodeWithTag("save").assertIsEnabled()
        assertEquals(0, UiData.transactionCount())
    }

    @Test
    fun onlyTheSelectedCategorysTagsAreOffered() {
        UiData.wallet("Cash")
        val food = UiData.category("Food")
        val bills = UiData.category("Bills")
        UiData.tag(food, "lunch")
        UiData.tag(bills, "power")
        UiData.finishOnboarding()
        openAddScreen()

        compose.choose("Category", "Food")
        compose.awaitText("lunch")
        compose.awaitGone(hasText("power"))

        compose.choose("Category", "Bills")
        compose.awaitText("power")
        compose.awaitGone(hasText("lunch"))
    }

    @Test
    fun deletingFromHistoryCanBeUndone() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.expense(cash, food, 2_500, note = "Siomai")
        UiData.finishOnboarding()
        compose.tap("History")
        val row = button("Siomai", substring = true)

        compose.await(row)
        compose.onNode(row).performTouchInput { swipeLeft() }
        compose.awaitText("Transaction deleted")
        compose.awaitText("No transactions yet")
        assertEquals(100_000, UiData.balanceOf(cash))

        compose.tap("Undo")
        compose.await(row)
        assertEquals(97_500, UiData.balanceOf(cash))

        compose.onNode(row).performSemanticsAction(SemanticsActions.OnLongClick)
        compose.tap("Delete")
        compose.awaitText("No transactions yet")
        assertEquals(0, UiData.transactionCount())
    }

    @Test
    fun searchNarrowsHistoryAndCanBeCleared() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.expense(cash, food, 2_500, note = "Siomai")
        UiData.expense(cash, food, 9_900, note = "Taho")
        UiData.finishOnboarding()
        compose.tap("History")
        compose.await(button("Taho", substring = true))

        compose.onNodeWithTag("search").performTextInput("siom")
        compose.awaitGone(button("Taho", substring = true))
        compose.await(button("Siomai", substring = true))

        compose.onNodeWithTag("search").performTextReplacement("nothing like this")
        compose.awaitText("No matching transactions")
        compose.tap("Clear search and filters")
        compose.await(button("Taho", substring = true))
    }

    @Test
    fun aWalletWithMoneyMustBeEmptiedBeforeArchiving() {
        val cash = UiData.wallet("Cash", 100_000)
        UiData.wallet("Bank", 0, WalletType.BANK)
        UiData.finishOnboarding()
        compose.tap("Settings")
        compose.scrollAndTap("Wallets")

        compose.tapDescribed("Options for Cash")
        compose.tap("Archive")
        compose.awaitText("Can’t archive yet")
        compose.tap("Transfer")
        compose.await(hasTestTag("amount"))
        compose.choose("To wallet", "Bank")
        save()

        compose.await(hasContentDescription("Options for Cash"))
        assertEquals(0, UiData.balanceOf(cash))
        compose.tapDescribed("Options for Cash")
        compose.tap("Archive")
        compose.await(button("Show archived (1)"))
        compose.awaitGone(hasContentDescription("Options for Cash"))

        // Gone from pickers and filters, but its history stays and says it is archived.
        compose.tapDescribed("Back")
        compose.tap("History")
        compose.await(button("Cash (archived)", substring = true))
        compose.tapDescribed("Filters", substring = true)
        compose.await(button("Bank"))
        compose.awaitGone(button("Cash", substring = false))
        compose.scrollAndTap("Done")
        compose.awaitGone(button("Done"))
        openAddScreen()
        compose.scrollAndTap("Wallet")
        compose.await(button("Bank · ", substring = true))
        compose.awaitGone(button("Cash · ", substring = true))
    }

    @Test
    fun statisticsChartsRenderWithData() {
        val cash = UiData.wallet("Cash", 100_000)
        val card = UiData.wallet("Card", -25_000, WalletType.CREDIT)
        val food = UiData.category("Food")
        val salary = UiData.category("Salary", CategoryType.INCOME)
        UiData.expense(cash, food, 12_345)
        UiData.expense(cash, salary, 200_000, type = TransactionType.INCOME)
        UiData.transfer(cash, card, 20_000, fee = 150)
        UiData.finishOnboarding()
        compose.tap("Statistics")

        compose.awaitAmount("income", "₱2,000.00")
        compose.awaitAmount("expense", "₱123.45")
        compose.awaitAmount("net", "₱1,876.55")
        compose.awaitAmount("fees", "₱1.50")
        compose.await(hasContentDescription("Spending chart", substring = true))
        compose.onNode(hasContentDescription("Wallet balance chart", substring = true))
            .performScrollTo()
        compose.waitForIdle()

        compose.scrollAndTap("This year")
        compose.awaitText("Monthly spending")
    }

    @Test
    fun theWalletChartCopesWithOnlyZeroBalances() {
        UiData.wallet("Empty")
        UiData.finishOnboarding()
        compose.tap("Statistics")
        compose.await(hasContentDescription("Wallet balance chart", substring = true))
        compose.onNode(hasContentDescription("Wallet balance chart", substring = true))
            .performScrollTo()
        compose.waitForIdle()
    }

    @Test
    fun theSelectedTabSurvivesTheActivityBeingRecreated() {
        UiData.finishOnboarding()
        compose.tap("Statistics")
        compose.await(hasTestTag("statistics"))

        compose.activityRule.scenario.recreate()

        compose.await(hasTestTag("statistics"))
        compose.onNode(button("Statistics")).assertIsSelected()
    }
}
