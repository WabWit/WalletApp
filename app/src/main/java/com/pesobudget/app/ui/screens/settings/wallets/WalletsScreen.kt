package com.pesobudget.app.ui.screens.settings.wallets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.domain.money.ZeroingTransfer
import com.pesobudget.app.ui.components.AmountText
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.IconBadge
import com.pesobudget.app.ui.components.IconCatalog
import com.pesobudget.app.ui.components.LoadStateContent
import com.pesobudget.app.ui.components.SavedChip
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.WalletBalanceText
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.label
import com.pesobudget.app.ui.components.savedLabel
import com.pesobudget.app.ui.theme.LocalStatusColors

@Composable
fun WalletsScreen(
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onAdd: () -> Unit,
    onTransfer: (ZeroingTransfer) -> Unit,
) {
    val viewModel = appViewModel { c, handle -> WalletsViewModel(handle, c.wallets) }
    val state by viewModel.state.collectAsStateWithLifecycle()

    ScreenScaffold(
        title = "Wallets",
        onBack = onBack,
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) {
                Icon(Icons.Outlined.Add, contentDescription = "Add wallet")
            }
        },
    ) { padding ->
        LoadStateContent(state, viewModel::retry, Modifier.padding(padding)) { data ->
            if (data.wallets.isEmpty() && data.archivedCount == 0) {
                EmptyState(
                    icon = Icons.Outlined.AccountBalanceWallet,
                    title = "No wallets yet",
                    message = "Add the cash, bank accounts and e-wallets you want to track.",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    actionLabel = "Add wallet",
                    onAction = onAdd,
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentPadding = PaddingValues(bottom = 96.dp),
                ) {
                    item {
                        Column(Modifier.padding(16.dp)) {
                            SummaryLine("Available", data.summary.available)
                            SummaryLine("Savings", data.summary.savings)
                            if (data.summary.hasDebtWallet) {
                                SummaryLine("Total debt", data.summary.totalDebt, owed = true)
                            }
                            SummaryLine("Net worth", data.summary.netWorth)
                        }
                    }
                    if (data.archivedCount > 0) {
                        item {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 48.dp)
                                    .toggleable(data.showArchived, role = Role.Switch) {
                                        viewModel.setShowArchived(it)
                                    }
                                    .padding(horizontal = 16.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Show archived (${data.archivedCount})")
                                Switch(data.showArchived, onCheckedChange = null)
                            }
                        }
                    }
                    itemsIndexed(data.wallets, key = { _, w -> w.wallet.id }) { index, wallet ->
                        WalletRow(
                            item = wallet,
                            canMoveUp = index > 0,
                            canMoveDown = index < data.wallets.lastIndex,
                            onEdit = { onEdit(wallet.wallet.id) },
                            onMove = { up -> viewModel.move(wallet.wallet.id, up) },
                            onArchive = { viewModel.archive(wallet.wallet.id) },
                            onUnarchive = { viewModel.unarchive(wallet.wallet.id) },
                        )
                        HorizontalDivider()
                    }
                }
            }
            data.blocked?.let {
                ArchiveBlockedDialog(it, onTransfer, viewModel::dismissBlocked)
            }
            data.notice?.let { NoticeDialog(it, viewModel::dismissNotice) }
        }
    }
}

@Composable
private fun SummaryLine(label: String, amount: Long, owed: Boolean = false) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f))
        AmountText(
            amount,
            color = if (owed && amount > 0) LocalStatusColors.current.liability else Color.Unspecified,
        )
    }
}

@Composable
private fun WalletRow(
    item: WalletWithBalance,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onEdit: () -> Unit,
    onMove: (up: Boolean) -> Unit,
    onArchive: () -> Unit,
    onUnarchive: () -> Unit,
) {
    val wallet = item.wallet
    var menu by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = "Edit wallet", onClick = onEdit)
            .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        IconBadge(IconCatalog.icon(wallet.icon), wallet.color)
        Column(Modifier.weight(1f)) {
            Text(
                wallet.name,
                style = MaterialTheme.typography.bodyLarge,
                fontStyle = if (wallet.isArchived) FontStyle.Italic else FontStyle.Normal,
            )
            Text(
                wallet.type.label() + if (wallet.isArchived) " · Archived" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // Below the name, so large text never squeezes the amount off screen.
            WalletBalanceText(
                wallet.type,
                item.balance,
                style = MaterialTheme.typography.titleMedium,
            )
            savedLabel(item)?.let { SavedChip(it) }
        }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Outlined.MoreVert, contentDescription = "Options for ${wallet.name}")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                @Composable
                fun option(text: String, enabled: Boolean = true, action: () -> Unit) {
                    DropdownMenuItem(
                        text = { Text(text) },
                        enabled = enabled,
                        onClick = {
                            menu = false
                            action()
                        },
                    )
                }
                option("Edit", action = onEdit)
                option("Move up", canMoveUp) { onMove(true) }
                option("Move down", canMoveDown) { onMove(false) }
                if (wallet.isArchived) {
                    option("Unarchive", action = onUnarchive)
                } else {
                    option("Archive", action = onArchive)
                }
            }
        }
    }
}

/** Why a wallet cannot be archived, when that is not about its balance. */
@Composable
private fun NoticeDialog(message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Can’t archive yet") },
        text = { Text(message) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("OK") } },
    )
}
