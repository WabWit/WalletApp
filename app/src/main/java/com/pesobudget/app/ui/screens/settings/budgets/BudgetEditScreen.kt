package com.pesobudget.app.ui.screens.settings.budgets

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.money.MoneyExpression
import com.pesobudget.app.ui.components.ConfirmDialog
import com.pesobudget.app.ui.components.DateButton
import com.pesobudget.app.ui.components.DropdownField
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.IconBadge
import com.pesobudget.app.ui.components.IconCatalog
import com.pesobudget.app.ui.components.LoadState
import com.pesobudget.app.ui.components.LoadStateContent
import com.pesobudget.app.ui.components.MoneyField
import com.pesobudget.app.ui.components.MoneyRule
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.SectionHeader
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.collectImmediately
import com.pesobudget.app.ui.components.rememberFormats
import java.time.LocalDate

private fun PeriodType.label() = when (this) {
    PeriodType.WEEKLY -> "Weekly"
    PeriodType.BIWEEKLY -> "Every 2 weeks"
    PeriodType.MONTHLY -> "Monthly"
    PeriodType.CUSTOM -> "Custom"
}

@Composable
fun BudgetEditScreen(
    onBack: () -> Unit,
    onEditExisting: (Long) -> Unit,
    onCreateCategory: () -> Unit,
) {
    val viewModel = appViewModel { c, handle ->
        BudgetEditViewModel(handle, c.budgets, c.categories, c.time)
    }
    val state by viewModel.state.collectImmediately()
    val data = (state as? LoadState.Ready)?.data
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(data?.flags?.done) { if (data?.flags?.done == true) onBack() }

    ScreenScaffold(
        title = if (data?.isEditing == true) "Edit budget" else "New budget",
        onBack = onBack,
        actions = {
            if (data?.isEditing == true) {
                IconButton(onClick = { confirmDelete = true }) {
                    Icon(Icons.Outlined.Delete, contentDescription = "Delete budget")
                }
            }
        },
    ) { padding ->
        LoadStateContent(state, viewModel::retry, Modifier.padding(padding)) { ui ->
            if (ui.categories.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.Category,
                    title = "Add an expense category first",
                    message = "A budget limits spending in one expense category.",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    actionLabel = "Add category",
                    onAction = onCreateCategory,
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding)
                        .consumeWindowInsets(padding)
                        .imePadding()
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Fields(ui, viewModel, onEditExisting)
                }
            }
        }
        if (confirmDelete) {
            ConfirmDialog(
                title = "Delete budget?",
                message = "Transactions are not affected.",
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
private fun Fields(
    ui: BudgetEditUiState,
    viewModel: BudgetEditViewModel,
    onEditExisting: (Long) -> Unit,
) {
    val form = ui.form
    val show = ui.flags.showErrors
    val formats = rememberFormats()
    DropdownField(
        label = "Expense category",
        selected = ui.categories.find { it.category.id == form.categoryId },
        options = ui.categories,
        optionText = { it.category.name },
        onSelect = { choice -> viewModel.edit { it.copy(categoryId = choice.category.id) } },
        error = "Choose a category".takeIf { show && form.categoryId == null },
        leadingIcon = {
            IconBadge(IconCatalog.icon(it.category.icon), it.category.color, size = 28.dp)
        },
        modifier = Modifier.fillMaxWidth(),
    )
    val duplicate = ui.duplicateId
    // Saving flips the flag before the screen closes, so don't warn about itself.
    if (duplicate != null && !ui.flags.saving && !ui.flags.done) {
        Card(
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.errorContainer,
                contentColor = MaterialTheme.colorScheme.onErrorContainer,
            ),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("This category already has a budget. A category can have only one.")
                OutlinedButton(
                    onClick = { onEditExisting(duplicate) },
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Edit existing budget", color = MaterialTheme.colorScheme.onErrorContainer) }
            }
        }
    }
    MoneyField(
        value = form.amount,
        onValueChange = { value -> viewModel.edit { it.copy(amount = value) } },
        label = "Budget amount per period",
        rule = MoneyRule.POSITIVE,
        error = "Enter an amount greater than zero"
            .takeIf { show && (MoneyExpression.centavos(form.amount) ?: 0) <= 0 },
    )
    SectionHeader("Period")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        for (type in PeriodType.entries) {
            FilterChip(
                selected = form.periodType == type,
                onClick = { viewModel.edit { it.copy(periodType = type) } },
                label = { Text(type.label()) },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
    if (form.periodType == PeriodType.CUSTOM) {
        OutlinedTextField(
            value = form.length,
            onValueChange = { value ->
                viewModel.edit { it.copy(length = value.filter(Char::isDigit).take(4)) }
            },
            label = { Text("Length in days") },
            singleLine = true,
            isError = form.lengthDays == null,
            supportingText = if (form.lengthDays == null) {
                { Text("Enter a number from 1 to 3650") }
            } else {
                null
            },
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.fillMaxWidth(),
        )
    }
    SectionHeader("Start date")
    DateButton(
        date = LocalDate.ofEpochDay(form.startDate),
        onDateChange = { date -> viewModel.edit { it.copy(startDate = date.toEpochDay()) } },
        description = "Change start date",
        modifier = Modifier.fillMaxWidth(),
    )
    Text(
        ui.currentPeriod?.let { "Current period: ${formats.range(it)}" }
            ?: "Enter a length to see the current period.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    ui.flags.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    Button(
        onClick = viewModel::save,
        enabled = duplicate == null && !ui.flags.saving,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
    ) { Text("Save budget") }
}
