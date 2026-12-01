package com.pesobudget.app.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.text.TextLayoutResult
import com.pesobudget.app.MainActivity
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Every screen at twice the normal text size must lay out without cutting text off. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class LargeTextTest {
    /** Applied before the activity starts. */
    @get:Rule(order = 0)
    val fontScale = object : ExternalResource() {
        override fun before() = RuntimeEnvironment.setFontScale(2f)
    }

    @get:Rule(order = 1)
    val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun noSetupTextIsCutOff() {
        val problems = mutableSetOf<String>()
        compose.tourSetup { screen -> problems += compose.cutOffText(screen) }
        assertEquals("", problems.joinToString("\n"))
    }

    @Test
    fun noTextIsCutOffOnAnyScreen() {
        assertEquals(2f, compose.density.fontScale, 0f)
        populateForTour()
        val problems = mutableSetOf<String>()
        compose.tourEveryScreen { screen -> problems += compose.cutOffText(screen) }
        assertEquals("", problems.joinToString("\n"))
    }
}

private fun ComposeTestRule.cutOffText(screen: String): List<String> {
    waitForIdle()
    val texts = SemanticsMatcher.keyIsDefined(SemanticsActions.GetTextLayoutResult)
    return onAllNodes(texts, useUnmergedTree = true).fetchSemanticsNodes().mapNotNull { node ->
        val results = mutableListOf<TextLayoutResult>()
        node.config.getOrNull(SemanticsActions.GetTextLayoutResult)?.action?.invoke(results)
        val layout = results.firstOrNull() ?: return@mapNotNull null
        // Scrolled completely out of view: it is checked when it is brought into view.
        if (node.boundsInRoot.height <= 0f) return@mapNotNull null
        // The wallet row scrolls sideways, so what is partly past its edge is not cut off.
        val shownWidth = if (node.isInWalletStrip()) {
            node.size.width.toFloat()
        } else {
            node.boundsInRoot.width
        }
        val reason = layout.problem(shownWidth, node.size.width)
            ?: return@mapNotNull null
        "$screen: \"${layout.layoutInput.text}\" $reason (${layout.size})"
    }
}

private fun SemanticsNode.isInWalletStrip(): Boolean = generateSequence(parent) { it.parent }
    .any { it.config.getOrNull(SemanticsProperties.TestTag) == "wallet_strip" }

/**
 * Why some of the text cannot be seen, if so. `hasVisualOverflow` is not used: it compares
 * against the width offered rather than the width the text needs, and so flags short text.
 */
private fun TextLayoutResult.problem(shownWidth: Float, nodeWidth: Int): String? {
    val lines = 0 until lineCount
    return when {
        multiParagraph.didExceedMaxLines || lines.any(::isLineEllipsized) -> "is truncated"
        multiParagraph.height > size.height + 1 -> "does not fit its height"
        lines.any { getLineRight(it) - getLineLeft(it) > size.width + 1 } ->
            "is wider than its box"
        shownWidth < nodeWidth - 1 -> "is clipped at the side"
        else -> null
    }
}
