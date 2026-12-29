package com.pesobudget.app.ui.screens.addedit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.Update
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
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
import androidx.compose.runtime.remember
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
import com.pesobudget.app.domain.money.MoneyExpression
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
import com.pesobudget.app.ui.components.LocalShowMessage
import com.pesobudget.app.ui.components.MoneyField
import com.pesobudget.app.ui.components.MoneyRule
import com.pesobudget.app.ui.components.NamePrompt
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.SectionHeader
import com.pesobudget.app.ui.components.TimeButton
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.collectImmediately
import com.pesobudget.app.ui.components.rememberFormats
import com.pesobudget.app.ui.components.walletBalanceStyled
import com.pesobudget.app.ui.screens.presets.HintField
import com.pesobudget.app.ui.screens.presets.PresetPickerSheet
import com.pesobudget.app.ui.screens.presets.suggestedPresetName
import com.pesobudget.app.domain.usecase.PresetRules
import java.time.Instant
import java.time.LocalDateTime

@Composable
fun AddEditScreen(
    onBack: () -> Unit,
    onCreateWallet: () -> Unit,
    onCreateCategory: (CategoryType) -> Unit,
    onOpenPresets: () -> Unit,
) {
    val viewModel = appViewModel { c, handle ->
        AddEditViewModel(
            handle, c.transactions, c.wallets, c.categories, c.deletions, c.attachments,
            c.presets, c.time,
        )
    }
    val state by viewModel.state.collectImmediately()
    val data = (state as? LoadState.Ready)?.data
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var menu by remember { mutableStateOf(false) }
    var pickPreset by rememberSaveable { mutableStateOf(false) }
    var namePreset by rememberSaveable { mutableStateOf(false) }
    var presetError by remember { mutableStateOf<String?>(null) }
    var relativeTime by rememberSaveable { mutableStateOf(false) }
    val showMessage = LocalShowMessage.current

    LaunchedEffect(data?.flags?.done) { if (data?.flags?.done == true) onBack() }

    val leave = { if (viewModel.hasChanges) confirmDiscard = true else onBack() }
    BackHandler(onBack = leave)

    Box(Modifier.fillMaxSize()) {
        ScreenScaffold(
            title = if (data?.isEditing == true) "Edit transaction" else "Add transaction",
            onBack = leave,
            actions = {
                if (data != null) {
                    Box {
                        IconButton(onClick = { menu = true }) {
                            Icon(Icons.Outlined.MoreVert, contentDescription = "More options")
                        }
                        DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                            // Loading a preset would overwrite a saved transaction.
                            if (!data.isEditing) {
                                DropdownMenuItem(
                                    text = { Text("Load preset…") },
                                    onClick = {
                                        menu = false
                                        pickPreset = true
                                    },
                                )
                            }
                            DropdownMenuItem(
                                text = { Text("Save as preset") },
                                onClick = {
                                    menu = false
                                    presetError = null
                                    namePreset = true
                                },
                            )
                        }
                    }
                }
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
                            ui.origin?.name?.let { name ->
                                InputChip(
                                    selected = false,
                                    onClick = viewModel::dismissPresetChip,
                                    label = { Text("From preset: $name") },
                                    trailingIcon = {
                                        Icon(
                                            Icons.Outlined.Close,
                                            contentDescription = "Remove preset label",
                                        )
                                    },
                                )
                            }
                            TransactionFields(
                                ui = ui,
                                onEdit = viewModel::edit,
                                onCreateCategory = onCreateCategory,
                                quickAmounts = true,
                                dateAndTime = {
                                    DateAndTime(
                                        ui.form.dateTime,
                                        viewModel,
                                        // Only a new transaction; a saved one is edited as usual.
                                        onRelative = if (ui.isEditing) null else {
                                            { relativeTime = true }
                                        },
                                    ) { millis ->
                                        viewModel.edit { it.copy(dateTime = millis) }
                                    }
                                },
                                receipts = {
                                    Receipts(
                                        attachments = ui.form.attachments,
                                        onPick = viewModel::importImages,
                                        prepareCamera = viewModel::prepareCamera,
                                        onCameraResult = viewModel::onCameraResult,
                                        onRemove = viewModel::removeAttachment,
                                    )
                                },
                            )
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
        if (relativeTime && data != null && !data.isEditing) {
            RelativeTimePicker(
                onDismiss = { relativeTime = false },
                onUse = { millis ->
                    viewModel.edit { it.copy(dateTime = millis) }
                    relativeTime = false
                },
            )
        }
        if (namePreset && data != null) {
            val firstCategory = data.form.splits.firstOrNull()?.categoryId
                ?.let { id -> data.categories.find { it.category.id == id }?.category?.name }
            NamePrompt(
                title = "Save as preset",
                label = "Preset name",
                initialName = suggestedPresetName(
                    data.form.note, firstCategory, data.form.type == TransactionType.TRANSFER,
                ),
                confirmLabel = "Save preset",
                error = presetError,
                maxLength = PresetRules.MAX_NAME_LENGTH,
                onConfirm = { name ->
                    viewModel.saveAsPreset(name) { error, formInvalid ->
                        when {
                            error == null -> {
                                namePreset = false
                                showMessage("Preset saved")
                            }
                            // The fields are what is wrong; show them.
                            formInvalid -> {
                                namePreset = false
                                showMessage("Fill in the highlighted fields to save a preset.")
                            }
                            else -> presetError = error
                        }
                    }
                },
                onDismiss = { namePreset = false },
            )
        }
    }
    if (pickPreset) {
        PresetPickerSheet(
            onPick = { id ->
                pickPreset = false
                viewModel.loadPreset(id)
            },
            onCreate = {
                pickPreset = false
                onOpenPresets()
            },
            onDismiss = { pickPreset = false },
        )
    }
}

@Composable
internal fun SaveBar(ui: AddEditUiState, onSave: () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        ui.flags.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (ui.archivedSplitWallets.isNotEmpty()) {
            Text(
                "A split uses an archived wallet. Choose another wallet, or unarchive it first.",
                color = MaterialTheme.colorScheme.error,
            )
        }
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

/**
 * The fields of a transaction, shared by the Add screen and the preset editor. The editor has no
 * date and no receipts, so those are slots that it leaves out.
 */
@Composable
internal fun TransactionFields(
    ui: AddEditUiState,
    onEdit: ((TransactionForm) -> TransactionForm) -> Unit,
    onCreateCategory: (CategoryType) -> Unit,
    dateAndTime: (@Composable () -> Unit)? = null,
    receipts: (@Composable () -> Unit)? = null,
    /** Quick amount buttons on the amount, fee and split amounts; the preset editor has none. */
    quickAmounts: Boolean = false,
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
                    onClick = { onEdit { ui.changeType(it, type) } },
                    shape = SegmentedButtonDefaults.itemShape(index, TransactionType.entries.size),
                    icon = {},
                ) { Text(type.label(), maxLines = 1) }
            }
        }
    }
    MoneyField(
        value = form.amount,
        onValueChange = { value -> onEdit { it.copy(amount = value) } },
        label = "Amount",
        rule = MoneyRule.POSITIVE,
        showQuickAmounts = quickAmounts,
        textStyle = MaterialTheme.typography.displaySmall,
        error = errorIf(ValidationError.AmountNotPositive, "Enter an amount greater than zero"),
        modifier = Modifier.testTag("amount"),
    )

    if (form.splitMode && !transfer) {
        // Each split has its own wallet below, so there is nothing to pick up here.
        val ids = form.splitWalletIds()
        val summary = when (ids.size) {
            0 -> "Choose on each split"
            1 -> ui.wallets.find { it.wallet.id == ids.first() }?.wallet?.name ?: "Choose on each split"
            else -> "Multiple wallets"
        }
        OutlinedTextField(
            value = summary,
            onValueChange = {},
            enabled = false,
            readOnly = true,
            label = { Text("Wallet") },
            modifier = Modifier
                .fillMaxWidth()
                .testTag("wallet_summary"),
        )
    } else {
        WalletPicker(
            label = if (transfer) "From wallet" else "Wallet",
            ui = ui,
            selected = form.walletId,
            exclude = null,
            error = errorIf(ValidationError.WalletMissing, "Choose a wallet"),
            onSelect = { id -> onEdit { it.withWallet(id) } },
        )
        if (form.walletId == null || form.anyWalletToChoose) PresetHints(ui, HintField.WALLET)
    }
    if (form.type == TransactionType.EXPENSE && !form.splitMode) {
        walletNote(ui, form.walletId)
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
            onSelect = { id -> onEdit { it.copy(toWalletId = id) } },
        )
        if (form.toWalletId == null) PresetHints(ui, HintField.TO_WALLET)
    }

    dateAndTime?.invoke()

    if (transfer) {
        TransferFields(ui, onEdit, quickAmounts)
    } else {
        SplitFields(ui, onEdit, onCreateCategory, quickAmounts)
    }

    OutlinedTextField(
        value = form.note,
        onValueChange = { value -> onEdit { it.copy(note = value) } },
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
                onEdit { f -> f.updateSplit(first.key) { it.copy(hidden = value) } }
            },
        )
    }
    receipts?.invoke()
}

/** Says which archived wallet or category a preset left empty, while it is still empty. */
@Composable
private fun PresetHints(ui: AddEditUiState, field: HintField, splitKey: Int = 0) {
    for (hint in ui.origin?.hints.orEmpty()) {
        if (hint.target == field && (field != HintField.CATEGORY || hint.splitKey == splitKey)) {
            Text(
                hint.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.tertiary,
            )
        }
    }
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

/** Says that spending from a savings or debt wallet is not everyday spending. */
@Composable
private fun walletNote(ui: AddEditUiState, walletId: Long?) {
    val note = when (ui.wallets.find { it.wallet.id == walletId }?.wallet?.type) {
        WalletType.SAVINGS -> "This is a savings wallet."
        WalletType.DEBT -> "This is a debt wallet: spending adds to what you owe."
        else -> null
    }
    note?.let { Text(it, color = MaterialTheme.colorScheme.tertiary) }
}

@Composable
private fun WalletPicker(
    label: String,
    ui: AddEditUiState,
    selected: Long?,
    exclude: Long?,
    error: String?,
    onSelect: (Long) -> Unit,
    /** Archived wallets can be kept if already chosen, but are not offered. */
    offerArchived: Boolean = true,
    tag: String = label,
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
        options = choices.filter {
            it.wallet.id != exclude && (offerArchived || !it.wallet.isArchived)
        },
        optionText = { styled.getValue(it.wallet.id).text },
        optionStyled = { styled.getValue(it.wallet.id) },
        onSelect = { onSelect(it.wallet.id) },
        error = error,
        leadingIcon = {
            IconBadge(IconCatalog.icon(it.wallet.icon), it.wallet.color, size = 28.dp)
        },
        modifier = Modifier
            .fillMaxWidth()
            .testTag(tag),
    )
}

@Composable
private fun DateAndTime(
    millis: Long,
    viewModel: AddEditViewModel,
    onRelative: (() -> Unit)?,
    onChange: (Long) -> Unit,
) {
    val formats = rememberFormats()
    val zone = viewModel.time.zone()
    val current = Instant.ofEpochMilli(millis).atZone(zone).toLocalDateTime()
    fun set(value: LocalDateTime) = onChange(value.atZone(zone).toInstant().toEpochMilli())

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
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
        if (onRelative != null) {
            IconButton(onClick = onRelative) {
                Icon(
                    Icons.Outlined.Update,
                    contentDescription = "Set time relative to another transaction",
                )
            }
        }
    }
}

@Composable
private fun TransferFields(
    ui: AddEditUiState,
    onEdit: ((TransactionForm) -> TransactionForm) -> Unit,
    quickAmounts: Boolean,
) {
    val form = ui.form
    MoneyField(
        value = form.fee,
        onValueChange = { value -> onEdit { it.copy(fee = value) } },
        label = "Fee (optional)",
        rule = MoneyRule.NOT_NEGATIVE,
        showQuickAmounts = quickAmounts,
        error = "Enter a fee of zero or more".takeIf { ValidationError.FeeInvalid in ui.errors },
        modifier = Modifier.testTag("fee"),
    )
    SectionHeader("Who pays the fee")
    CappedFontScale {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            FeePayer.entries.forEachIndexed { index, payer ->
                SegmentedButton(
                    selected = form.feePayer == payer,
                    onClick = { onEdit { it.copy(feePayer = payer) } },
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
    onEdit: ((TransactionForm) -> TransactionForm) -> Unit,
    onCreateCategory: (CategoryType) -> Unit,
    quickAmounts: Boolean,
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
                onCategory = { id -> onEdit { it.selectCategory(split.key, id) } },
                onTags = { tags ->
                    onEdit { f -> f.updateSplit(split.key) { it.copy(tagIds = tags) } }
                },
                onCreateCategory = { onCreateCategory(categoryType) },
                tag = "split_category_$index",
            )
            if (split.categoryId == null) PresetHints(ui, HintField.CATEGORY, split.key)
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
                                onClick = { onEdit { it.removeSplit(split.key) } },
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
                            onEdit { f ->
                                f.updateSplit(split.key) { it.copy(amount = value) }
                            }
                        },
                        label = "Split amount",
                        rule = MoneyRule.POSITIVE,
                        showQuickAmounts = quickAmounts,
                        error = "Enter an amount greater than zero"
                            .takeIf { ValidationError.SplitAmountNotPositive(index) in errors },
                        modifier = Modifier.testTag("split_amount_$index"),
                    )
                    val splitWallet = form.walletOf(split)
                    val archived = splitWallet != null && splitWallet in ui.archivedSplitWallets
                    WalletPicker(
                        label = "Split wallet",
                        ui = ui,
                        selected = splitWallet,
                        exclude = null,
                        error = if (archived) {
                            "This wallet is archived. Choose another."
                        } else {
                            "Choose a wallet".takeIf {
                                splitWallet == null && ValidationError.WalletMissing in errors
                            }
                        },
                        onSelect = { id ->
                            onEdit { f -> f.updateSplit(split.key) { it.copy(walletId = id) } }
                        },
                        offerArchived = false,
                        tag = "split_wallet_$index",
                    )
                    // A preset's note about a wallet it left empty is said once, on the first such split.
                    if (splitWallet == null &&
                        form.splits.indexOfFirst { form.walletOf(it) == null } == index
                    ) {
                        PresetHints(ui, HintField.WALLET)
                    }
                    if (form.type == TransactionType.EXPENSE) walletNote(ui, splitWallet)
                    content()
                    OutlinedTextField(
                        value = split.note,
                        onValueChange = { value ->
                            onEdit { f ->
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
                            onEdit { f ->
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
            onClick = { onEdit { it.enableSplit() } },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("Split into categories") }
        return
    }

    ui.splitDifference?.let { difference ->
        val total = MoneyExpression.centavos(form.amount) ?: 0
        Text(
            "Allocated ${Money.formatVisible(total - difference)} of ${Money.formatVisible(total)}. " + when {
                difference > 0 -> "${Money.formatVisible(difference)} left to allocate."
                difference < 0 -> "${Money.formatVisible(-difference)} over."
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
            onClick = { onEdit { it.addSplit() } },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("Add split") }
        if (form.type.canBeHidden) {
            val allHidden = form.allSplitsHidden
            TextButton(
                onClick = { onEdit { it.setAllHidden(!allHidden) } },
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("hide_all_splits"),
            ) { Text(if (allHidden) "Show all" else "Hide all") }
        }
        TextButton(
            onClick = {
                val extras = form.splits.drop(1)
                    .any { it.categoryId != null || it.amount.isNotEmpty() }
                if (extras) confirmMerge = true else onEdit { it.disableSplit() }
            },
            modifier = Modifier.heightIn(min = 48.dp),
        ) { Text("Stop splitting") }
    }
    if (confirmMerge) {
        ConfirmDialog(
            title = "Stop splitting?",
            message = "Only the first split's category, tags, note and wallet are kept.",
            confirmLabel = "Stop splitting",
            onConfirm = {
                confirmMerge = false
                onEdit { it.disableSplit() }
            },
            onDismiss = { confirmMerge = false },
        )
    }
}
