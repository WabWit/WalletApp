package com.pesobudget.app.ui

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.pesobudget.app.MainActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Statistics period chooser and its month and year pickers, on the real screen. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class PeriodPickerUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun label(text: String) = hasTestTag("period_label") and hasText(text, substring = true)

    private fun openChooser() {
        compose.onNodeWithTag("more_periods").performClick()
        compose.awaitText("Choose period")
    }

    @Test
    fun theChooserListsEveryOptionAndPicksOne() {
        UiData.finishOnboarding()
        compose.tap("Statistics")
        compose.await(label("This month ("))

        openChooser()
        // The list is lazy, so each option is scrolled to; that fails if one is missing.
        for (name in listOf(
            "Today", "Yesterday", "Last 7 days", "Last 30 days", "This week", "Last week",
            "This month", "Last month", "Last 3 months", "Choose month", "This quarter",
            "Last quarter", "This year", "Last year", "Choose year", "Custom range",
        )) {
            compose.onNodeWithTag("period_options").performScrollToNode(hasText(name))
        }
        compose.onNodeWithTag("period_options").performScrollToNode(hasText("Last 7 days"))
        compose.tap("Last 7 days")
        compose.await(label("Last 7 days ("))
        // The chip now says which option is on.
        compose.await(hasTestTag("more_periods") and hasText("Last 7 days"))

        openChooser()
        compose.onNodeWithTag("period_options").performScrollToNode(hasText("This quarter"))
        compose.tap("This quarter")
        compose.await(label("This quarter (Q"))
    }

    @Test
    fun aMonthAndAYearCanBePicked() {
        UiData.finishOnboarding()
        compose.tap("Statistics")
        compose.await(label("This month ("))

        openChooser()
        compose.onNodeWithTag("period_options").performScrollToNode(hasText("Choose month"))
        compose.tap("Choose month")
        compose.awaitText("March")
        compose.tap("March")
        compose.await(label("March 20"))
        compose.await(hasTestTag("more_periods") and hasText("March 20", substring = true))

        openChooser()
        compose.onNodeWithTag("period_options").performScrollToNode(hasText("Choose year"))
        compose.tap("Choose year")
        compose.await(hasTestTag("year_options"))
        compose.onNodeWithTag("year_options").performScrollToNode(hasText("2024"))
        compose.tap("2024")
        compose.await(hasTestTag("period_label") and hasText("2024"))
    }
}
