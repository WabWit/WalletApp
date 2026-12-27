package com.pesobudget.app.ui

import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performTextInput
import com.pesobudget.app.MainActivity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** History's search is kept in its own saved filter, apart from Statistics'. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class HistoryFilterSavedUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun saved() = runBlocking { container().preferences.historyFilter.first() }

    private fun savedStatistics() = runBlocking { container().preferences.statsFilter.first() }

    @Test
    fun historySearchIsSavedAndStatisticsIsUntouched() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.expense(cash, food, 2_500, note = "Siomai")
        UiData.expense(cash, food, 9_900, note = "Taho")
        UiData.finishOnboarding()
        compose.tap("History")
        compose.await(button("Taho", substring = true))
        val statisticsBefore = savedStatistics()

        compose.onNodeWithTag("search").performTextInput("siom")
        compose.awaitGone(button("Taho", substring = true))
        compose.waitUntil(20_000) { saved().searchQuery == "siom" }
        assertEquals("siom", saved().searchQuery)
        assertEquals(statisticsBefore, savedStatistics())

        // Cleared, it is saved as cleared.
        compose.tapDescribed("Clear search")
        compose.await(button("Taho", substring = true))
        compose.waitUntil(20_000) { saved().searchQuery.isEmpty() }
        assertEquals(false, saved().isActive)
    }
}
