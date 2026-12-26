package com.pesobudget.app.ui.screens.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.StatsTypeFilter
import com.pesobudget.app.ui.components.AmountText
import com.pesobudget.app.ui.components.CappedFontScale
import com.pesobudget.app.ui.theme.LocalStatusColors

/** Which picker is open. */
private enum class Picker { WALLET, CATEGORY, TAG, TYPE }

private val TYPE_LABELS = listOf(
    StatsTypeFilter.ALL to "All",
    StatsTypeFilter.INCOME_ONLY to "Income",
    StatsTypeFilter.EXPENSE_ONLY to "Expense",
)

private fun typeLabel(type: StatsTypeFilter) = when (type) {
    StatsTypeFilter.ALL -> "All"
    StatsTypeFilter.INCOME_ONLY -> "Income only"
    StatsTypeFilter.EXPENSE_ONLY -> "Expense only"
}

/** "Food", or "Food +2" when more are chosen. */
private fun summary(names: List<String>): String =
    if (names.size <= 1) names.firstOrNull().orEmpty() else "${names.first()} +${names.size - 1}"

/**
 * The row of filter chips: one chip for each of wallet, category, tag and type that opens its
 * picker, a removable chip for each filter that is set, and Clear filters while any is.
 */
@Composable
internal fun FilterBar(data: StatisticsUiState, viewModel: StatisticsViewModel) {
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    val filter = data.statFilter
    val open = picker?.let { Picker.valueOf(it) }
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().testTag("filter_bar"),
    ) {
        for ((kind, label, tag) in listOf(
            Triple(Picker.WALLET, "Wallet", "filter_chip_wallet"),
            Triple(Picker.CATEGORY, "Category", "filter_chip_category"),
            Triple(Picker.TAG, "Tag", "filter_chip_tag"),
            Triple(Picker.TYPE, "Type", "filter_chip_type"),
        )) {
            FilterChip(
                selected = false,
                onClick = { picker = kind.name },
                label = { Text(label) },
                trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) },
                modifier = Modifier.heightIn(min = 48.dp).testTag(tag),
            )
        }
    }
    if (filter.isActive) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().testTag("active_filters"),
        ) {
            filter.walletId?.let { id ->
                val name = data.wallets.find { it.wallet.id == id }?.wallet?.name.orEmpty()
                ActiveChip("Wallet: $name", "active_wallet") { viewModel.setWallet(null) }
            }
            if (filter.categoryIds.isNotEmpty()) {
                val names = data.categories.map { it.category }
                    .filter { it.id in filter.categoryIds }.map { it.name }
                ActiveChip("Category: ${summary(names)}", "active_category") {
                    viewModel.setCategories(emptySet())
                }
            }
            if (filter.tagIds.isNotEmpty()) {
                val names = data.categories.flatMap { it.tags }
                    .filter { it.id in filter.tagIds }.map { it.name }
                ActiveChip("Tag: ${summary(names)}", "active_tag") {
                    viewModel.setTags(emptySet())
                }
            }
            if (filter.type != StatsTypeFilter.ALL) {
                ActiveChip("Type: ${typeLabel(filter.type)}", "active_type") {
                    viewModel.setType(StatsTypeFilter.ALL)
                }
            }
            TextButton(
                onClick = viewModel::clearFilters,
                modifier = Modifier.heightIn(min = 48.dp).testTag("clear_filters"),
            ) { Text("Clear filters") }
        }
    }
    when (open) {
        null -> Unit
        Picker.WALLET -> WalletFilterDialog(
            data = data,
            onPick = {
                picker = null
                viewModel.setWallet(it)
            },
            onDismiss = { picker = null },
        )
        Picker.CATEGORY -> CategoryFilterDialog(
            categories = data.categories,
            selected = filter.categoryIds,
            onApply = {
                picker = null
                viewModel.setCategories(it)
            },
            onDismiss = { picker = null },
        )
        Picker.TAG -> TagFilterDialog(
            categories = data.categories,
            selected = filter.tagIds,
            onApply = {
                picker = null
                viewModel.setTags(it)
            },
            onDismiss = { picker = null },
        )
        Picker.TYPE -> TypeFilterDialog(
            selected = filter.type,
            onPick = {
                picker = null
                viewModel.setType(it)
            },
            onDismiss = { picker = null },
        )
    }
}

@Composable
private fun ActiveChip(label: String, tag: String, onRemove: () -> Unit) {
    InputChip(
        selected = true,
        onClick = onRemove,
        label = { Text(label) },
        trailingIcon = { Icon(Icons.Outlined.Close, contentDescription = "Remove filter") },
        modifier = Modifier.heightIn(min = 48.dp).testTag(tag),
    )
}

@Composable
private fun WalletFilterDialog(
    data: StatisticsUiState,
    onPick: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val choices = listOf<Pair<Long?, String>>(null to "All wallets") + data.walletChoices.map {
        val suffix = if (it.wallet.isArchived) " (archived)" else ""
        it.wallet.id to it.wallet.name + suffix
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Filter by wallet") },
        text = {
            LazyColumn(Modifier.fillMaxWidth().testTag("wallet_filter_options")) {
                items(choices) { (id, name) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = id == data.statFilter.walletId,
                                onClick = { onPick(id) },
                                role = Role.RadioButton,
                            )
                            .testTag("filter_wallet_${id ?: "all"}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = id == data.statFilter.walletId, onClick = null)
                        Text(name, Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** A row of a multi-select list. */
@Composable
private fun CheckRow(label: String, checked: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, onValueChange = onChange, role = Role.Checkbox)
            .testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, Modifier.padding(start = 12.dp))
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .padding(top = 12.dp, bottom = 4.dp)
            .semantics { heading() },
    )
}

private sealed interface PickerRow {
    data class Header(val text: String) : PickerRow
    data class Option(val id: Long, val label: String) : PickerRow
}

/** A multi-select list in a dialog; [onApply] gets the ids that are ticked. */
@Composable
private fun MultiSelectDialog(
    title: String,
    rows: List<PickerRow>,
    empty: String,
    selected: Set<Long>,
    listTag: String,
    optionTag: String,
    onApply: (Set<Long>) -> Unit,
    onDismiss: () -> Unit,
) {
    var ticked by remember { mutableStateOf(selected) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            if (rows.isEmpty()) {
                Text(empty)
            } else {
                LazyColumn(Modifier.fillMaxWidth().testTag(listTag)) {
                    items(rows) { row ->
                        when (row) {
                            is PickerRow.Header -> SectionHeader(row.text)
                            is PickerRow.Option -> CheckRow(
                                label = row.label,
                                checked = row.id in ticked,
                                tag = "${optionTag}_${row.id}",
                                onChange = { on ->
                                    ticked = if (on) ticked + row.id else ticked - row.id
                                },
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onApply(ticked) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("filter_apply"),
            ) { Text("Apply") }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { ticked = emptySet() }) { Text("Select none") }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

@Composable
private fun CategoryFilterDialog(
    categories: List<CategoryWithTags>,
    selected: Set<Long>,
    onApply: (Set<Long>) -> Unit,
    onDismiss: () -> Unit,
) {
    val rows = buildList {
        for ((type, heading) in listOf(
            CategoryType.EXPENSE to "Expense categories",
            CategoryType.INCOME to "Income categories",
        )) {
            val group = categories.map { it.category }.filter { it.type == type }
            if (group.isEmpty()) continue
            add(PickerRow.Header(heading))
            for (category in group) {
                val suffix = if (category.isArchived) " (archived)" else ""
                add(PickerRow.Option(category.id, category.name + suffix))
            }
        }
    }
    MultiSelectDialog(
        title = "Filter by category",
        rows = rows,
        empty = "There are no categories yet.",
        selected = selected,
        listTag = "category_filter_options",
        optionTag = "filter_category",
        onApply = onApply,
        onDismiss = onDismiss,
    )
}

@Composable
private fun TagFilterDialog(
    categories: List<CategoryWithTags>,
    selected: Set<Long>,
    onApply: (Set<Long>) -> Unit,
    onDismiss: () -> Unit,
) {
    val rows = buildList {
        for (item in categories) {
            if (item.tags.isEmpty()) continue
            add(PickerRow.Header(item.category.name))
            for (tag in item.tags) add(PickerRow.Option(tag.id, tag.name))
        }
    }
    MultiSelectDialog(
        title = "Filter by tag",
        rows = rows,
        empty = "There are no tags yet. Tags are added to a category in Settings.",
        selected = selected,
        listTag = "tag_filter_options",
        optionTag = "filter_tag",
        onApply = onApply,
        onDismiss = onDismiss,
    )
}

@Composable
private fun TypeFilterDialog(
    selected: StatsTypeFilter,
    onPick: (StatsTypeFilter) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Filter by type") },
        text = {
            CappedFontScale {
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    TYPE_LABELS.forEachIndexed { index, (type, label) ->
                        SegmentedButton(
                            selected = selected == type,
                            onClick = { onPick(type) },
                            shape = SegmentedButtonDefaults.itemShape(index, TYPE_LABELS.size),
                            modifier = Modifier.testTag("filter_type_${type.name}"),
                        ) { Text(label) }
                    }
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * The totals of what the filters let through, at the top of Statistics while any is set.
 * Everything here follows the same filters and hidden splits as the charts below it.
 */
@Composable
internal fun FilteredTotalCard(data: StatisticsUiState, onClear: () -> Unit) {
    val totals = data.statistics.totals
    val colors = LocalStatusColors.current
    val plain = MaterialTheme.colorScheme.onSurface
    ChartCard("Filtered total") {
        @Composable
        fun line(label: String, content: @Composable () -> Unit) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(label)
                content()
            }
        }
        line("Total income") {
            AmountText(totals.income, Modifier.testTag("filtered_income"), color = colors.positive)
        }
        line("Total expense") {
            AmountText(totals.expense, Modifier.testTag("filtered_expense"), color = colors.negative)
        }
        line("Net") {
            AmountText(
                totals.net,
                Modifier.testTag("filtered_net"),
                color = if (totals.net < 0) colors.negative else plain,
            )
        }
        line("Matching splits") {
            Text(data.filteredSplitCount.toString(), Modifier.testTag("filtered_count"))
        }
        line("Hidden splits") {
            Text(data.statistics.hiddenSplitCount.toString(), Modifier.testTag("filtered_hidden"))
        }
        TextButton(
            onClick = onClear,
            modifier = Modifier.heightIn(min = 48.dp).testTag("clear_filters_card"),
        ) { Text("Clear filters") }
    }
}
