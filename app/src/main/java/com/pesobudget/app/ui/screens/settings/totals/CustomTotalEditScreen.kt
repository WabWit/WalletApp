package com.pesobudget.app.ui.screens.settings.totals

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.pesobudget.app.domain.model.CustomTotalMode
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.usecase.CustomTotalRules
import com.pesobudget.app.ui.components.AmountText
import com.pesobudget.app.ui.components.CappedFontScale
import com.pesobudget.app.ui.components.ConfirmDialog
import com.pesobudget.app.ui.components.DelayedLoading
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.SectionHeader
import com.pesobudget.app.ui.components.WalletBalanceText
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.collectImmediately
import com.pesobudget.app.ui.components.label
import com.pesobudget.app.ui.theme.LocalStatusColors

@Composable
fun CustomTotalEditScreen(onBack: () -> Unit) {
    val viewModel = appViewModel { c, handle ->
        CustomTotalEditViewModel(handle, c.customTotals, c.wallets)
    }
    val state by viewModel.state.collectImmediately()
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.done) { if (state.done) onBack() }

    ScreenScaffold(
        title = if (state.isEditing) "Edit custom total" else "New custom total",
        onBack = onBack,
    ) { padding ->
        if (state.loading) {
            DelayedLoading(Modifier.padding(padding))
            return@ScreenScaffold
        }
        val form = state.form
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
            OutlinedTextField(
                value = form.name,
                onValueChange = {
                    viewModel.setForm(form.copy(name = it.take(CustomTotalRules.MAX_NAME_LENGTH)))
                },
                label = { Text("Name") },
                singleLine = true,
                isError = state.nameError != null,
                supportingText = state.nameError?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(
                    capitalization = KeyboardCapitalization.Words,
                    imeAction = ImeAction.Done,
                ),
                modifier = Modifier.fillMaxWidth(),
            )
            CappedFontScale {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    CustomTotalMode.entries.forEachIndexed { index, mode ->
                        SegmentedButton(
                            selected = form.mode == mode,
                            onClick = { viewModel.setForm(form.copy(mode = mode)) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index, CustomTotalMode.entries.size,
                            ),
                        ) { Text(if (mode == CustomTotalMode.BY_TYPE) "By type" else "Specific wallets") }
                    }
                }
            }

            when (form.mode) {
                CustomTotalMode.BY_TYPE -> {
                    SectionHeader("Wallet types")
                    Text(
                        "Counts every wallet of the types you choose, including wallets you " +
                            "add later.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    for (type in WalletType.entries) {
                        val count = state.typeCounts[type] ?: 0
                        CheckRow(
                            checked = type in form.types,
                            onChange = { on ->
                                viewModel.setForm(
                                    form.copy(types = if (on) form.types + type else form.types - type),
                                )
                            },
                            tag = "type_${type.name}",
                        ) {
                            Text(type.label(), Modifier.weight(1f))
                            Text(
                                when (count) {
                                    0 -> "no wallets"
                                    1 -> "1 wallet"
                                    else -> "$count wallets"
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                CustomTotalMode.BY_WALLET -> {
                    if (state.wallets.isEmpty()) {
                        Text(
                            "There are no wallets to choose from yet.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    for (type in WalletType.entries) {
                        val group = state.wallets.filter { it.wallet.type == type }
                        if (group.isEmpty()) continue
                        SectionHeader(type.label())
                        for (item in group) {
                            val id = item.wallet.id
                            CheckRow(
                                checked = id in form.walletIds,
                                onChange = { on ->
                                    viewModel.setForm(
                                        form.copy(
                                            walletIds = if (on) form.walletIds + id else form.walletIds - id,
                                        ),
                                    )
                                },
                                tag = "wallet_$id",
                            ) {
                                Text(item.wallet.name, Modifier.weight(1f))
                                WalletBalanceText(type, item.balance)
                            }
                        }
                    }
                }
            }
            state.selectionError?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("selection_error"),
                )
            }

            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Preview", style = MaterialTheme.typography.titleSmall)
                    AmountText(
                        state.previewValue,
                        style = MaterialTheme.typography.headlineMedium,
                        color = if (state.previewValue < 0) {
                            LocalStatusColors.current.liability
                        } else {
                            Color.Unspecified
                        },
                        modifier = Modifier.testTag("total_preview"),
                    )
                    Text(
                        customTotalSubtitle(state.previewRule, state.previewWallets),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.testTag("total_preview_subtitle"),
                    )
                }
            }

            state.saveError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = viewModel::save,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) { Text("Save total") }
            if (state.isEditing) {
                OutlinedButton(
                    onClick = { confirmDelete = true },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) { Text("Delete total", color = MaterialTheme.colorScheme.error) }
            }
        }
        if (confirmDelete) {
            ConfirmDialog(
                title = "Delete custom total?",
                message = "“${form.name}” will be removed. Your wallets and transactions are " +
                    "not affected.",
                confirmLabel = "Delete",
                destructive = true,
                onConfirm = {
                    confirmDelete = false
                    viewModel.delete()
                },
                onDismiss = { confirmDelete = false },
            )
        }
    }
}

@Composable
private fun CheckRow(
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    tag: String,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .testTag(tag)
            .toggleable(checked, role = Role.Checkbox, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Checkbox(checked, onCheckedChange = null)
        content()
    }
}
