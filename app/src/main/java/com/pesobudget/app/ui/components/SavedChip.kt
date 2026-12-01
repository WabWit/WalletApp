package com.pesobudget.app.ui.components

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.ui.theme.tabularFigures

/**
 * `₱2,000.00 saved`: the part of the balance that counts as saved, for a wallet with savings
 * buckets, and null for any other.
 */
fun savedLabel(item: WalletWithBalance): String? =
    if (item.earmarked > 0) "${Money.format(item.saved)} saved" else null

/** [savedLabel] set apart beside a balance. It is information, not a button. */
@Composable
fun SavedChip(label: String, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        modifier = modifier,
    ) {
        FittedText(
            AnnotatedString(label),
            style = MaterialTheme.typography.labelMedium.tabularFigures(),
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
