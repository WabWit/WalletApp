package com.pesobudget.app.ui.screens.settings.wallets

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.WalletBalance
import com.pesobudget.app.domain.money.ZeroingTransfer

/** Why a wallet cannot be archived yet. */
data class ArchiveBlocked(
    val walletId: Long,
    val name: String,
    val balance: Long,
    val hasOtherWallet: Boolean,
)

@Composable
fun ArchiveBlockedDialog(
    blocked: ArchiveBlocked,
    onTransfer: (ZeroingTransfer) -> Unit,
    onDismiss: () -> Unit,
) {
    val transfer = WalletBalance.zeroingTransfer(blocked.walletId, blocked.balance) ?: return
    val advice = when {
        !blocked.hasOtherWallet -> "Create another wallet first, then transfer the balance."
        blocked.balance > 0 -> "Transfer the remaining money to another wallet, then archive."
        else -> "Transfer money into it from another wallet to clear it, then archive."
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Can’t archive yet") },
        text = {
            Text("“${blocked.name}” has a balance of ${Money.format(blocked.balance)}. $advice")
        },
        confirmButton = {
            if (blocked.hasOtherWallet) {
                TextButton(
                    onClick = {
                        onDismiss()
                        onTransfer(transfer)
                    },
                ) { Text("Transfer") }
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
