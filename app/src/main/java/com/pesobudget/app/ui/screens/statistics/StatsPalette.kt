package com.pesobudget.app.ui.screens.statistics

import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp

/**
 * The colours of the income charts, taken from the theme's existing colours so that no new token
 * is needed. Income is green and blue; the expense charts keep the theme's primary colour and
 * the categories' own colours, which an expense donut uses for its slices.
 */
object StatsPalette {
    /** Bars of the income trend: the theme's blue. */
    fun incomeBar(scheme: ColorScheme): Color = scheme.tertiary

    /** Bars of the spending trend, as they have always been drawn. */
    fun expenseBar(scheme: ColorScheme): Color = scheme.primary

    /**
     * Slices of the income donut: green and blue in turn, each pair a little fainter than the
     * one before so that neighbours differ. [green] is the "money in" colour, [blue] the theme's
     * blue and [fadeTo] the colour they fade towards, normally the background.
     */
    fun incomeSlices(count: Int, green: Color, blue: Color, fadeTo: Color): List<Color> =
        List(count) { index ->
            val base = if (index % 2 == 0) green else blue
            val step = (index / 2) % STEPS
            lerp(base, fadeTo, step * FADE)
        }

    private const val STEPS = 5
    private const val FADE = 0.13f
}
