package com.pesobudget.app.ui

import com.pesobudget.app.domain.model.TransactionFilter
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.statisticsFilter
import com.pesobudget.app.domain.model.StatsTypeFilter
import com.pesobudget.app.domain.model.TransactionType
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Statistics filter chips, pickers, Filtered total card and empty state, on the real screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class StatFilterUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val card = hasText("Filtered total")

    private var cash = 0L
    private var bank = 0L
    private var food = 0L
    private var rent = 0L
    private var salary = 0L
    private var lunch = 0L

    /** Cash and bank wallets; salary 10,000, lunch 3,000 in food, rent 5,000; all this month. */
    private fun seed() {
        UiData.finishOnboarding()
        cash = UiData.wallet("Cash", 100_000)
        bank = UiData.wallet("Bank", 100_000)
        food = UiData.category("Food")
        rent = UiData.category("Rent")
        salary = UiData.category("Salary", CategoryType.INCOME)
        lunch = UiData.tag(food, "lunch")
        UiData.expense(cash, salary, 10_000, "pay day", type = TransactionType.INCOME)
        UiData.expense(cash, food, 3_000, "sandwich", tagIds = setOf(lunch))
        UiData.expense(bank, rent, 5_000, "landlord")
    }

    /** Sets the filter; the period is part of it now, so the one already chosen is kept. */
    private fun setFilter(filter: TransactionFilter) = runBlocking {
        val preferences = container().preferences
        val period = preferences.statsFilter.first().dateRange.withoutAnchor()
        preferences.setStatsFilter(filter.withRange(period))
    }

    private fun savedFilter() = runBlocking { container().preferences.statsFilter.first() }

    /** A control of the screen itself, scrolled into view first; the card pushes them down. */
    private fun tapTag(tag: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
    }

    private fun openStatistics() {
        compose.tap("Statistics")
        compose.awaitText("Overview")
    }

    /** A figure of the Filtered total card; they sit inside a merged row. */
    private fun ComposeTestRule.awaitLine(tag: String, text: String) =
        await(hasTestTag(tag) and hasText(text), unmerged = true)

    private fun emptyStateClear() =
        hasText("Clear filters") and hasClickAction() and hasAnyAncestor(hasTestTag("filters_empty"))

    @Test
    fun filteredTotalCardShownOnlyWhenAnyFilterIsActive() {
        seed()
        openStatistics()
        compose.onNode(card).assertDoesNotExist()
        compose.onNodeWithTag("clear_filters").assertDoesNotExist()
        compose.onNodeWithTag("active_filters").assertDoesNotExist()

        tapTag("filter_chip_type")
        compose.await(hasTestTag("filter_type_INCOME_ONLY"))
        compose.onNodeWithTag("filter_type_INCOME_ONLY").performClick()
        compose.await(card)
        compose.await(hasTestTag("active_type") and hasText("Type: Income only"))
        compose.await(hasTestTag("clear_filters"))

        // Taking the chip off takes the card off.
        tapTag("active_type")
        compose.awaitGone(card)
        compose.onNodeWithTag("clear_filters").assertDoesNotExist()
    }

    @Test
    fun filteredTotalCardShowsCorrectTotalsAndCount() {
        seed()
        UiData.expense(cash, food, 900, "hidden snack", tagIds = setOf(lunch), hidden = true)
        openStatistics()

        tapTag("filter_chip_tag")
        compose.await(hasTestTag("filter_tag_$lunch"))
        compose.onNodeWithTag("filter_tag_$lunch").performClick()
        compose.onNodeWithTag("filter_apply").performClick()

        compose.await(card)
        compose.await(hasTestTag("active_tag") and hasText("Tag: lunch"))
        compose.awaitLine("filtered_income", "₱0.00")
        compose.awaitLine("filtered_expense", "₱30.00")
        compose.awaitLine("filtered_net", "-₱30.00")
        compose.awaitLine("filtered_count", "1")
        // The hidden snack has the tag too, but is counted apart and never added up.
        compose.awaitLine("filtered_hidden", "1")

        // Choosing categories instead: salary and food.
        setFilter(statisticsFilter(categoryIds = setOf(salary, food)))
        compose.awaitLine("filtered_income", "₱100.00")
        compose.awaitLine("filtered_expense", "₱30.00")
        compose.awaitLine("filtered_net", "₱70.00")
        compose.awaitLine("filtered_count", "2")
        compose.awaitLine("filtered_hidden", "1")
        compose.await(hasTestTag("active_category") and hasText("Category: Food +1"))
    }

    @Test
    fun emptyStateWhenFiltersMatchNothing() {
        seed()
        setFilter(statisticsFilter(categoryIds = setOf(salary), type = StatsTypeFilter.EXPENSE_ONLY))
        openStatistics()

        compose.awaitText("No splits match these filters")
        compose.await(card)
        compose.awaitLine("filtered_count", "0")
        compose.await(emptyStateClear())
        compose.onNode(emptyStateClear()).performScrollTo().performClick()

        compose.awaitGone(hasText("No splits match these filters"))
        compose.awaitGone(card)
        assertEquals(statisticsFilter(), savedFilter())
    }

    @Test
    fun clearFiltersButtonResetsAllFilters() {
        seed()
        setFilter(statisticsFilter(cash, setOf(food), setOf(lunch), StatsTypeFilter.EXPENSE_ONLY))
        openStatistics()

        for (tag in listOf("active_wallet", "active_category", "active_tag", "active_type")) {
            compose.await(hasTestTag(tag))
        }
        compose.await(hasTestTag("active_wallet") and hasText("Wallet: Cash"))
        compose.await(card)
        tapTag("clear_filters")

        compose.awaitGone(hasTestTag("active_filters"))
        compose.awaitGone(card)
        compose.onNodeWithTag("clear_filters").assertDoesNotExist()
        assertFalse(savedFilter().isActiveBesidesPeriod)

        // The card has its own button, which does the same.
        setFilter(statisticsFilter(type = StatsTypeFilter.INCOME_ONLY))
        compose.await(card)
        tapTag("clear_filters_card")
        compose.awaitGone(card)
        assertFalse(savedFilter().isActiveBesidesPeriod)
    }

    @Test
    fun aWalletCanBePickedAndRemovedAgain() {
        seed()
        openStatistics()
        tapTag("filter_chip_wallet")
        compose.await(hasTestTag("filter_wallet_$bank"))
        compose.onNodeWithTag("filter_wallet_$bank").performClick()

        compose.await(hasTestTag("active_wallet") and hasText("Wallet: Bank"))
        compose.awaitLine("filtered_expense", "₱50.00")
        compose.awaitLine("filtered_count", "1")
        assertEquals(bank, savedFilter().walletId)

        tapTag("active_wallet")
        compose.awaitGone(card)
        assertEquals(null, savedFilter().walletId)
    }

    @Test
    fun filterIsRestoredWhenTheScreenOpensAgain() {
        seed()
        setFilter(statisticsFilter(categoryIds = setOf(rent)))
        openStatistics()
        compose.await(hasTestTag("active_category") and hasText("Category: Rent"))
        compose.awaitLine("filtered_expense", "₱50.00")

        compose.tap("History")
        compose.awaitText("History")
        compose.tap("Statistics")
        compose.await(hasTestTag("active_category") and hasText("Category: Rent"))
        assertTrue(savedFilter().isActiveBesidesPeriod)
    }

    @Test
    fun historySearchAndFiltersAreUnaffectedByStatFilters() {
        seed()
        setFilter(statisticsFilter(cash, setOf(rent), setOf(lunch), StatsTypeFilter.INCOME_ONLY))

        compose.tap("History")
        // Every transaction is listed although no one of them passes the Statistics filter.
        for (note in listOf("pay day", "sandwich", "landlord")) {
            compose.await(button(note, substring = true))
        }
        compose.onNodeWithTag("filter_bar").assertDoesNotExist()
        compose.onNodeWithText("Filtered total").assertDoesNotExist()
        assertEquals(
            statisticsFilter(cash, setOf(rent), setOf(lunch), StatsTypeFilter.INCOME_ONLY),
            savedFilter(),
        )
    }
}
