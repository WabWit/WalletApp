package com.pesobudget.app.ui.theme

import androidx.compose.ui.text.TextStyle

/** Tabular figures keep right-aligned amounts lined up in columns. */
fun TextStyle.tabularFigures(): TextStyle = copy(fontFeatureSettings = "tnum")
