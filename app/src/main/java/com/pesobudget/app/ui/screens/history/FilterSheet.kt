package com.pesobudget.app.ui.screens.history

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.HiddenFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.period.PeriodLabels
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.ui.components.DateButton
import com.pesobudget.app.ui.components.MoneyField
import com.pesobudget.app.ui.components.MoneyRule
import com.pesobudget.app.ui.components.SectionHeader
import java.time.LocalDate

internal fun TransactionType.filterLabel() = when (this) {
    TransactionType.EXPENSE -> "Expense"
    TransactionType.INCOME -> "Income"
    TransactionType.TRANSFER -> "Transfer"
}

internal fun RangePreset.label() = when (this) {
    RangePreset.TODAY -> "Today"
    RangePreset.THIS_WEEK -> "This week"
    RangePreset.THIS_MONTH -> "This month"
    RangePreset.LAST_MONTH -> "Last month"
    RangePreset.LAST_3_MONTHS -> "Last 3 months"
    RangePreset.THIS_YEAR -> "This year"
    RangePreset.CUSTOM -> "Custom"
    else -> PeriodLabels.optionName(this)
}

internal fun HiddenFilter.filterLabel() = when (this) {
    HiddenFilter.ANY -> "Any"
    HiddenFilter.ONLY_HIDDEN -> "Only hidden"
    HiddenFilter.ONLY_SHOWN -> "Only shown"
}

private val HISTORY_PRESETS = listOf(
    RangePreset.TODAY,
    RangePreset.THIS_WEEK,
    RangePreset.THIS_MONTH,
    RangePreset.LAST_MONTH,
    RangePreset.CUSTOM,
)

@Composable
fun FilterSheet(
    form: FilterForm,
    options: FilterOptions,
    today: LocalDate,
    onChange: ((FilterForm) -> FilterForm) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 8.dp),
        ) {
            SectionHeader("Type")
            Chips {
                for (type in TransactionType.entries) {
                    Chip(type.filterLabel(), type in form.types) {
                        onChange { it.toggleType(type) }
                    }
                }
            }

            SectionHeader("Date")
            Chips {
                Chip("Any time", form.preset == null) {
                    onChange { it.withPreset(null, today) }
                }
                for (preset in HISTORY_PRESETS) {
                    Chip(preset.label(), form.preset == preset) {
                        onChange { it.withPreset(preset, today) }
                    }
                }
            }
            if (form.preset == RangePreset.CUSTOM) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    DateButton(
                        date = form.customStart?.let(LocalDate::ofEpochDay) ?: today,
                        onDateChange = { date ->
                            onChange { it.copy(customStart = date.toEpochDay()) }
                        },
                        description = "Start date",
                        modifier = Modifier.weight(1f),
                    )
                    DateButton(
                        date = form.customEnd?.let(LocalDate::ofEpochDay) ?: today,
                        onDateChange = { date ->
                            onChange { it.copy(customEnd = date.toEpochDay()) }
                        },
                        description = "End date",
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Archived wallets are hidden, unless one is still chosen and has to be removable.
            val wallets = options.wallets
                .map { it.wallet }
                .filter { !it.isArchived || it.id in form.walletIds }
            if (wallets.isNotEmpty()) {
                SectionHeader("Wallet")
                Chips {
                    for (wallet in wallets) {
                        val name =
                            if (wallet.isArchived) "${wallet.name} (archived)" else wallet.name
                        Chip(name, wallet.id in form.walletIds) {
                            onChange { it.toggleWallet(wallet.id) }
                        }
                    }
                }
            }

            for (type in CategoryType.entries) {
                val ofType = options.categories.filter { it.category.type == type }
                if (ofType.isEmpty()) continue
                SectionHeader(
                    if (type == CategoryType.EXPENSE) "Expense categories"
                    else "Income categories",
                )
                Chips {
                    for (item in ofType) {
                        Chip(item.category.name, item.category.id in form.categoryIds) {
                            onChange {
                                it.toggleCategory(item.category.id, options.categories)
                            }
                        }
                    }
                }
            }

            // With categories chosen only their tags are offered.
            val tagged = options.categories.filter {
                it.tags.isNotEmpty() &&
                    (form.categoryIds.isEmpty() || it.category.id in form.categoryIds)
            }
            if (tagged.isNotEmpty()) {
                SectionHeader("Tags")
                Chips {
                    for (item in tagged) {
                        for (tag in item.tags) {
                            Chip("${item.category.name}: ${tag.name}", tag.id in form.tagIds) {
                                onChange { it.toggleTag(tag.id) }
                            }
                        }
                    }
                }
            }

            SectionHeader("Amount")
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // A column each: a money field is the field and its helpers, stacked.
                Column(Modifier.weight(1f)) {
                    MoneyField(
                        value = form.minAmount,
                        onValueChange = { value -> onChange { it.copy(minAmount = value) } },
                        label = "Minimum",
                        rule = MoneyRule.NOT_NEGATIVE,
                        error = "Above maximum".takeIf { form.amountRangeIsEmpty },
                    )
                }
                Column(Modifier.weight(1f)) {
                    MoneyField(
                        value = form.maxAmount,
                        onValueChange = { value -> onChange { it.copy(maxAmount = value) } },
                        label = "Maximum",
                        rule = MoneyRule.NOT_NEGATIVE,
                    )
                }
            }

            SectionHeader("Hidden from statistics")
            Chips {
                for (choice in HiddenFilter.entries) {
                    Chip(choice.filterLabel(), form.hidden == choice) {
                        onChange { it.copy(hidden = choice) }
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
            ) {
                TextButton(
                    onClick = { onChange { it.clearFilters() } },
                    enabled = form.filterCount > 0,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) { Text("Clear all") }
                Button(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text("Done")
                }
            }
        }
    }
}

@Composable
private fun Chips(content: @Composable () -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = if (selected) {
            { Icon(Icons.Outlined.Check, contentDescription = null) }
        } else {
            null
        },
        modifier = Modifier.heightIn(min = 48.dp),
    )
}
