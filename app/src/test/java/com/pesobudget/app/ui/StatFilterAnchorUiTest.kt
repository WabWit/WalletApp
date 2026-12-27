package com.pesobudget.app.ui

import com.pesobudget.app.domain.model.TransactionFilter
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isNotEnabled
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.statisticsFilter
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.Duration

/** The anchor transaction on the real Statistics screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class StatFilterAnchorUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private var wallet = 0L
    private var food = 0L
    private var old = 0L

    /** Old rent 20 days ago (₱40.00), fresh bread 2 days ago (₱10.00), lunch now (₱5.00). */
    private fun seed() {
        UiData.finishOnboarding()
        wallet = UiData.wallet("Cash", 100_000)
        food = UiData.category("Food", CategoryType.EXPENSE)
        old = dated(20, 4_000, "Old rent")
        dated(2, 1_000, "Fresh bread")
        dated(0, 500, "Lunch today")
    }

    private fun dated(daysAgo: Long, amount: Long, note: String): Long = UiData.save(
        TransactionDraft(
            type = TransactionType.EXPENSE,
            dateTime = System.currentTimeMillis() - Duration.ofDays(daysAgo).toMillis(),
            walletId = wallet,
            amount = amount,
            note = note,
            splits = listOf(SplitDraft(food, amount)),
        ),
    )

    /** Sets the filter; the period is part of it now, so the one already chosen is kept. */
    private fun setFilter(filter: TransactionFilter) = runBlocking {
        val preferences = container().preferences
        val period = preferences.statsFilter.first().dateRange.withoutAnchor()
        preferences.setStatsFilter(filter.withRange(period))
    }

    private fun savedFilter() = runBlocking { container().preferences.statsFilter.first() }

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
    fun anchorChipShowsTransactionName() {
        seed()
        openStatistics()
        compose.await(hasTestTag("filter_chip_anchor") and hasText("From transaction…"))

        tapTag("filter_chip_anchor")
        compose.await(hasTestTag("anchor_option_$old"))
        compose.onNodeWithTag("anchor_option_$old").performClick()

        compose.await(hasTestTag("filter_chip_anchor") and hasText("From: Old rent"))
        compose.awaitText("Filtered total")
        assertEquals(old, savedFilter().dateAnchorTransactionId)

        // The chip's cross takes the anchor off again.
        tapTag("filter_chip_anchor")
        compose.await(hasTestTag("filter_chip_anchor") and hasText("From transaction…"))
        assertNull(savedFilter().dateAnchorTransactionId)
    }

    @Test
    fun anchorTakesPrecedenceOverDateRangePicker() {
        seed()
        runBlocking { container().preferences.setStatsRange(RangeSelection(RangePreset.THIS_WEEK)) }
        setFilter(statisticsFilter(dateAnchorTransactionId = old))
        openStatistics()

        // From the old rent to now: all three, although none but the latest is in this week.
        compose.awaitLine("filtered_expense", "₱55.00")
        compose.awaitLine("filtered_count", "3")
        compose.await(hasTestTag("anchor_hint") and hasText("Using anchor range — clear to change date"))
        compose.await(hasText("This week") and isNotEnabled())
        compose.await(hasTestTag("more_periods") and isNotEnabled())
        compose.await(hasTestTag("period_label") and hasText("until now", substring = true))

        // Clearing the anchor gives the date picker its say again.
        tapTag("filter_chip_anchor")
        compose.awaitGone(hasTestTag("anchor_hint"))
        compose.awaitGone(hasTestTag("filtered_expense") and hasText("₱55.00"), unmerged = true)
        compose.await(hasText("This week") and hasClickAction())
    }

    @Test
    fun anchorClearsSilentlyWhenTransactionDeleted() {
        seed()
        setFilter(statisticsFilter(dateAnchorTransactionId = old))
        openStatistics()
        compose.await(hasTestTag("filter_chip_anchor") and hasText("From: Old rent"))

        runBlocking { container().transactions.delete(old) }

        compose.await(hasTestTag("filter_chip_anchor") and hasText("From transaction…"))
        compose.awaitGone(hasTestTag("anchor_hint"))
        // Forgotten for good, not only on this screen.
        compose.waitUntil(20_000) { savedFilter().dateAnchorTransactionId == null }
        assertNull(savedFilter().dateAnchorTransactionId)
    }
}
