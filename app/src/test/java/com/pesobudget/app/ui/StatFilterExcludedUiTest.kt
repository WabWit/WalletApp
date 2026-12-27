package com.pesobudget.app.ui

import com.pesobudget.app.domain.model.TransactionFilter
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.statisticsFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Search, the amount range, the Filtered total card and what it leaves out, on the screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class StatFilterExcludedUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val card = hasText("Filtered total")
    private var wallet = 0L
    private var food = 0L
    private var rent = 0L
    private var salary = 0L
    private var payday = 0L

    /** Payday ₱100.00, Sandwich ₱30.00 (food), Landlord ₱50.00 (rent), all now. */
    private fun seed() {
        UiData.finishOnboarding()
        wallet = UiData.wallet("Cash", 100_000)
        food = UiData.category("Food")
        rent = UiData.category("Rent")
        salary = UiData.category("Salary", CategoryType.INCOME)
        payday = UiData.expense(wallet, salary, 10_000, "Payday", type = TransactionType.INCOME)
        UiData.expense(wallet, food, 3_000, "Sandwich")
        UiData.expense(wallet, rent, 5_000, "Landlord")
    }

    /** Sets the filter; the period is part of it now, so the one already chosen is kept. */
    private fun setFilter(filter: TransactionFilter) = runBlocking {
        val preferences = container().preferences
        val period = preferences.statsFilter.first().dateRange.withoutAnchor()
        preferences.setStatsFilter(filter.withRange(period))
    }

    private fun savedFilter() = runBlocking { container().preferences.statsFilter.first() }

    private fun savedRange() = runBlocking { container().preferences.statsRange.first() }

    private fun ComposeTestRule.awaitLine(tag: String, text: String) =
        await(hasTestTag(tag) and hasText(text), unmerged = true)

    private fun tapTag(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun openStatistics() {
        compose.tap("Statistics")
        compose.awaitText("Overview")
    }

    @Test
    fun excludedTotalsEqualRangeTotalMinusFilteredTotal() {
        seed()
        setFilter(statisticsFilter(searchQuery = "sandwich"))
        openStatistics()

        compose.await(card)
        compose.awaitLine("filtered_income", "₱0.00")
        compose.awaitLine("filtered_expense", "₱30.00")
        compose.awaitLine("filtered_count", "1")
        compose.await(hasTestTag("excluded_title") and hasText("Excluded by filter"))
        compose.awaitLine("excluded_income", "₱100.00")
        compose.awaitLine("excluded_expense", "₱50.00")
        compose.awaitLine("excluded_net", "₱50.00")
        compose.awaitLine("excluded_count", "2")
    }

    @Test
    fun cardShownWhenAnyFilterIncludingSearchAmountAnchorIsActive() {
        seed()
        openStatistics()
        compose.onNode(card).assertDoesNotExist()

        // Search: typed, and sent on after a short pause.
        compose.onNodeWithTag("stat_search").performScrollTo().performTextInput("sandwich")
        compose.await(card)
        compose.awaitLine("filtered_expense", "₱30.00")
        tapTag("stat_search_clear")
        compose.awaitGone(card)

        // Amount: the chip opens a minimum and a maximum.
        tapTag("filter_chip_amount")
        compose.field("Minimum").performScrollTo().performTextInput("40")
        compose.await(card)
        compose.awaitLine("filtered_expense", "₱50.00")
        compose.awaitLine("filtered_income", "₱100.00")
        compose.field("Maximum").performScrollTo().performTextInput("60")
        compose.await(hasTestTag("active_amount") and hasText("Amount: ₱40.00 – ₱60.00"))
        compose.awaitLine("filtered_income", "₱0.00")
        compose.awaitLine("excluded_income", "₱100.00")
        tapTag("active_amount")
        compose.awaitGone(card)
        assertFalse(savedFilter().isActiveBesidesPeriod)

        // Anchor: set from the stored filter.
        setFilter(statisticsFilter(dateAnchorTransactionId = payday))
        compose.await(card)
    }

    @Test
    fun cardHiddenWhenNoFilterAndDefaultRange() {
        seed()
        openStatistics()
        compose.onNode(card).assertDoesNotExist()
        compose.onNodeWithTag("clear_filters").assertDoesNotExist()

        // A period other than the default counts: the card and Clear filters appear...
        runBlocking { container().preferences.setStatsRange(RangeSelection(RangePreset.THIS_YEAR)) }
        compose.await(card)
        compose.await(hasTestTag("clear_filters"))
        // ...and the excluded figures are nothing, since no filter leaves anything out.
        compose.awaitLine("excluded_count", "0")
        compose.awaitLine("filtered_count", "3")

        // Back on the default period the card goes again.
        runBlocking { container().preferences.setStatsRange(RangeSelection.DEFAULT) }
        compose.awaitGone(card)
        compose.awaitGone(hasTestTag("clear_filters"))
    }

    @Test
    fun clearFiltersResetsSearchAmountAnchorAndDate() {
        seed()
        runBlocking { container().preferences.setStatsRange(RangeSelection(RangePreset.THIS_YEAR)) }
        setFilter(
            statisticsFilter(
                searchQuery = "sandwich", amountMin = 100, amountMax = 9_000,
                dateAnchorTransactionId = payday,
            ),
        )
        openStatistics()
        compose.await(card)
        compose.await(hasTestTag("stat_search") and hasText("sandwich"))
        compose.await(hasTestTag("active_amount"))
        compose.await(hasTestTag("filter_chip_anchor") and hasText("From: Payday"))

        tapTag("clear_filters")

        compose.awaitGone(card)
        compose.awaitGone(hasTestTag("stat_search") and hasText("sandwich"))
        compose.awaitGone(hasTestTag("active_amount"))
        compose.await(hasTestTag("filter_chip_anchor") and hasText("From transaction…"))
        assertEquals(statisticsFilter(), savedFilter())
        assertEquals(RangeSelection.DEFAULT, savedRange())
    }
}
