package com.pesobudget.app.ui.components.filters

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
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
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.domain.model.TransactionFilter
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.MoneyExpression
import com.pesobudget.app.ui.components.Formats
import com.pesobudget.app.ui.components.MoneyField
import com.pesobudget.app.ui.components.MoneyRule
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.domain.model.StatsTypeFilter
import com.pesobudget.app.ui.components.AmountText
import com.pesobudget.app.ui.components.CappedFontScale
import com.pesobudget.app.ui.theme.LocalStatusColors

/** Which picker is open. */
private enum class Picker { WALLET, CATEGORY, TAG, TYPE, ANCHOR }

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

/** What the chips offer to choose from. */
class FilterChoices(
    /** The wallets that may be chosen; one that is chosen already is among them. */
    val wallets: List<WalletEntity>,
    val categories: List<CategoryWithTags>,
)

/**
 * The row of filter chips both tabs are built from, over one [TransactionFilter]: a search field,
 * a chip for each of wallet, category, tag and type that opens its picker, an Amount chip that
 * opens the two bounds, a "From transaction…" chip, a removable chip for each filter that is
 * set, and Clear filters while any is. What a tab does not offer is switched off: [showSearch],
 * [showAmountRange], and [showAnchor], which only Statistics offers. Changes go out through
 * [onChange]; the tab keeps and saves the filter.
 */
@Composable
fun FilterChipsRow(
    filter: TransactionFilter,
    onChange: ((TransactionFilter) -> TransactionFilter) -> Unit,
    choices: FilterChoices,
    formats: Formats,
    showAnchor: Boolean,
    showSearch: Boolean,
    showAmountRange: Boolean,
    hasActiveFilter: Boolean,
    onClear: () -> Unit,
    /** The name of the anchor transaction, when one is set and exists. */
    anchorLabel: String? = null,
    /** The transactions the anchor can be chosen from, for what [onAnchorSearch] last asked. */
    anchorRows: StateFlow<List<TransactionWithDetails>> = NO_ROWS,
    onAnchorSearch: (String) -> Unit = {},
) {
    var picker by rememberSaveable { mutableStateOf<String?>(null) }
    var amountOpen by rememberSaveable { mutableStateOf(false) }
    val open = picker?.let { Picker.valueOf(it) }
    if (showSearch) {
        SearchField(
            committed = filter.searchQuery,
            onCommit = { text -> onChange { it.copy(searchQuery = text) } },
        )
    }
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
        if (showAmountRange) {
            FilterChip(
                selected = amountOpen,
                onClick = { amountOpen = !amountOpen },
                label = { Text("Amount") },
                trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("filter_chip_amount"),
            )
        }
        if (showAnchor) {
            if (anchorLabel == null) {
                FilterChip(
                    selected = false,
                    onClick = { picker = Picker.ANCHOR.name },
                    label = { Text("From transaction…") },
                    modifier = Modifier.heightIn(min = 48.dp).testTag("filter_chip_anchor"),
                )
            } else {
                ActiveChip("From: $anchorLabel", "filter_chip_anchor") {
                    onChange { it.withAnchor(null) }
                }
            }
        }
    }
    if (amountOpen && showAmountRange) {
        AmountFields(filter.amountMin, filter.amountMax) { min, max ->
            onChange { it.copy(amountMin = min, amountMax = max) }
        }
    }
    if (hasActiveFilter) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().testTag("active_filters"),
        ) {
            filter.walletId?.let { id ->
                val name = choices.wallets.find { it.id == id }?.name.orEmpty()
                ActiveChip("Wallet: $name", "active_wallet") { onChange { it.withWallet(null) } }
            }
            if (filter.categoryIds.isNotEmpty()) {
                val names = choices.categories.map { it.category }
                    .filter { it.id in filter.categoryIds }.map { it.name }
                ActiveChip("Category: ${summary(names)}", "active_category") {
                    onChange { it.copy(categoryIds = emptySet()) }
                }
            }
            if (filter.tagIds.isNotEmpty()) {
                val names = choices.categories.flatMap { it.tags }
                    .filter { it.id in filter.tagIds }.map { it.name }
                ActiveChip("Tag: ${summary(names)}", "active_tag") {
                    onChange { it.copy(tagIds = emptySet()) }
                }
            }
            if (showAmountRange && (filter.amountMin != null || filter.amountMax != null)) {
                ActiveChip("Amount: ${amountLabel(filter.amountMin, filter.amountMax)}", "active_amount") {
                    onChange { it.copy(amountMin = null, amountMax = null) }
                }
            }
            if (filter.type != StatsTypeFilter.ALL) {
                ActiveChip("Type: ${typeLabel(filter.type)}", "active_type") {
                    onChange { it.withType(StatsTypeFilter.ALL) }
                }
            }
            TextButton(
                onClick = onClear,
                modifier = Modifier.heightIn(min = 48.dp).testTag("clear_filters"),
            ) { Text("Clear filters") }
        }
    }
    when (open) {
        null -> Unit
        Picker.WALLET -> WalletFilterDialog(
            wallets = choices.wallets,
            selected = filter.walletId,
            onPick = { id ->
                picker = null
                onChange { it.withWallet(id) }
            },
            onDismiss = { picker = null },
        )
        Picker.CATEGORY -> CategoryFilterDialog(
            categories = choices.categories,
            selected = filter.categoryIds,
            onApply = { ids ->
                picker = null
                onChange { it.copy(categoryIds = ids) }
            },
            onDismiss = { picker = null },
        )
        Picker.TAG -> TagFilterDialog(
            categories = choices.categories,
            selected = filter.tagIds,
            onApply = { ids ->
                picker = null
                onChange { it.copy(tagIds = ids) }
            },
            onDismiss = { picker = null },
        )
        Picker.ANCHOR -> AnchorPickerSheet(
            rows = anchorRows,
            onSearch = onAnchorSearch,
            formats = formats,
            onPick = { id ->
                picker = null
                onChange { it.withAnchor(id) }
            },
            onDismiss = { picker = null },
        )
        Picker.TYPE -> TypeFilterDialog(
            selected = filter.type,
            onPick = { type ->
                picker = null
                onChange { it.withType(type) }
            },
            onDismiss = { picker = null },
        )
    }
}

private val NO_ROWS: StateFlow<List<TransactionWithDetails>> =
    MutableStateFlow<List<TransactionWithDetails>>(emptyList()).asStateFlow()

/** "≥ ₱10.00", "≤ ₱50.00" or "₱10.00 – ₱50.00". */
private fun amountLabel(min: Long?, max: Long?): String = when {
    min != null && max != null -> "${Money.format(min)} – ${Money.format(max)}"
    min != null -> "≥ ${Money.format(min)}"
    max != null -> "≤ ${Money.format(max)}"
    else -> ""
}

/**
 * History's search, over every split. Typing is sent on after a short pause so each key does not
 * rerun every query; clearing is sent at once.
 */
@Composable
private fun SearchField(committed: String, onCommit: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(committed) }
    var sent by remember { mutableStateOf(committed) }
    // Changed from outside (Clear filters): show that.
    LaunchedEffect(committed) {
        if (committed != sent) {
            text = committed
            sent = committed
        }
    }
    LaunchedEffect(text) {
        if (text != sent) {
            delay(SEARCH_DELAY_MILLIS)
            sent = text
            onCommit(text)
        }
    }
    OutlinedTextField(
        value = text,
        onValueChange = { text = it },
        placeholder = { Text("Search notes, categories, tags, wallets, amounts") },
        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
        trailingIcon = {
            if (text.isNotEmpty()) {
                IconButton(
                    onClick = {
                        text = ""
                        sent = ""
                        onCommit("")
                    },
                    modifier = Modifier.testTag("stat_search_clear"),
                ) { Icon(Icons.Outlined.Close, contentDescription = "Clear search") }
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        modifier = Modifier.fillMaxWidth().testTag("stat_search"),
    )
}

private const val SEARCH_DELAY_MILLIS = 300L

private val ANCHOR_LIST_HEIGHT = 320.dp

/** The two ends of the amount range, as History's filter has them: Minimum and Maximum. */
@Composable
private fun AmountFields(min: Long?, max: Long?, onChange: (Long?, Long?) -> Unit) {
    var minText by rememberSaveable { mutableStateOf(min?.let(Money::toPlain).orEmpty()) }
    var maxText by rememberSaveable { mutableStateOf(max?.let(Money::toPlain).orEmpty()) }
    var sent by remember { mutableStateOf(min to max) }
    val typed = MoneyExpression.centavos(minText) to MoneyExpression.centavos(maxText)
    // Changed from outside (a chip's cross, Clear filters): show that.
    LaunchedEffect(min, max) {
        if (min to max != sent) {
            minText = min?.let(Money::toPlain).orEmpty()
            maxText = max?.let(Money::toPlain).orEmpty()
            sent = min to max
        }
    }
    LaunchedEffect(typed) {
        if (typed != sent) {
            delay(SEARCH_DELAY_MILLIS)
            sent = typed
            onChange(typed.first, typed.second)
        }
    }
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        // A column each: a money field is the field and its helpers, stacked.
        Column(Modifier.weight(1f)) {
            MoneyField(
                value = minText,
                onValueChange = { minText = it },
                label = "Minimum",
                rule = MoneyRule.NOT_NEGATIVE,
                error = "Above maximum".takeIf {
                    typed.first != null && typed.second != null && typed.first!! > typed.second!!
                },
                modifier = Modifier.testTag("amount_min"),
            )
        }
        Column(Modifier.weight(1f)) {
            MoneyField(
                value = maxText,
                onValueChange = { maxText = it },
                label = "Maximum",
                rule = MoneyRule.NOT_NEGATIVE,
                modifier = Modifier.testTag("amount_max"),
            )
        }
    }
}

/** Choose the transaction a period starts at, from the newest or by searching. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AnchorPickerSheet(
    rows: StateFlow<List<TransactionWithDetails>>,
    onSearch: (String) -> Unit,
    formats: Formats,
    onPick: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    var text by rememberSaveable { mutableStateOf("") }
    val found by rows.collectAsState()
    LaunchedEffect(text) { onSearch(text) }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp)) {
            Text(
                "Start from a transaction",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(bottom = 8.dp).semantics { heading() },
            )
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                placeholder = { Text("Search") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("anchor_search"),
            )
            if (found.isEmpty()) {
                Text(
                    "No transactions found.",
                    modifier = Modifier.padding(top = 12.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
            LazyColumn(Modifier.fillMaxWidth().height(ANCHOR_LIST_HEIGHT).testTag("anchor_options")) {
                items(found) { row ->
                    val transaction = row.transaction
                    val name = transaction.note.orEmpty().trim().ifEmpty {
                        row.orderedSplits().firstOrNull()?.category?.name ?: "Transfer"
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(
                                selected = false,
                                onClick = { onPick(transaction.id) },
                                role = Role.Button,
                            )
                            .padding(vertical = 6.dp)
                            .testTag("anchor_option_${transaction.id}"),
                    ) {
                        Text(name, style = MaterialTheme.typography.bodyLarge)
                        Text(
                            "${formats.dateOf(transaction.dateTime)} · " +
                                Money.format(transaction.amount),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }
        }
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
    wallets: List<WalletEntity>,
    selected: Long?,
    onPick: (Long?) -> Unit,
    onDismiss: () -> Unit,
) {
    val choices = listOf<Pair<Long?, String>>(null to "All wallets") + wallets.map {
        val suffix = if (it.isArchived) " (archived)" else ""
        it.id to it.name + suffix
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
                                selected = id == selected,
                                onClick = { onPick(id) },
                                role = Role.RadioButton,
                            )
                            .testTag("filter_wallet_${id ?: "all"}"),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = id == selected, onClick = null)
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
private fun FilterSectionHeader(text: String) {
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
                            is PickerRow.Header -> FilterSectionHeader(row.text)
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

