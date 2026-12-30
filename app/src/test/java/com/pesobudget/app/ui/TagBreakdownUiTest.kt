package com.pesobudget.app.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.statisticsFilter
import com.pesobudget.app.domain.money.Money
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** "By tag" on the Filtered total card, through the real activity. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class TagBreakdownUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun openStatistics(filter: com.pesobudget.app.domain.model.TransactionFilter) {
        UiData.finishOnboarding()
        runBlocking { container().preferences.setStatsFilter(filter) }
        compose.tap("Statistics")
        compose.await(hasText("Filtered total"))
    }

    @Test
    fun appearsOnFilteredTotalCardWhenCategoryFilterActive() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        val lunch = UiData.tag(food, "lunch")
        UiData.expense(cash, food, 3_000, tagIds = setOf(lunch))
        UiData.expense(cash, food, 2_000)
        openStatistics(statisticsFilter(categoryIds = setOf(food)))

        compose.await(hasTestTag("by_tag_title"))
        compose.await(hasText("Tag lunch: ${Money.format(3_000)}"))
        compose.await(hasText("Untagged: ${Money.format(2_000)}"))
        compose.onAllNodes(hasText("No tags in this view")).assertCountEquals(0)
    }

    @Test
    fun hidesWhenNoCategoryFilter() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        val lunch = UiData.tag(food, "lunch")
        UiData.expense(cash, food, 3_000, tagIds = setOf(lunch))
        // The card is up (a tag is filtered), but no category is.
        openStatistics(statisticsFilter(tagIds = setOf(lunch)))

        compose.onAllNodes(hasTestTag("by_tag_title")).assertCountEquals(0)
        compose.onAllNodes(hasText("By tag")).assertCountEquals(0)
    }

    @Test
    fun noTagsShowsMutedMessage() {
        val cash = UiData.wallet("Cash", 100_000)
        val misc = UiData.category("Misc")
        UiData.expense(cash, misc, 700)
        openStatistics(statisticsFilter(categoryIds = setOf(misc)))

        compose.await(hasText("No tags in this view"))
        compose.await(hasText("Untagged: ${Money.format(700)}"))
    }
}
