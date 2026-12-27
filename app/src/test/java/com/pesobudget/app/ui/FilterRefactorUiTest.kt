package com.pesobudget.app.ui

import android.app.Application
import android.content.ComponentName
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.test.core.app.ApplicationProvider
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.ui.components.filters.FilterChipsRow
import com.pesobudget.app.ui.components.filters.FilterChoices
import com.pesobudget.app.ui.components.rememberFormats
import org.junit.Rule
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The shared chips row as each tab configures it. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class FilterRefactorUiTest {
    private val compose = createComposeRule()

    /**
     * The compose rule starts a plain ComponentActivity, which the app's manifest does not list;
     * it is added for the test before the rule starts it.
     */
    @get:Rule
    val rules: RuleChain = RuleChain
        .outerRule(
            object : ExternalResource() {
                override fun before() {
                    val app = ApplicationProvider.getApplicationContext<Application>()
                    shadowOf(app.packageManager)
                        .addActivityIfNotPresent(ComponentName(app, ComponentActivity::class.java))
                }
            },
        )
        .around(compose)

    private fun show(showAnchor: Boolean, showSearch: Boolean, showAmountRange: Boolean) {
        compose.setContent {
            MaterialTheme {
                FilterChipsRow(
                    filter = TransactionFilter(),
                    onChange = {},
                    choices = FilterChoices(emptyList(), emptyList()),
                    formats = rememberFormats(),
                    showAnchor = showAnchor,
                    showSearch = showSearch,
                    showAmountRange = showAmountRange,
                    hasActiveFilter = false,
                    onClear = {},
                )
            }
        }
    }

    @Test
    fun historyChipsDoNotShowAnchor() {
        // How History configures it: search and amount range, never the anchor.
        show(showAnchor = false, showSearch = true, showAmountRange = true)
        compose.onNodeWithTag("filter_chip_wallet").assertIsDisplayed()
        compose.onNodeWithTag("filter_chip_amount").assertIsDisplayed()
        compose.onNodeWithTag("stat_search").assertIsDisplayed()
        compose.onNodeWithTag("filter_chip_anchor").assertDoesNotExist()
    }

    @Test
    fun statisticsChipsShowAnchor() {
        show(showAnchor = true, showSearch = true, showAmountRange = true)
        compose.onNodeWithTag("filter_chip_anchor").assertIsDisplayed()
        compose.onNodeWithTag("filter_chip_amount").assertIsDisplayed()
        compose.onNodeWithTag("stat_search").assertIsDisplayed()
    }

    @Test
    fun chipsFollowTheSwitches() {
        show(showAnchor = false, showSearch = false, showAmountRange = false)
        compose.onNodeWithTag("filter_chip_wallet").assertIsDisplayed()
        compose.onNodeWithTag("stat_search").assertDoesNotExist()
        compose.onNodeWithTag("filter_chip_amount").assertDoesNotExist()
        compose.onNodeWithTag("filter_chip_anchor").assertDoesNotExist()
    }
}
