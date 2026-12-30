package com.pesobudget.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.statisticsFilter
import com.pesobudget.app.domain.money.Money
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Net worth section of the Statistics screen, through the real activity. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class NetWorthUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun openStatistics() {
        UiData.finishOnboarding()
        compose.tap("Statistics")
        compose.await(hasTestTag("section_networth"))
    }

    private fun textOf(tag: String): String =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.Text).orEmpty().joinToString { it.text }

    @Test
    fun sectionShowsSubtitleAndCurrentNetWorth() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.expense(cash, food, 2_500)
        openStatistics()

        compose.await(hasTestTag("networth_summary"))
        compose.await(hasText("All wallets · range only"))
        assertTrue(textOf("networth_summary"), textOf("networth_summary").startsWith(Money.format(97_500)))
        assertEquals(97_500L, UiData.balanceOf(cash))
    }

    @Test
    fun ignoresAllFiltersExceptDateRange() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        val fun_ = UiData.category("Fun")
        UiData.expense(cash, food, 2_500)
        UiData.expense(cash, fun_, 1_000)
        openStatistics()
        compose.await(hasTestTag("networth_summary"))
        val before = textOf("networth_summary")
        assertTrue(before, before.startsWith(Money.format(96_500)))

        // Narrow Statistics to one category: the card above changes, net worth does not.
        runBlocking {
            container().preferences.setStatsFilter(statisticsFilter(categoryIds = setOf(food)))
        }
        compose.await(hasText("Filtered total"))

        assertEquals(before, textOf("networth_summary"))
        compose.await(hasText("All wallets · range only"))
    }

    @Test
    fun emptyStateWhenNothingToChart() {
        openStatistics()

        compose.await(hasText("No data in this range"))
    }
}
