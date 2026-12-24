package com.pesobudget.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.data.entity.anySplitHidden
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.data.entity.primaryWallet
import com.pesobudget.app.data.entity.splitWallets
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.ui.theme.LocalStatusColors

private const val TRANSFER_COLOR = 0xFF607D8B

/**
 * One transaction as shown in lists. A hidden one is marked with a crossed-out eye, which is
 * a button when [onShowInStatistics] is given.
 */
@Composable
fun TransactionRow(
    item: TransactionWithDetails,
    modifier: Modifier = Modifier,
    onShowInStatistics: (() -> Unit)? = null,
    /** Replaces the title, which is the note or else the categories. */
    titleOverride: String? = null,
) {
    val transaction = item.transaction
    val splits = item.orderedSplits()
    val transfer = transaction.type == TransactionType.TRANSFER
    val category = splits.firstOrNull()?.category
    val title = titleOverride ?: transaction.note?.takeIf { it.isNotBlank() }
        ?: if (transfer) "Transfer" else splits.map { it.category.name }.distinct().joinToString()
    val tags = splits.flatMap { it.tags }.map { it.name }.distinct()
    // With very large text the amount moves under the details instead of squeezing them.
    val stacked = LocalDensity.current.fontScale >= 1.5f

    @Composable
    fun amount() {
        val colors = LocalStatusColors.current
        when (transaction.type) {
            TransactionType.EXPENSE -> AmountText(-transaction.amount, color = colors.negative)
            TransactionType.INCOME ->
                AmountText(transaction.amount, color = colors.positive, showPlus = true)
            TransactionType.TRANSFER ->
                AmountText(transaction.amount, color = MaterialTheme.colorScheme.onSurface)
        }
    }

    @Composable
    fun markedAmount() {
        when {
            !item.anySplitHidden -> amount()
            // With very large text the amount may need a line of its own beside the mark.
            stacked -> FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                HiddenMark(onShowInStatistics)
                amount()
            }
            else -> Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                HiddenMark(onShowInStatistics)
                amount()
            }
        }
    }

    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (transfer || category == null) {
            IconBadge(Icons.Outlined.SwapHoriz, TRANSFER_COLOR)
        } else {
            IconBadge(IconCatalog.icon(category.icon), category.color)
        }
        Column(Modifier.weight(1f)) {
            Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val destination = item.toWallet
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            if (transfer && destination != null) {
                val from = walletLabel(item.primaryWallet)
                val to = walletLabel(destination)
                // The arrow is read aloud as words.
                val spoken = "From ${from.text} to ${to.text}"
                Text(
                    buildAnnotatedString {
                        append(from)
                        append(" → ")
                        append(to)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                    modifier = Modifier.semantics { contentDescription = spoken },
                )
                if (transaction.feeAmount > 0) {
                    val payer =
                        if (transaction.feePayer == FeePayer.SOURCE) item.primaryWallet else destination
                    Text(
                        "Fee ${Money.format(transaction.feeAmount)} paid by ${payer.name}",
                        style = MaterialTheme.typography.bodySmall,
                        color = muted,
                    )
                }
            } else {
                val parts = if (splits.size > 1) " · ${splits.size} splits" else ""
                Text(
                    splitWalletsLabel(item) + AnnotatedString(parts),
                    style = MaterialTheme.typography.bodySmall,
                    color = muted,
                )
            }
            if (tags.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.padding(top = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    for (tag in tags) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                        ) {
                            Text(
                                tag,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }
            if (stacked) markedAmount()
        }
        if (!stacked) markedAmount()
    }
}

@Composable
private fun HiddenMark(onClick: (() -> Unit)?) {
    val button = if (onClick == null) {
        Modifier
    } else {
        Modifier
            .size(48.dp)
            .clip(CircleShape)
            .clickable(onClickLabel = "Show in statistics", role = Role.Button, onClick = onClick)
    }
    Box(button, contentAlignment = Alignment.Center) {
        Icon(
            Icons.Outlined.VisibilityOff,
            contentDescription = "Hidden from statistics",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(20.dp),
        )
    }
}

/**
 * The wallets of a transaction's splits, in order and once each: "Bank", "Bank + Savings", or
 * "Bank +2" for three or more.
 */
private fun splitWalletsLabel(item: TransactionWithDetails): AnnotatedString {
    val wallets = item.splitWallets
    if (wallets.size < 2) return walletLabel(item.primaryWallet)
    return buildAnnotatedString {
        append(walletLabel(wallets[0]))
        if (wallets.size == 2) {
            append(" + ")
            append(walletLabel(wallets[1]))
        } else {
            append(" +${wallets.size - 1}")
        }
    }
}

/** A wallet name, muted and marked when the wallet has been archived. */
private fun walletLabel(wallet: WalletEntity): AnnotatedString = buildAnnotatedString {
    if (wallet.isArchived) {
        withStyle(SpanStyle(fontStyle = FontStyle.Italic)) {
            append("${wallet.name} (archived)")
        }
    } else {
        append(wallet.name)
    }
}
