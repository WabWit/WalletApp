package com.pesobudget.app.ui.screens.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.ui.components.FittedText
import com.pesobudget.app.ui.components.IconBadge
import com.pesobudget.app.ui.components.IconCatalog
import com.pesobudget.app.ui.components.SavedChip
import com.pesobudget.app.ui.components.savedLabel
import com.pesobudget.app.ui.components.walletBalanceLabel
import com.pesobudget.app.ui.components.walletBalanceStyled
import com.pesobudget.app.ui.theme.LocalStatusColors
import com.pesobudget.app.ui.theme.tabularFigures

/** At normal text size two cards and the start of a third fit a 360dp-wide screen. */
private val CARD_WIDTH = 144.dp
private const val MAX_CARD_SCALE = 1.6f

/** Every wallet and its balance in one row that scrolls sideways. */
@Composable
fun WalletStrip(
    wallets: List<WalletWithBalance>,
    onOpen: (Long) -> Unit,
    onSeeAll: () -> Unit,
) {
    // Cards widen with large text, so there is room for it.
    val width = CARD_WIDTH * LocalDensity.current.fontScale.coerceIn(1f, MAX_CARD_SCALE)
    LazyRow(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("wallet_strip"),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items(wallets, key = { it.wallet.id }) { item ->
            WalletCard(item, Modifier.width(width)) { onOpen(item.wallet.id) }
        }
        item(key = "see_all") {
            AssistChip(
                onClick = onSeeAll,
                label = { Text("See all") },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    // Recent transactions have a "See all" too.
                    .semantics { contentDescription = "See all wallets" },
            )
        }
    }
}

@Composable
private fun WalletCard(item: WalletWithBalance, modifier: Modifier, onClick: () -> Unit) {
    val wallet = item.wallet
    val description =
        "Wallet ${wallet.name}, balance ${walletBalanceLabel(wallet.type, item.balance)}"
    val isSavings = wallet.type == WalletType.SAVINGS
    val saved = savedLabel(item)
    val note = if (isSavings) "Savings" else saved

    Card(
        modifier
            .clip(CardDefaults.shape)
            .clickable(onClickLabel = "Edit wallet", role = Role.Button, onClick = onClick)
            .semantics {
                contentDescription = description
                // The description is read instead of the text, so the rest is said here.
                if (note != null) stateDescription = note
            },
    ) {
        Column(
            Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            IconBadge(IconCatalog.icon(wallet.icon), wallet.color, size = 32.dp)
            Text(
                wallet.name,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // A debt that is owed brings its own color.
            val negative = item.balance < 0 && wallet.type != WalletType.DEBT
            FittedText(
                walletBalanceStyled(wallet.type, item.balance),
                style = MaterialTheme.typography.titleMedium.tabularFigures(),
                color = if (negative) LocalStatusColors.current.negative else Color.Unspecified,
            )
            if (saved != null) {
                SavedChip(saved)
            } else {
                // Blank for most wallets, so every card is the same height.
                Text(
                    if (isSavings) "Savings" else "",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 2.dp),
                )
            }
        }
    }
}
