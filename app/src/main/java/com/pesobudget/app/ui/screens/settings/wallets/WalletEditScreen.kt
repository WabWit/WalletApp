package com.pesobudget.app.ui.screens.settings.wallets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.ZeroingTransfer
import com.pesobudget.app.ui.components.DelayedLoading
import com.pesobudget.app.ui.components.LocalShowMessage
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.WalletFormFields
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.collectImmediately
import com.pesobudget.app.ui.components.walletBalanceLabel

@Composable
fun WalletEditScreen(onBack: () -> Unit, onTransfer: (ZeroingTransfer) -> Unit) {
    val viewModel = appViewModel { c, handle -> WalletEditViewModel(handle, c.wallets, c.reconciliation) }
    val state by viewModel.state.collectImmediately()
    LaunchedEffect(state.done) { if (state.done) onBack() }
    LaunchedEffect(Unit) { viewModel.refresh() }
    var reconciling by rememberSaveable { mutableStateOf(false) }
    var reconcileError by remember { mutableStateOf<String?>(null) }
    val showMessage = LocalShowMessage.current

    ScreenScaffold(
        title = if (state.isEditing) "Edit wallet" else "New wallet",
        onBack = onBack,
    ) { padding ->
        if (state.loading) {
            DelayedLoading(Modifier.padding(padding))
            return@ScreenScaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (state.isEditing) {
                Text(
                    "Current balance: ${walletBalanceLabel(state.form.type, state.balance)}",
                    style = MaterialTheme.typography.titleMedium,
                )
            }
            WalletFormFields(
                state.form,
                viewModel::setForm,
                balanceEnabled = !state.isArchived,
                isNew = !state.isEditing,
            )
            state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = viewModel::save,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) { Text("Save wallet") }
            if (state.isEditing) {
                OutlinedButton(
                    onClick = if (state.isArchived) viewModel::unarchive else viewModel::archive,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) { Text(if (state.isArchived) "Unarchive wallet" else "Archive wallet") }
                OutlinedButton(
                    onClick = {
                        reconcileError = null
                        reconciling = true
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .testTag("reconcile"),
                ) { Text("Reconcile") }
            }
        }
        if (reconciling) {
            ReconcilePrompt(
                walletName = state.form.name,
                currentBalance = walletBalanceLabel(state.form.type, state.balance),
                isDebt = state.form.type == WalletType.DEBT,
                error = reconcileError,
                onConfirm = { text ->
                    viewModel.reconcile(text) { message, done ->
                        if (done) {
                            reconciling = false
                            showMessage(message)
                        } else {
                            reconcileError = message
                        }
                    }
                },
                onDismiss = { reconciling = false },
            )
        }
        state.blocked?.let { ArchiveBlockedDialog(it, onTransfer, viewModel::dismissBlocked) }
    }
}
