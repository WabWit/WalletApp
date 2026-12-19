package com.pesobudget.app.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.ui.screens.statistics.StatsPalette
import com.pesobudget.app.ui.theme.DarkColors
import com.pesobudget.app.ui.theme.DarkStatusColors
import com.pesobudget.app.ui.theme.LightColors
import com.pesobudget.app.ui.theme.LightStatusColors
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import kotlin.math.max
import kotlin.math.min

/** The income side of the Statistics screen, through the real activity. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class IncomeStatisticsUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun openStatistics() {
        UiData.finishOnboarding()
        compose.tap("Statistics")
        compose.await(hasTestTag("section_overview"))
    }

    @Test
    fun incomeDonutEmptyStateWhenNoIncomeInRange() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        val salary = UiData.category("Salary", CategoryType.INCOME)
        UiData.expense(cash, food, 2_500)
        // Income, but long before this month.
        UiData.save(
            TransactionDraft(
                type = TransactionType.INCOME,
                dateTime = System.currentTimeMillis() - 40L * 24 * 60 * 60 * 1000,
                walletId = cash,
                amount = 9_000,
                splits = listOf(SplitDraft(salary, 9_000)),
            ),
        )
        openStatistics()

        compose.awaitText("Income by category")
        compose.awaitText("No income in this range")
        compose.awaitText("No income to chart in this range")
        // The expense side has its own figures, and the empty income side shows zeros.
        compose.awaitText("Expenses by category")
        compose.onNodeWithTag("stat_income_count").assertTextEquals("0 transactions")
        compose.onNodeWithTag("stat_expense_count").assertTextEquals("1 transaction")
    }

    @Test
    fun sectionHeadersRenderEvenWhenSomeSectionsAreEmpty() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.category("Salary", CategoryType.INCOME)
        openStatistics()

        // Nothing recorded at all: every header is there, over empty states.
        val headers = listOf(
            "section_overview" to "Overview",
            "section_income" to "Income",
            "section_expense" to "Expense",
            "section_wallets" to "Wallet comparison",
        )
        for ((tag, title) in headers) compose.onNodeWithTag(tag).assertTextEquals(title)
        compose.awaitText("No income in this range")
        compose.awaitText("No expenses in this period.")
        compose.onNodeWithTag("stat_income_avg").assertTextEquals("Avg ₱0.00/day")
        compose.onNodeWithTag("stat_income_largest").assertTextEquals("Largest ₱0.00")

        // Only expenses: the Income section is still there.
        UiData.expense(cash, food, 2_500)
        compose.await(hasTestTag("stat_expense_largest") and hasText("Largest ₱25.00"), unmerged = true)
        compose.awaitText("No income in this range")
        for ((tag, title) in headers) compose.onNodeWithTag(tag).assertTextEquals(title)
        compose.onNodeWithTag("stat_expense_largest").assertTextEquals("Largest ₱25.00")
        compose.onNodeWithTag("stat_expense_count").assertTextEquals("1 transaction")
        compose.await(hasText("Current wallet balances"))
    }

    @Test
    fun incomeAndExpensePalettesAreDistinct() {
        for ((scheme, status) in listOf(
            DarkColors to DarkStatusColors,
            LightColors to LightStatusColors,
        )) {
            val incomeBar = StatsPalette.incomeBar(scheme)
            val expenseBar = StatsPalette.expenseBar(scheme)
            assertNotEquals(incomeBar, expenseBar)

            val slices = StatsPalette.incomeSlices(12, status.positive, scheme.tertiary, scheme.background)
            assertEquals(12, slices.size)
            // Neighbouring slices differ, and the first ten are all different.
            assertTrue(slices.zipWithNext().all { (a, b) -> a != b })
            assertEquals(10, slices.take(10).distinct().size)
            // None of them is the expense colour or a red.
            assertTrue(slices.none { it == expenseBar || it == status.negative || it == status.liability })
            // Income is green and blue.
            for (slice in slices) {
                val hue = hueOf(slice)
                assertTrue("hue $hue of $slice", hue in 90f..250f)
            }
        }
    }

    /** Hue in degrees, or -1 for a grey. */
    private fun hueOf(color: Color): Float {
        val r = color.red
        val g = color.green
        val b = color.blue
        val high = max(r, max(g, b))
        val low = min(r, min(g, b))
        val delta = high - low
        if (delta < 0.02f) return -1f
        val hue = when (high) {
            r -> ((g - b) / delta) % 6
            g -> (b - r) / delta + 2
            else -> (r - g) / delta + 4
        } * 60f
        return if (hue < 0) hue + 360f else hue
    }
}
