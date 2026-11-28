package com.pesobudget.app.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.ui.theme.LocalStatusColors
import com.pesobudget.app.ui.theme.tabularFigures

/**
 * A peso amount, right-aligned in tabular figures. Negative values are shown in the
 * negative color unless [color] is given.
 */
@Composable
fun AmountText(
    centavos: Long,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    showPlus: Boolean = false,
    textAlign: TextAlign = TextAlign.End,
) {
    val resolved = when {
        color != Color.Unspecified -> color
        centavos < 0 -> LocalStatusColors.current.negative
        else -> Color.Unspecified
    }
    Text(
        text = Money.format(centavos, showPlus),
        modifier = modifier,
        style = style.tabularFigures(),
        color = resolved,
        textAlign = textAlign,
    )
}
