package com.pesobudget.app.ui

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.TransactionType
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The four analytics cards of the Statistics screen, through the real activity. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class StatisticsAnalyticsUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun openStatistics() {
        UiData.finishOnboarding()
        compose.tap("Statistics")
        compose.await(hasTestTag("section_overview"))
    }

    @Test
    fun emptyRangeShowsDashEmptyChartNoPriorDataAndNoBudgetSection() {
        UiData.wallet("Cash", 100_000)
        openStatistics()

        compose.awaitText("Nothing to show for this range")
        compose.onNodeWithTag("section_cashflow").assertExists()
        compose.onNodeWithTag("cashflow_net").assertTextEquals("Net \u20B10.00")
        compose.onNodeWithTag("savings_rate_value").assertTextEquals("\u2014")
        compose.awaitText("Income minus expense, as a share of income")
        compose.onNodeWithTag("change_income").assertTextEquals("No prior data")
        compose.onNodeWithTag("change_expense").assertTextEquals("No prior data")
        compose.onNodeWithTag("change_income_value").assertTextEquals("\u20B10.00")
        compose.onNodeWithTag("section_budgets").assertDoesNotExist()
        compose.onNodeWithTag("cashflow_chart").assertDoesNotExist()
    }

    @Test
    fun negativeSavingsRateAndNetCashFlowAreShown() {
        val cash = UiData.wallet("Cash", 100_000)
        val salary = UiData.category("Salary", CategoryType.INCOME)
        val food = UiData.category("Food")
        UiData.expense(cash, salary, 10_000, type = TransactionType.INCOME)
        UiData.expense(cash, food, 11_200)
        openStatistics()

        compose.awaitText("Net -\u20B112.00")
        compose.onNodeWithTag("savings_rate_value").assertTextEquals("\u221212%")
        compose.onNodeWithTag("cashflow_chart").assertExists()
        compose.onNodeWithTag("change_income_value").assertTextEquals("\u20B1100.00")
        compose.onNodeWithTag("change_expense_value").assertTextEquals("\u20B1112.00")
    }

    @Test
    fun budgetHealthShowsCountsOfActiveBudgets() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        val fun_ = UiData.category("Fun")
        UiData.monthlyBudget(food, 10_000)
        UiData.monthlyBudget(fun_, 10_000)
        UiData.expense(cash, food, 8_500)
        UiData.expense(cash, fun_, 2_000)
        openStatistics()

        compose.await(hasTestTag("section_budgets"))
        compose.onNodeWithTag("budget_health_ontrack").assertTextEquals("1 on track")
        compose.onNodeWithTag("budget_health_warning").assertTextEquals("1 warning")
        compose.onNodeWithTag("budget_health_over").assertTextEquals("0 over")
    }
}
