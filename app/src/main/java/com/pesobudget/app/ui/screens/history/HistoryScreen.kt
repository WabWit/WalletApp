package com.pesobudget.app.ui.screens.history

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.ViewList
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.FilterList
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.SearchOff
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.LoadState
import androidx.paging.compose.LazyPagingItems
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.domain.model.HiddenFilter
import com.pesobudget.app.domain.model.HistoryViewMode
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.MoneyExpression
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.ui.components.AmountText
import com.pesobudget.app.ui.components.DelayedLoading
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.ErrorState
import com.pesobudget.app.ui.components.Formats
import com.pesobudget.app.ui.components.LocalOfferUndo
import com.pesobudget.app.ui.components.LocalShowMessage
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.TransactionRow
import com.pesobudget.app.ui.screens.presets.suggestedPresetName
import com.pesobudget.app.ui.components.NamePrompt
import com.pesobudget.app.domain.usecase.PresetRules
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.collectImmediately
import com.pesobudget.app.ui.components.rememberFormats
import java.time.LocalDate

@Composable
fun HistoryScreen(onEdit: (Long) -> Unit, onAdd: () -> Unit) {
    val viewModel = appViewModel { c, handle ->
        HistoryViewModel(
            handle, c.transactions, c.wallets, c.categories, c.deletions, c.presets, c.time,
            c.preferences,
        )
    }
    val form by viewModel.form.collectImmediately()
    val options by viewModel.options.collectAsStateWithLifecycle()
    val total by viewModel.total.collectAsStateWithLifecycle()
    val dailyNet by viewModel.dailyNet.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val shown by viewModel.shown.collectAsStateWithLifecycle()
    val expanded by viewModel.expanded.collectAsStateWithLifecycle()
    val viewMode by viewModel.viewMode.collectAsStateWithLifecycle()
    val calendar = viewMode == HistoryViewMode.CALENDAR
    val items = viewModel.items.collectAsLazyPagingItems()
    var showFilters by rememberSaveable { mutableStateOf(false) }
    // The transaction being saved as a preset, and the name to start from.
    var presetFor by rememberSaveable { mutableStateOf<Long?>(null) }
    var presetStart by rememberSaveable { mutableStateOf("") }
    var presetError by remember { mutableStateOf<String?>(null) }

    val showMessage = LocalShowMessage.current
    LaunchedEffect(message) {
        message?.let {
            showMessage(it)
            viewModel.messageShown()
        }
    }

    val offerUndo = LocalOfferUndo.current
    LaunchedEffect(shown) {
        shown?.let { id ->
            offerUndo("Shown in statistics") { viewModel.hideAgain(id) }
            viewModel.shownHandled()
        }
    }

    Box(Modifier.fillMaxSize()) {
    ScreenScaffold(
        title = "History",
        actions = {
            if (!calendar) {
                IconButton(
                    onClick = { viewModel.setExpanded(!expanded) },
                    modifier = Modifier.testTag("history_expand_toggle"),
                ) {
                    if (expanded) {
                        Icon(Icons.Outlined.UnfoldLess, contentDescription = "Group transactions")
                    } else {
                        Icon(Icons.Outlined.UnfoldMore, contentDescription = "Show splits separately")
                    }
                }
            }
            IconButton(
                onClick = viewModel::toggleCalendar,
                modifier = Modifier.testTag("history_calendar_toggle"),
            ) {
                if (calendar) {
                    Icon(Icons.AutoMirrored.Outlined.ViewList, contentDescription = "List view")
                } else {
                    Icon(Icons.Outlined.CalendarMonth, contentDescription = "Calendar view")
                }
            }
            IconButton(onClick = { showFilters = true }) {
                BadgedBox(
                    badge = { if (form.filterCount > 0) Badge { Text("${form.filterCount}") } },
                ) {
                    Icon(
                        Icons.Outlined.FilterList,
                        contentDescription = "Filters, ${form.filterCount} active",
                    )
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding(),
        ) {
            if (total != 0) {
                OutlinedTextField(
                    value = form.query,
                    onValueChange = { value -> viewModel.edit { it.copy(query = value) } },
                    placeholder = { Text("Search") },
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    trailingIcon = if (form.query.isNotEmpty()) {
                        {
                            IconButton(onClick = { viewModel.edit { it.copy(query = "") } }) {
                                Icon(Icons.Outlined.Close, contentDescription = "Clear search")
                            }
                        }
                    } else {
                        null
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .testTag("search"),
                )
            }
            ActiveFilters(form, options, viewModel::edit)

            val refresh = items.loadState.refresh
            when {
                calendar -> CalendarContent(
                    viewModel, onEdit, onSaveAsPreset = { id, name ->
                        presetError = null
                        presetStart = name
                        presetFor = id
                    },
                )
                total == 0 -> EmptyState(
                    icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                    title = "No transactions yet",
                    message = "Record your first expense, income or transfer.",
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState()),
                    actionLabel = "Add transaction",
                    onAction = onAdd,
                )
                items.itemCount == 0 && refresh is LoadState.Error -> ErrorState(
                    refresh.error.message ?: "Could not load transactions.",
                    items::retry,
                    Modifier.fillMaxSize(),
                )
                items.itemCount == 0 && refresh is LoadState.NotLoading && total != null ->
                    EmptyState(
                        icon = Icons.Outlined.SearchOff,
                        title = "No matching transactions",
                        message = "Nothing matches your search and filters.",
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState()),
                        actionLabel = "Clear search and filters",
                        onAction = { viewModel.edit { FilterForm() } },
                    )
                items.itemCount == 0 -> DelayedLoading()
                else -> TransactionList(
                    form, expanded, items, dailyNet, onEdit, viewModel::delete,
                    viewModel::showInStatistics, viewModel::showSplitInStatistics,
                    onSaveAsPreset = { id, name ->
                        presetError = null
                        presetStart = name
                        presetFor = id
                    },
                )
            }
        }
    }

    presetFor?.let { id ->
        NamePrompt(
            title = "Save as preset",
            label = "Preset name",
            initialName = presetStart,
            confirmLabel = "Save preset",
            error = presetError,
            maxLength = PresetRules.MAX_NAME_LENGTH,
            onConfirm = { name ->
                viewModel.saveAsPreset(id, name) { error ->
                    if (error == null) {
                        presetFor = null
                        showMessage("Preset saved")
                    } else {
                        presetError = error
                    }
                }
            },
            onDismiss = { presetFor = null },
        )
    }
    }

    if (showFilters) {
        FilterSheet(
            form = form,
            options = options,
            today = viewModel.time.today().date,
            onChange = viewModel::edit,
            onDismiss = { showFilters = false },
        )
    }
}

@Composable
private fun TransactionList(
    form: FilterForm,
    expanded: Boolean,
    items: LazyPagingItems<HistoryItem>,
    dailyNet: Map<LocalDate, Long>,
    onEdit: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onShowInStatistics: (Long) -> Unit,
    onShowSplitInStatistics: (id: Long, splitId: Long) -> Unit,
    onSaveAsPreset: (id: Long, suggestedName: String) -> Unit,
) {
    val formats = rememberFormats()
    val listState = rememberLazyListState()
    // A new search or filter starts from the top; returning to the screen keeps the place.
    var shownFor by rememberSaveable { mutableIntStateOf(form.toFilter().hashCode() * 2 + if (expanded) 1 else 0) }
    val current = form.toFilter().hashCode() * 2 + if (expanded) 1 else 0
    LaunchedEffect(current) {
        if (current != shownFor) {
            shownFor = current
            listState.scrollToItem(0)
        }
    }
    LazyColumn(
        state = listState,
        contentPadding = PaddingValues(bottom = 16.dp),
        modifier = Modifier
            .fillMaxSize()
            .testTag("history_list"),
    ) {
        items(
            count = items.itemCount,
            key = items.itemKey { it.key },
            contentType = items.itemContentType { it is HistoryItem.Header },
        ) { index ->
            when (val item = items[index]) {
                is HistoryItem.Header -> DayHeader(item.date, dailyNet[item.date], formats)
                is HistoryItem.Row -> SwipeableRow(
                    item.details,
                    onEdit,
                    onDelete,
                    onShowInStatistics = {
                        // A row of its own shows only its own split again.
                        if (item.splitId == null) onShowInStatistics(it)
                        else onShowSplitInStatistics(it, item.splitId)
                    },
                    onSaveAsPreset = onSaveAsPreset,
                    title = item.title,
                    tag = "row_${item.key}",
                )
                null -> Unit
            }
        }
        if (items.loadState.append is LoadState.Loading) {
            item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
        }
    }
}

/** The calendar of History: a month of daily nets, and the rows of the day picked in it. */
@Composable
private fun CalendarContent(
    viewModel: HistoryViewModel,
    onEdit: (Long) -> Unit,
    onSaveAsPreset: (id: Long, suggestedName: String) -> Unit,
) {
    val month by viewModel.month.collectAsStateWithLifecycle()
    val selected by viewModel.selectedDay.collectAsStateWithLifecycle()
    val nets by viewModel.calendarNets.collectAsStateWithLifecycle()
    val range by viewModel.calendarRange.collectAsStateWithLifecycle()
    val dayRows = viewModel.dayItems.collectAsLazyPagingItems()
    val first = LocalDate.ofEpochDay(month)
    val selectedDate = selected?.let(LocalDate::ofEpochDay)
    val monthIsEmpty = nets.keys.none { it.year == first.year && it.month == first.month }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        MonthGrid(
            month = first,
            nets = nets,
            allowed = range,
            selected = selectedDate,
            onPrevious = { viewModel.showMonth(-1) },
            onNext = { viewModel.showMonth(1) },
            onToday = viewModel::showToday,
            onSelect = viewModel::selectDay,
        )
        if (selectedDate != null) {
            val formats = rememberFormats()
            DayHeader(selectedDate, nets[selectedDate], formats)
            val refresh = dayRows.loadState.refresh
            if (dayRows.itemCount == 0 && refresh is LoadState.NotLoading) {
                MutedText("No transactions on this day", "cal_day_empty")
            }
            for (index in 0 until dayRows.itemCount) {
                val item = dayRows[index] ?: continue
                key(item.key) {
                    SwipeableRow(
                        item.details,
                        onEdit,
                        viewModel::delete,
                        onShowInStatistics = {
                            if (item.splitId == null) viewModel.showInStatistics(it)
                            else viewModel.showSplitInStatistics(it, item.splitId)
                        },
                        onSaveAsPreset = onSaveAsPreset,
                        title = item.title,
                        tag = "row_${item.key}",
                    )
                }
            }
        }
        if (monthIsEmpty) {
            MutedText("No transactions this month", "cal_month_empty")
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun MutedText(text: String, tag: String) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(16.dp)
            .testTag(tag),
    )
}

@Composable
internal fun DayHeader(date: LocalDate, net: Long?, formats: Formats) {
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
            .semantics(mergeDescendants = true) { heading() },
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(formats.dayHeader(date), style = MaterialTheme.typography.titleSmall)
        if (net != null) {
            AmountText(net, style = MaterialTheme.typography.titleSmall, showPlus = true)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SwipeableRow(
    details: TransactionWithDetails,
    onEdit: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onShowInStatistics: (Long) -> Unit,
    onSaveAsPreset: (id: Long, suggestedName: String) -> Unit,
    title: String? = null,
    tag: String = "",
) {
    val id = details.transaction.id
    val delete by rememberUpdatedState({ onDelete(id) })
    // The row always springs back; it disappears when the database no longer returns it.
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = {
            if (it == SwipeToDismissBoxValue.EndToStart) delete()
            false
        },
        positionalThreshold = { distance -> distance * 0.4f },
    )
    var menu by remember { mutableStateOf(false) }
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = false,
        backgroundContent = {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 24.dp),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    Icons.Outlined.Delete,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onErrorContainer,
                )
            }
        },
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .heightIn(min = 56.dp)
                .testTag(tag)
                .combinedClickable(
                    onClickLabel = "Edit",
                    onLongClickLabel = "More options",
                    onClick = { onEdit(id) },
                    onLongClick = { menu = true },
                )
                .semantics {
                    customActions = listOf(
                        CustomAccessibilityAction("Delete") {
                            delete()
                            true
                        },
                    )
                },
        ) {
            TransactionRow(
                details,
                onShowInStatistics = { onShowInStatistics(id) },
                titleOverride = title,
            )
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text("Edit") },
                    onClick = {
                        menu = false
                        onEdit(id)
                    },
                )
                DropdownMenuItem(
                    text = { Text("Save as preset") },
                    onClick = {
                        menu = false
                        onSaveAsPreset(
                            id,
                            suggestedPresetName(
                                details.transaction.note,
                                details.orderedSplits().firstOrNull()?.category?.name,
                                details.transaction.type == TransactionType.TRANSFER,
                            ),
                        )
                    },
                )
                DropdownMenuItem(
                    text = { Text("Delete") },
                    onClick = {
                        menu = false
                        delete()
                    },
                )
            }
        }
    }
}

private class ActiveFilter(val label: String, val remove: (FilterForm) -> FilterForm)

@Composable
private fun ActiveFilters(
    form: FilterForm,
    options: FilterOptions,
    onChange: ((FilterForm) -> FilterForm) -> Unit,
) {
    if (form.filterCount == 0) return
    val formats = rememberFormats()
    val chips = buildList {
        for (type in form.types) {
            add(ActiveFilter(type.filterLabel()) { it.toggleType(type) })
        }
        for (id in form.walletIds) {
            val name = options.wallets.find { it.wallet.id == id }?.wallet?.name ?: "Wallet"
            add(ActiveFilter(name) { it.toggleWallet(id) })
        }
        for (id in form.categoryIds) {
            val name =
                options.categories.find { it.category.id == id }?.category?.name ?: "Category"
            add(ActiveFilter(name) { it.toggleCategory(id, options.categories) })
        }
        for (id in form.tagIds) {
            val name = options.categories.flatMap { it.tags }.find { it.id == id }?.name ?: "Tag"
            add(ActiveFilter("#$name") { it.toggleTag(id) })
        }
        form.preset?.let { preset ->
            val label = if (preset == RangePreset.CUSTOM) {
                val start = form.customStart?.let { formats.date(LocalDate.ofEpochDay(it)) }
                val end = form.customEnd?.let { formats.date(LocalDate.ofEpochDay(it)) }
                listOfNotNull(start, end).joinToString(" – ")
            } else {
                preset.label()
            }
            add(ActiveFilter(label) { it.copy(preset = null, customStart = null, customEnd = null) })
        }
        MoneyExpression.centavos(form.minAmount)?.let { min ->
            add(ActiveFilter("At least ${Money.format(min)}") { it.copy(minAmount = "") })
        }
        MoneyExpression.centavos(form.maxAmount)?.let { max ->
            add(ActiveFilter("At most ${Money.format(max)}") { it.copy(maxAmount = "") })
        }
        if (form.hidden != HiddenFilter.ANY) {
            add(ActiveFilter(form.hidden.filterLabel()) { it.copy(hidden = HiddenFilter.ANY) })
        }
    }
    FlowRow(
        modifier = Modifier
            .fillMaxWidth()
            // Many filters scroll within a bounded area so the list stays visible.
            .heightIn(max = 112.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        for (chip in chips) {
            InputChip(
                selected = true,
                onClick = { onChange(chip.remove) },
                label = { Text(chip.label) },
                trailingIcon = {
                    Icon(Icons.Outlined.Close, contentDescription = "Remove filter")
                },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
}
