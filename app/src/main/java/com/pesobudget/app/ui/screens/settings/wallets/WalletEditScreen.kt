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
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pesobudget.app.domain.money.ZeroingTransfer
import com.pesobudget.app.ui.components.DelayedLoading
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.WalletFormFields
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.collectImmediately
import com.pesobudget.app.ui.components.walletBalanceLabel

@Composable
fun WalletEditScreen(onBack: () -> Unit, onTransfer: (ZeroingTransfer) -> Unit) {
    val viewModel = appViewModel { c, handle -> WalletEditViewModel(handle, c.wallets, c.buckets) }
    val state by viewModel.state.collectImmediately()
    LaunchedEffect(state.done) { if (state.done) onBack() }
    LaunchedEffect(Unit) { viewModel.refresh() }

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
            BucketSection(state, viewModel::addBucket, viewModel::editBucket)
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
            }
        }
        state.editor?.let {
            BucketEditorDialog(
                state = state,
                editor = it,
                onChange = viewModel::changeBucket,
                onSave = viewModel::saveBucket,
                onDelete = viewModel::deleteBucket,
                onDismiss = viewModel::closeBucketEditor,
            )
        }
        state.blocked?.let { ArchiveBlockedDialog(it, onTransfer, viewModel::dismissBlocked) }
    }
}
