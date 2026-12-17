package com.pesobudget.app.ui.screens.presets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.usecase.PresetRules
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.LoadState
import com.pesobudget.app.ui.components.LoadStateContent
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.collectImmediately
import com.pesobudget.app.ui.screens.addedit.SaveBar
import com.pesobudget.app.ui.screens.addedit.TransactionFields

/**
 * Creates or edits a preset with the same fields as a transaction, without a date or receipts,
 * and a name at the top.
 */
@Composable
fun PresetEditScreen(
    onBack: () -> Unit,
    onCreateWallet: () -> Unit,
    onCreateCategory: (CategoryType) -> Unit,
) {
    val viewModel = appViewModel { c, handle ->
        PresetEditViewModel(handle, c.presets, c.wallets, c.categories)
    }
    val state by viewModel.state.collectImmediately()
    val ready = (state as? LoadState.Ready)?.data
    LaunchedEffect(ready?.ui?.flags?.done) { if (ready?.ui?.flags?.done == true) onBack() }

    ScreenScaffold(
        title = if (ready?.ui?.isEditing == true) "Edit preset" else "New preset",
        onBack = onBack,
    ) { padding ->
        LoadStateContent(state, viewModel::retry, Modifier.padding(padding)) { editor ->
            val ui = editor.ui
            if (ui.wallets.none { !it.wallet.isArchived } && !ui.isEditing) {
                EmptyState(
                    icon = Icons.Outlined.AccountBalanceWallet,
                    title = "Add a wallet first",
                    message = "Every preset belongs to a wallet.",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    actionLabel = "Add wallet",
                    onAction = onCreateWallet,
                )
                return@LoadStateContent
            }
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding(),
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = editor.name,
                        onValueChange = { viewModel.setName(it.take(PresetRules.MAX_NAME_LENGTH)) },
                        label = { Text("Preset name") },
                        singleLine = true,
                        isError = editor.nameError != null,
                        supportingText = editor.nameError?.let { { Text(it) } },
                        keyboardOptions = KeyboardOptions(
                            capitalization = KeyboardCapitalization.Sentences,
                            imeAction = ImeAction.Done,
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("preset_name"),
                    )
                    TransactionFields(
                        ui = ui,
                        onEdit = viewModel::edit,
                        onCreateCategory = onCreateCategory,
                    )
                }
                SaveBar(ui, viewModel::save)
            }
        }
    }
}
