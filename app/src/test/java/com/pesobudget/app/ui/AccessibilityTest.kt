package com.pesobudget.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import com.pesobudget.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every clickable thing needs a name a screen reader can speak and a 48dp touch target. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class AccessibilityTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun setupControlsAreNamedAndLargeEnough() {
        val problems = mutableSetOf<String>()
        compose.tourSetup { screen -> problems += compose.controlProblems(screen) }
        assertEquals("", problems.joinToString("\n"))
    }

    @Test
    fun controlsOnEveryScreenAreNamedAndLargeEnough() {
        populateForTour()
        val problems = mutableSetOf<String>()
        compose.tourEveryScreen { screen -> problems += compose.controlProblems(screen) }
        assertEquals("", problems.joinToString("\n"))
    }
}

private fun ComposeTestRule.controlProblems(screen: String): List<String> {
    waitForIdle()
    // One pixel of tolerance for rounding.
    val minimum = with(density) { 48.dp.toPx() } - 1f
    return onAllNodes(hasClickAction()).fetchSemanticsNodes().mapNotNull { node ->
        val config = node.config
        val name = buildList {
            config.getOrNull(SemanticsProperties.Text)?.forEach { add(it.text) }
            config.getOrNull(SemanticsProperties.ContentDescription)?.let { addAll(it) }
            config.getOrNull(SemanticsProperties.EditableText)?.let { add(it.text) }
        }.filter { it.isNotBlank() }.joinToString()
        val shown = node.boundsInRoot
        // Controls partly scrolled out of view are measured when fully visible.
        val clipped = shown.width < node.size.width - 1 || shown.height < node.size.height - 1
        val touch = node.touchBoundsInRoot
        when {
            clipped -> null
            name.isEmpty() -> "$screen: unnamed control at $shown"
            touch.width < minimum || touch.height < minimum ->
                "$screen: \"$name\" has a ${touch.width} x ${touch.height} px target"
            else -> null
        }
    }
}
