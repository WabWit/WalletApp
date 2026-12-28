package com.pesobudget.app.ui.screens.addedit

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.paging.insertSeparators
import androidx.paging.map
import androidx.paging.compose.collectAsLazyPagingItems
import androidx.paging.compose.itemContentType
import androidx.paging.compose.itemKey
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.usecase.RelativeTime
import com.pesobudget.app.ui.components.LocalAppContainer
import com.pesobudget.app.ui.components.TransactionRow
import com.pesobudget.app.ui.components.filters.FilterChipsRow
import com.pesobudget.app.ui.components.filters.FilterChoices
import com.pesobudget.app.ui.components.rememberFormats
import com.pesobudget.app.ui.screens.history.DayHeader
import com.pesobudget.app.ui.screens.history.HistoryItem
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.Instant

private const val MODE_MINUTES = 0
private const val MODE_BETWEEN = 1

private const val SLOT_ANCHOR = "anchor"
private const val SLOT_FIRST = "first"
private const val SLOT_SECOND = "second"

/** The ready-made choices; [CUSTOM] means the minutes are typed. */
private val PRESET_MINUTES = listOf(10, 30, 60)
private const val CUSTOM = -1

private const val DELETED = "That transaction was deleted. Pick another."

/**
 * A full-screen page over the Add screen that works out a date and time from other
 * transactions: some minutes before one, or halfway between two. "Use this time" hands the
 * result to [onUse] as a plain time; nothing about the transactions is kept.
 *
 * Choosing a transaction looks and works like History: its search, filter chips and list, over a
 * filter of its own that starts empty every time the page opens and is never saved.
 */
@Composable
fun RelativeTimePicker(onDismiss: () -> Unit, onUse: (Long) -> Unit) {
    val container = LocalAppContainer.current
    val formats = rememberFormats()
    val scope = rememberCoroutineScope()
    val zone = remember { container.time.zone() }

    var mode by rememberSaveable { mutableStateOf(MODE_MINUTES) }
    var anchorId by rememberSaveable { mutableStateOf<Long?>(null) }
    var firstId by rememberSaveable { mutableStateOf<Long?>(null) }
    var secondId by rememberSaveable { mutableStateOf<Long?>(null) }
    // The slot being chosen again although it has a transaction already.
    var picking by rememberSaveable { mutableStateOf<String?>(null) }
    var preset by rememberSaveable { mutableStateOf(PRESET_MINUTES.first()) }
    var customText by rememberSaveable { mutableStateOf("") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }

    fun idOf(slot: String?): Long? = when (slot) {
        SLOT_ANCHOR -> anchorId
        SLOT_FIRST -> firstId
        SLOT_SECOND -> secondId
        else -> null
    }

    val missing: String? = if (mode == MODE_MINUTES) {
        if (anchorId == null) SLOT_ANCHOR else null
    } else {
        when {
            firstId == null -> SLOT_FIRST
            secondId == null -> SLOT_SECOND
            else -> null
        }
    }
    val slot = picking ?: missing

    // A transaction deleted while it is chosen is dropped, and the person is told.
    val anchor = track(anchorId) { anchorId = null; error = DELETED }
    val first = track(firstId) { firstId = null; error = DELETED }
    val second = track(secondId) { secondId = null; error = DELETED }

    val typed = RelativeTime.parseMinutes(customText)
    val minutes: Long? = if (preset == CUSTOM) (typed as? RelativeTime.Minutes.Valid)?.value
    else preset.toLong()
    val result: Long? = if (mode == MODE_MINUTES) {
        if (anchor != null && minutes != null) {
            RelativeTime.minutesBefore(anchor.transaction.dateTime, minutes)
        } else {
            null
        }
    } else if (first != null && second != null) {
        RelativeTime.between(first.transaction.dateTime, second.transaction.dateTime)
    } else {
        null
    }

    // Back, and the close button, return from choosing again to the summary; otherwise they leave.
    val back = {
        if (picking != null && idOf(picking) != null) picking = null else onDismiss()
    }
    BackHandler(onBack = back)

    fun clear(ids: List<Long>) {
        if (anchorId in ids) anchorId = null
        if (firstId in ids) firstId = null
        if (secondId in ids) secondId = null
    }

    fun use() {
        scope.launch {
            // The transactions are read again: one may have been deleted a moment ago.
            val ids = if (mode == MODE_MINUTES) listOf(anchorId) else listOf(firstId, secondId)
            val times = ids.map { id -> id?.let { container.transactions.get(it)?.transaction?.dateTime } }
            if (times.any { it == null }) {
                clear(ids.filterIndexed { i, _ -> times[i] == null }.filterNotNull())
                error = DELETED
                return@launch
            }
            if (mode == MODE_MINUTES) {
                minutes?.let { onUse(RelativeTime.minutesBefore(times[0]!!, it)) }
            } else {
                onUse(RelativeTime.between(times[0]!!, times[1]!!))
            }
        }
    }

    Surface(
        color = MaterialTheme.colorScheme.background,
        modifier = Modifier
            .fillMaxSize()
            // Taps must not fall through to the Add screen underneath.
            .pointerInput(Unit) { detectTapGestures { } }
            .testTag("relative_time_picker"),
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Relative time") },
                    navigationIcon = {
                        IconButton(onClick = back) {
                            Icon(
                                Icons.Outlined.Close,
                                contentDescription = "Close relative time picker",
                            )
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding(),
            ) {
                val modes = listOf(
                    MODE_MINUTES to "Minutes before",
                    MODE_BETWEEN to "Between two transactions",
                )
                SingleChoiceSegmentedButtonRow(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 8.dp),
                ) {
                    modes.forEachIndexed { index, (value, label) ->
                        SegmentedButton(
                            selected = mode == value,
                            onClick = {
                                mode = value
                                picking = null
                                error = null
                            },
                            shape = SegmentedButtonDefaults.itemShape(index, modes.size),
                            modifier = Modifier.testTag("relative_mode_$value"),
                        ) { Text(label) }
                    }
                }

                if (slot != null) {
                    TransactionPickPane(
                        prompt = when (slot) {
                            SLOT_ANCHOR -> "Choose the transaction to count back from"
                            SLOT_FIRST -> "Choose the first transaction"
                            else -> "Choose the second transaction"
                        },
                        error = error,
                        onPick = { id ->
                            when (slot) {
                                SLOT_ANCHOR -> anchorId = id
                                SLOT_FIRST -> firstId = id
                                else -> secondId = id
                            }
                            picking = null
                            error = null
                        },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    Column(
                        Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        error?.let {
                            Text(it, color = MaterialTheme.colorScheme.error)
                        }
                        if (mode == MODE_MINUTES) {
                            Chosen("Count back from", anchor, "relative_anchor") {
                                picking = SLOT_ANCHOR
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                for (value in PRESET_MINUTES) {
                                    FilterChip(
                                        selected = preset == value,
                                        onClick = { preset = value },
                                        label = { Text("$value minutes before") },
                                        modifier = Modifier.testTag("relative_preset_$value"),
                                    )
                                }
                                FilterChip(
                                    selected = preset == CUSTOM,
                                    onClick = { preset = CUSTOM },
                                    label = { Text("Custom…") },
                                    modifier = Modifier.testTag("relative_preset_custom"),
                                )
                            }
                            if (preset == CUSTOM) {
                                OutlinedTextField(
                                    value = customText,
                                    onValueChange = { customText = it },
                                    label = { Text("Minutes") },
                                    singleLine = true,
                                    isError = typed.error != null,
                                    supportingText = {
                                        Text(
                                            typed.error
                                                ?: "0 to ${RelativeTime.MAX_MINUTES} minutes",
                                        )
                                    },
                                    keyboardOptions = KeyboardOptions(
                                        keyboardType = KeyboardType.Number,
                                    ),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("relative_minutes"),
                                )
                            }
                        } else {
                            Chosen("First transaction", first, "relative_first") {
                                picking = SLOT_FIRST
                            }
                            Chosen("Second transaction", second, "relative_second") {
                                picking = SLOT_SECOND
                            }
                        }
                        if (result != null) {
                            Text(
                                "New time: ${formats.dateTime(result, zone)}",
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier
                                    .padding(top = 8.dp)
                                    .testTag("relative_new_time"),
                            )
                        }
                    }
                    Button(
                        onClick = { use() },
                        enabled = result != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 8.dp)
                            .heightIn(min = 48.dp)
                            .testTag("relative_use"),
                    ) { Text("Use this time") }
                }
            }
        }
    }
}

/** The transaction with [id], kept current; null while loading, and when it is gone [onDeleted]. */
@Composable
private fun track(id: Long?, onDeleted: () -> Unit): TransactionWithDetails? {
    val container = LocalAppContainer.current
    val gone by rememberUpdatedState(onDeleted)
    var details by remember(id) { mutableStateOf<TransactionWithDetails?>(null) }
    LaunchedEffect(id) {
        if (id != null) {
            container.transactions.observeDetails(id).collect { found ->
                details = found
                if (found == null) gone()
            }
        }
    }
    return details
}

/** A chosen transaction, as its row and its date and time; tapping it chooses another. */
@Composable
private fun Chosen(
    label: String,
    details: TransactionWithDetails?,
    tag: String,
    onChange: () -> Unit,
) {
    val formats = rememberFormats()
    val time = LocalAppContainer.current.time
    val zone = remember(time) { time.zone() }
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier
                .clickable(onClickLabel = "Choose another", onClick = onChange)
                .testTag(tag),
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp),
            )
            if (details == null) {
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp))
            } else {
                TransactionRow(details)
                Text(
                    formats.dateTime(details.transaction.dateTime, zone),
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
                )
            }
        }
    }
}

/**
 * History's way of finding a transaction: its search, its filter chips (without the anchor) and
 * its list of days. The filter is this page's own and is gone when the page is.
 */
@Composable
private fun TransactionPickPane(
    prompt: String,
    error: String?,
    onPick: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = LocalAppContainer.current
    val formats = rememberFormats()
    val today = remember { container.time.today() }
    val firstDayOfWeek = formats.firstDayOfWeek
    var filter by remember { mutableStateOf(TransactionFilter()) }

    val wallets by remember(container) { container.wallets.observeAll() }
        .collectAsStateWithLifecycle(emptyList<WalletWithBalance>())
    val categories by remember(container) { container.categories.observeAll() }
        .collectAsStateWithLifecycle(emptyList<CategoryWithTags>())

    val items = remember(filter) {
        container.transactions.paged(filter, today, firstDayOfWeek).map { page ->
            fun date(millis: Long) = Instant.ofEpochMilli(millis).atZone(today.zone).toLocalDate()
            page.map { HistoryItem.Row(it, date(it.transaction.dateTime)) }
                .insertSeparators { before: HistoryItem.Row?, after: HistoryItem.Row? ->
                    val header: HistoryItem? =
                        if (after == null || before?.date == after.date) null
                        else HistoryItem.Header(after.date)
                    header
                }
        }
    }.collectAsLazyPagingItems()

    Column(modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                prompt,
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.semantics { heading() },
            )
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            FilterChipsRow(
                filter = filter,
                onChange = { change -> filter = change(filter) },
                choices = FilterChoices(wallets.map { it.wallet }, categories),
                formats = formats,
                showAnchor = false,
                showSearch = true,
                showAmountRange = true,
                hasActiveFilter = filter.isActive,
                onClear = { filter = TransactionFilter() },
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(bottom = 16.dp),
            modifier = Modifier
                .fillMaxSize()
                .testTag("relative_pick_list"),
        ) {
            items(
                count = items.itemCount,
                key = items.itemKey { it.key },
                contentType = items.itemContentType { it is HistoryItem.Header },
            ) { index ->
                when (val item = items[index]) {
                    is HistoryItem.Header -> DayHeader(item.date, null, formats)
                    is HistoryItem.Row -> {
                        val details = item.details
                        Column(
                            Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.background)
                                .clickable(onClickLabel = "Choose") {
                                    onPick(details.transaction.id)
                                }
                                .testTag("pick_${item.key}"),
                        ) {
                            TransactionRow(details)
                            Box(Modifier.padding(start = 68.dp, end = 16.dp, bottom = 8.dp)) {
                                Text(
                                    formats.time(details.transaction.dateTime),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider()
                        }
                    }
                    null -> Unit
                }
            }
        }
    }
}
