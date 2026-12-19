package com.pesobudget.app.ui

import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import com.pesobudget.app.MainActivity
import com.pesobudget.app.ui.screens.settings.manual.ManualBlock
import com.pesobudget.app.ui.screens.settings.manual.ManualContent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** The Instruction manual through the real activity. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class ManualTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    /** Every feature on main has a section, in this order. */
    private val requiredSections = listOf(
        "Getting started",
        "Wallets",
        "Categories and tags",
        "Transactions",
        "Transfers and fees",
        "Split transactions",
        "Hide from statistics",
        "Budgets",
        "Safe to spend",
        "Custom totals",
        "Presets",
        "Statistics",
        "History",
        "CSV export and import",
        "Backup and restore",
        "Updating the app",
        "Privacy",
    )

    private fun openManual() {
        UiData.finishOnboarding()
        compose.tap("Settings")
        compose.scrollAndTap("Instruction manual")
        compose.await(hasTestTag("manual_title_0"))
    }

    @Test
    fun settingsHasInstructionManualEntry() {
        UiData.finishOnboarding()
        compose.tap("Settings")
        compose.await(button("Instruction manual"))

        compose.scrollAndTap("Instruction manual")
        compose.await(hasTestTag("manual_title_0"))
        compose.awaitText("Getting started")

        // Back goes to Settings, which still lists the entry.
        compose.tapDescribed("Back")
        compose.await(button("Instruction manual"))
    }

    @Test
    fun manualScreenRendersEveryRequiredSection() {
        // The content itself has exactly these sections, each with something to read.
        assertEquals(requiredSections, ManualContent.sections.map { it.title })
        for (section in ManualContent.sections) {
            assertTrue(section.title, section.blocks.any { it is ManualBlock.Paragraph })
            assertTrue(section.title, section.blocks.any { it is ManualBlock.Bullet })
        }

        openManual()
        requiredSections.forEachIndexed { index, title ->
            // Every section is composed in the scrolling column, on screen or not.
            compose.onNodeWithTag("manual_title_$index").assertTextEquals(title)
        }
    }
}
