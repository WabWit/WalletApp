package com.pesobudget.app.ui.components

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import com.pesobudget.app.domain.model.WalletType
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

private fun isOwed(type: WalletType, balance: Long) = type == WalletType.DEBT && balance < 0

/** A wallet's balance in words: money owed on a debt wallet reads `Owe ₱3,000.00`. */
fun walletBalanceLabel(type: WalletType, balance: Long): String =
    if (isOwed(type, balance)) "Owe ${Money.format(-balance)}" else Money.format(balance)

/** [walletBalanceLabel] in the liability color when money is owed, for use inside other text. */
@Composable
fun walletBalanceStyled(type: WalletType, balance: Long): AnnotatedString {
    val liability = LocalStatusColors.current.liability
    return buildAnnotatedString {
        val label = walletBalanceLabel(type, balance)
        if (isOwed(type, balance)) {
            withStyle(SpanStyle(color = liability)) { append(label) }
        } else {
            append(label)
        }
    }
}

/** The balance of one wallet, in the liability style when money is owed. */
@Composable
fun WalletBalanceText(
    type: WalletType,
    balance: Long,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
) {
    if (isOwed(type, balance)) {
        Text(
            text = walletBalanceLabel(type, balance),
            modifier = modifier,
            style = style.tabularFigures(),
            color = LocalStatusColors.current.liability,
            textAlign = TextAlign.End,
        )
    } else {
        AmountText(balance, modifier, style)
    }
}
