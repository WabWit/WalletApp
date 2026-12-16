package com.pesobudget.app.ui.screens.addedit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.model.canBeHidden
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.usecase.SpendingWarning
import com.pesobudget.app.domain.usecase.ValidationError
import com.pesobudget.app.ui.components.CappedFontScale
import com.pesobudget.app.ui.components.ConfirmDialog
import com.pesobudget.app.ui.components.DateButton
import com.pesobudget.app.ui.components.DropdownField
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.IconBadge
import com.pesobudget.app.ui.components.IconCatalog
import com.pesobudget.app.ui.components.LoadState
import com.pesobudget.app.ui.components.LoadStateContent
import com.pesobudget.app.ui.components.MoneyField
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.SectionHeader
import com.pesobudget.app.ui.components.TimeButton
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.collectImmediately
import com.pesobudget.app.ui.components.rememberFormats
import com.pesobudget.app.ui.components.walletBalanceStyled
import com.pesobudget.app.ui.components.walletBalanceStyled
import java.time.Instant
import java.time.LocalDateTime

@Composable
fun AddEditScreen(
    onBack: () -> Unit,
    onCreateWallet: () -> Unit,
    onCreateCategory: (CategoryType) -> Unit,
) {
    val viewModel = appViewModel { c, handle ->
        AddEditViewModel(
            handle, c.transactions, c.wallets, c.categories, c.deletions, c.attachments, c.time,
        )
    }
    val state by viewModel.state.collectImmediately()
    val data = (state as? LoadState.Ready)?.data
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(data?.flags?.done) { if (data?.flags?.done == true) onBack() }

    val leave = { if (viewModel.hasChanges) confirmDiscard = true else onBack() }
    BackHandler(onBack = leave)

    ScreenScaffold(
        title = if (data?.isEditing == true) "Edit transaction" else "Add transaction",
        onBack = leave,
        actions = {
            if (data?.isEditing == true) {
                IconButton(onClick = viewModel::delete) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Delete transaction")
                }
            }
        },
    ) { padding ->
        LoadStateContent(state, viewModel::retry, Modifier.padding(padding)) { ui ->
            if (ui.wallets.none { !it.wallet.isArchived } && !ui.isEditing) {
                EmptyState(
                    icon = Icons.Outlined.AccountBalanceWallet,
                    title = "Add a wallet first",
                    message = "Every transaction belongs to a wallet.",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    actionLabel = "Add wallet",
                    onAction = onCreateWallet,
                )
            } else {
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
                        FormFields(ui, viewModel, onCreateCategory)
                    }
                    SaveBar(ui, viewModel::save)
                }
                ui.flags.confirm?.let { warning ->
                    ConfirmDialog(
                        title = when (warning) {
                            SpendingWarning.SAVINGS -> "Spend from savings?"
                            SpendingWarning.DEBT -> "Add to debt?"
                        },
                        message = when (warning) {
                            SpendingWarning.SAVINGS ->
                                "This expense takes money out of a savings wallet."
                            SpendingWarning.DEBT -> "This records an increase in debt."
                        },
                        confirmLabel = "Record expense",
                        onConfirm = viewModel::confirmSpending,
                        onDismiss = viewModel::cancelSpending,
                    )
                }
            }
        }
        if (confirmDiscard) {
            ConfirmDialog(
                title = "Discard changes?",
                message = "What you entered will be lost.",
                confirmLabel = "Discard",
                destructive = true,
                onConfirm = {
                    confirmDiscard = false
                    viewModel.discard()
                },
                onDismiss = { confirmDiscard = false },
            )
        }
    }
}

@Composable
private fun SaveBar(ui: AddEditUiState, onSave: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        ui.flags.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = onSave,
            enabled = ui.canSave,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .testTag("save"),
        ) { Text("Save") }
    }
}

private fun TransactionType.label() = when (this) {
    TransactionType.EXPENSE -> "Expense"
    TransactionType.INCOME -> "Income"
    TransactionType.TRANSFER -> "Transfer"
}

@Composable
private fun FormFields(
    ui: AddEditUiState,
    viewModel: AddEditViewModel,
    onCreateCategory: (CategoryType) -> Unit,
) {
    val form = ui.form
    val errors = ui.errors
    val transfer = form.type == TransactionType.TRANSFER
    fun errorIf(error: ValidationError, message: String) = message.takeIf { error in errors }

    CappedFontScale {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            TransactionType.entries.forEachIndexed { index, type ->
                SegmentedButton(
                    selected = form.type == type,
                    onClick = { viewModel.edit { ui.changeType(it, type) } },
                    shape = SegmentedButtonDefaults.itemShape(index, TransactionType.entries.size),
                    icon = {},
                ) { Text(type.label(), maxLines = 1) }
            }
        }
    }
    MoneyField(
        value = form.amount,
        onValueChange = { value -> viewModel.edit { it.copy(amount = value) } },
        label = "Amount",
        textStyle = MaterialTheme.typography.displaySmall,
        error = errorIf(ValidationError.AmountNotPositive, "Enter an amount greater than zero"),
        modifier = Modifier.testTag("amount"),
    )

    WalletPicker(
        label = if (transfer) "From wallet" else "Wallet",
        ui = ui,
        selected = form.walletId,
        exclude = null,
        error = errorIf(ValidationError.WalletMissing, "Choose a wallet"),
        onSelect = { id -> viewModel.edit { it.copy(walletId = id) } },
    )
    val source = ui.wallets.find { it.wallet.id == form.walletId }?.wallet
    if (form.type == TransactionType.EXPENSE) {
        val note = when (source?.type) {
            WalletType.SAVINGS -> "This is a savings wallet."
            WalletType.DEBT -> "This is a debt wallet: spending adds to what you owe."
            else -> null
        }
        note?.let { Text(it, color = MaterialTheme.colorScheme.tertiary) }
    }
    if (form.type == TransactionType.INCOME && ui.walletChoices(form.walletId).isEmpty()) {
        Text("Income can’t go into a debt wallet. Add another kind of wallet to record it.")
    }
    if (transfer) {
        WalletPicker(
            label = "To wallet",
            ui = ui,
            selected = form.toWalletId,
            exclude = form.walletId,
            error = errorIf(ValidationError.DestinationMissing, "Choose a destination wallet")
                ?: errorIf(ValidationError.SameWallet, "Choose a different wallet"),
            onSelect = { id -> viewModel.edit { it.copy(toWalletId = id) } },
        )
    }

    DateAndTime(form.dateTime, viewModel) { millis -> viewModel.edit { it.copy(dateTime = millis) } }

    if (transfer) {
        TransferFields(ui, viewModel)
    } else {
        SplitFields(ui, viewModel, onCreateCategory)
    }

    OutlinedTextField(
        value = form.note,
        onValueChange = { value -> viewModel.edit { it.copy(note = value) } },
        label = { Text("Note") },
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("note"),
    )
    // With splits, each split has its own switch instead, inside its card.
    if (form.type.canBeHidden && !form.splitMode) {
        val first = form.splits.first()
        HideFromStatistics(
            checked = first.hidden,
            tag = "hide_from_statistics",
            onChange = { value ->
                viewModel.edit { f -> f.updateSplit(first.key) { it.copy(hidden = value) } }
            },
        )
    }
    Receipts(
        attachments = form.attachments,
        onPick = viewModel::importImages,
        prepareCamera = viewModel::prepareCamera,
        onCameraResult = viewModel::onCameraResult,
        onRemove = viewModel::removeAttachment,
    )
}

/**
 * The whole row is the switch, so its explanation is read out with it. [explanation] is shown
 * under the title, and the earmark hint, when [earmarkHint] is set, under that once it is on.
 */
@Composable
private fun HideFromStatistics(
    checked: Boolean,
    tag: String,
    onChange: (Boolean) -> Unit,
    explanation: String = "Balances and budgets still update. Statistics will ignore it.",
    earmarkHint: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .heightIn(min = 48.dp)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            val small = MaterialTheme.typography.bodySmall
            Text("Hide from statistics")
            Text(explanation, style = small, color = muted)
            if (checked && earmarkHint) {
                Text(
                    "If this money is earmarked, hide the matching expense too, " +
                        "so Statistics stays balanced.",
                    style = small,
                    color = muted,
                )
            }
        }
        Switch(checked = checked, onCheckedChange = null)
    }
}

@Composable
private fun WalletPicker(
    label: String,
    ui: AddEditUiState,
    selected: Long?,
    exclude: Long?,
    error: String?,
    onSelect: (Long) -> Unit,
) {
    val choices = ui.walletChoices(selected)
    val styled = choices.associate { item ->
        item.wallet.id to buildAnnotatedString {
            append("${item.wallet.name} · ")
            append(walletBalanceStyled(item.wallet.type, item.balance))
        }
    }
    DropdownField(
        label = label,
        selected = choices.find { it.wallet.id == selected },
        options = choices.filter { it.wallet.id != exclude },
        optionText = { styled.getValue(it.wallet.id).text },
        optionStyled = { styled.getValue(it.wallet.id) },
        onSelect = { onSelect(it.wallet.id) },
        error = error,
        leadingIcon = {
            IconBadge(IconCatalog.icon(it.wallet.icon), it.wallet.color, size = 28.dp)
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag(label),
    )
}

@Composable
private fun DateAndTime(millis: Long, viewModel: AddEditViewModel, onChange: (Long) -> Unit) {
    val formats = rememberFormats()
    val zone = viewModel.time.zone()
    val current = Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
    fun set(value: LocalDateTime) = onChange(value.atZone(zone).toInstant().toEpochMilli())

    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        DateButton(
            date = current.toLocalDate(),
            onDateChange = { set(LocalDateTime.of(it, current.toLocalTime())) },
            description = "Change date",
            modifier = Modifier.weight(1f),
        )
        TimeButton(
            time = current.toLocalTime(),
            label = formats.time(millis),
            onTimeChange = { set(LocalDateTime.of(current.toLocalDate(), it)) },
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun TransferFields(ui: AddEditUiState, viewModel: AddEditViewModel) {
    val form = ui.form
    MoneyField(
        value = form.fee,
        onValueChange = { value -> viewModel.edit { it.copy(fee = value) } },
        label = "Fee (optional)",
        error = "Enter a fee of zero or more".takeIf { ValidationError.FeeInvalid in ui.errors },
        modifier = Modifier.testTag("fee"),
    )
    SectionHeader("Who pays the fee")
    CappedFontScale {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            FeePayer.entries.forEachIndexed { index, payer ->
                SegmentedButton(
                    selected = form.feePayer == payer,
                    onClick = { viewModel.edit { it.copy(feePayer = payer) } },
                    shape = SegmentedButtonDefaults.itemShape(index, FeePayer.entries.size),
                ) { Text(if (payer == FeePayer.SOURCE) "Source" else "Destination") }
            }
        }
    }
    if (ui.transferPreview.isNotEmpty()) {
        Card(Modifier.fillMaxWidth()) {
            Column(
                Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text("Balances after saving", style = MaterialTheme.typography.titleSmall)
                for (preview in ui.transferPreview) {
                    Text(preview.name, style = MaterialTheme.typography.labelLarge)
                    val before = walletBalanceStyled(preview.type, preview.before)
                    val after = walletBalanceStyled(preview.type, preview.after)
                    Text(
                        buildAnnotatedString {
                            append(before)
                            append(" → ")
                            append(after)
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun SplitFields(
    ui: AddEditUiState,
    viewModel: AddEditViewModel,
    onCreateCategory: (CategoryType) -> Unit,
) {
    val form = ui.form
    val errors = ui.errors
    val categoryType =
        if (form.type == TransactionType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
    var confirmMerge by rememberSaveable { mutableStateOf(false) }
    val lines = if (form.splitMode) form.splits else form.splits.take(1)

    lines.forEachIndexed { index, split ->
        val content: @Composable () -> Unit = {
            CategoryAndTags(
                choices = ui.categoryChoices(split.categoryId),
                categoryId = split.categoryId,
                tagIds = split.tagIds,
                error = "Choose a category"
                    .takeIf { ValidationError.SplitCategoryMissing(index) in errors },
                onCategory = { id -> viewModel.edit { it.selectCategory(split.key, id) } },
                onTags = { tags ->
                    viewModel.edit { f -> f.updateSplit(split.key) { it.copy(tagIds = tags) } }
                },
                onCreateCategory = { onCreateCategory(categoryType) },
            )
        }
        if (!form.splitMode) {
            content()
        } else {
            Card(Modifier.fillMaxWidth()) {
                Column(
                    Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "Split ${index + 1}",
                            style = MaterialTheme.typography.titleSmall,
                            modifier = Modifier.weight(1f),
                        )
                        if (form.splits.size > 1) {
                            IconButton(
                                onClick = { viewModel.edit { it.removeSplit(split.key) } },
                            ) {
                                Icon(
                                    Icons.Outlined.Delete,
                                    contentDescription = "Remove split ${index + 1}",
                                )
                            }
                        }
                    }
                    MoneyField(
                        value = split.amount,
                        onValueChange = { value ->
                            viewModel.edit { f ->
                                f.updateSplit(split.key) { it.copy(amount = value) }
                            }
                        },
                        label = "Split amount",
                        error = "Enter an amount greater than zero"
                            .takeIf { ValidationError.SplitAmountNotPositive(index) in errors },
                        modifier = Modifier.testTag("split_amount_$index"),
                    )
                    content()
                    OutlinedTextField(
                        value = split.note,
                        onValueChange = { value ->
                            viewModel.edit { f ->
                                f.updateSplit(split.key) { it.copy(note = value) }
                            }
                        },
                        label = { Text("Split note") },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    HideFromStatistics(
                        checked = split.hidden,
                        tag = "hide_split_$index",
                        onChange = { value ->
                            viewModel.edit { f ->
                                f.updateSplit(split.key) { it.copy(hidden = value) }
                            }
                        },
                        explanation = "Balances and budgets still count this split. " +
                            "Statistics will ignore it.",
                        earmarkHint = false,
                    )
                }
            }
        }
    }

    if (!form.splitMode) {
        TextButton(
            onClick = { viewModel.edit { it.enableSplit() } },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("Split into categories") }
        return
    }

    ui.splitDifference?.let { difference ->
        val total = Money.parse(form.amount) ?: 0
        Text(
            "Allocated ${Money.format(total - difference)} of ${Money.format(total)}. " + when {
                difference > 0 -> "${Money.format(difference)} left to allocate."
                difference < 0 -> "${Money.format(-difference)} over."
                else -> "Splits match."
            },
            color = if (difference == 0L) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.error
            },
        )
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { viewModel.edit { it.addSplit() } },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("Add split") }
        if (form.type.canBeHidden) {
            val allHidden = form.allSplitsHidden
            TextButton(
                onClick = { viewModel.edit { it.setAllHidden(!allHidden) } },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("hide_all_splits"),
            ) { Text(if (allHidden) "Show all" else "Hide all") }
        }
        TextButton(
            onClick = {
                val extras = form.splits.drop(1)
                    .any { it.categoryId != null || it.amount.isNotEmpty() }
                if (extras) confirmMerge = true else viewModel.edit { it.disableSplit() }
            },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("Stop splitting") }
    }
    if (confirmMerge) {
        ConfirmDialog(
            title = "Stop splitting?",
            message = "Only the first split's category, tags and note are kept.",
            confirmLabel = "Stop splitting",
            onConfirm = {
                confirmMerge = false
                viewModel.edit { it.disableSplit() }
            },
            onDismiss = { confirmMerge = false },
        )
    }
}
