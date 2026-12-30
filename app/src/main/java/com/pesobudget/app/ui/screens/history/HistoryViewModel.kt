package com.pesobudget.app.ui.screens.history

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.paging.PagingData
import androidx.paging.cachedIn
import androidx.paging.insertSeparators
import androidx.paging.map
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.data.entity.onlySplit
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.data.repository.PreferencesRepository
import com.pesobudget.app.data.repository.ExpandedRow
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.data.repository.DeletionManager
import com.pesobudget.app.data.repository.PresetRepository
import com.pesobudget.app.data.repository.TimeSource
import com.pesobudget.app.data.repository.TransactionRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.domain.model.FilterDateRange
import com.pesobudget.app.domain.model.HistoryViewMode
import com.pesobudget.app.domain.model.Outcome
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale

sealed interface HistoryItem {
    val key: String

    data class Header(val date: LocalDate) : HistoryItem {
        override val key get() = "d${date.toEpochDay()}"
    }

    /**
     * A transaction, or, with splits shown separately, one split of it: then [details] holds
     * only that split, [splitId] names it and [title] tells it from its siblings.
     */
    data class Row(
        val details: TransactionWithDetails,
        val date: LocalDate,
        val splitId: Long? = null,
        val title: String? = null,
    ) : HistoryItem {
        override val key get() = splitId?.let { "s$it" } ?: "t${details.transaction.id}"
    }
}

data class FilterOptions(
    val wallets: List<WalletWithBalance> = emptyList(),
    val categories: List<CategoryWithTags> = emptyList(),
)

class HistoryViewModel(
    private val handle: SavedStateHandle,
    private val transactions: TransactionRepository,
    wallets: WalletRepository,
    categories: CategoryRepository,
    private val deletions: DeletionManager,
    private val presets: PresetRepository,
    val time: TimeSource,
    private val preferences: PreferencesRepository,
) : ViewModel() {
    /**
     * What History was narrowed to when it was last used: the state saved with the screen after
     * process death, otherwise the filter kept in DataStore, so that it outlasts the app too.
     */
    private val startForm: FilterForm = handle.get<FilterForm>(FORM)
        ?: runBlocking { FilterForm.of(preferences.historyFilter.first()) }

    val form = handle.getStateFlow(FORM, startForm)

    init {
        viewModelScope.launch {
            // The first value is what was just read; every change after it is kept.
            form.map { it.toFilter() }.distinctUntilChanged().drop(1)
                .collect { preferences.setHistoryFilter(it) }
        }
    }

    private val firstDayOfWeek get() = WeekFields.of(Locale.getDefault()).firstDayOfWeek

    private val request = combine(
        form.map { it.toFilter() }
            .distinctUntilChanged()
            // Wait for a pause in typing before searching.
            .debounce { if (it.searchQuery.isEmpty()) 0L else SEARCH_DELAY },
        time.todayFlow(),
        preferences.historyExpanded,
    ) { filter, today, expanded -> Request(filter, today, expanded) }
        .distinctUntilChanged()
        .shareIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), replay = 1)

    /** Whether every split is listed as a row of its own. */
    val expanded = preferences.historyExpanded
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), false)

    fun setExpanded(expanded: Boolean) {
        viewModelScope.launch { preferences.setHistoryExpanded(expanded) }
    }

    val items: Flow<PagingData<HistoryItem>> = request
        .flatMapLatest { (filter, today, expanded) ->
            fun date(millis: Long) =
                Instant.ofEpochMilli(millis).atZone(today.zone).toLocalDate()

            val rows: Flow<PagingData<HistoryItem.Row>> = if (expanded) {
                transactions.pagedExpanded(filter, today, firstDayOfWeek).map { page ->
                    page.map { it.toRow(date(it.details.transaction.dateTime)) }
                }
            } else {
                transactions.paged(filter, today, firstDayOfWeek).map { page ->
                    page.map { HistoryItem.Row(it, date(it.transaction.dateTime)) }
                }
            }
            rows.map { page ->
                page.insertSeparators { before: HistoryItem.Row?, after: HistoryItem.Row? ->
                    val header: HistoryItem? =
                        if (after == null || before?.date == after.date) null
                        else HistoryItem.Header(after.date)
                    header
                }
            }
        }
        .cachedIn(viewModelScope)

    val dailyNet = request
        .flatMapLatest { (filter, today, expanded) ->
            if (expanded) {
                transactions.observeExpandedDailyNet(filter, today, firstDayOfWeek)
            } else {
                transactions.observeDailyNet(filter, today, firstDayOfWeek)
            }
        }
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** How History is shown; the calendar replaces the list. */
    val viewMode = preferences.historyViewMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), HistoryViewMode.GROUPED)

    /** Switches to the calendar, or back to the list mode that was in use before it. */
    fun toggleCalendar() {
        viewModelScope.launch {
            val back = if (expanded.value) HistoryViewMode.EXPANDED else HistoryViewMode.GROUPED
            preferences.setHistoryViewMode(
                if (viewMode.value == HistoryViewMode.CALENDAR) back else HistoryViewMode.CALENDAR,
            )
        }
    }

    /** The first day of the month the calendar shows, as an epoch day. */
    val month = handle.getStateFlow(MONTH, firstOfMonth(time.today().date).toEpochDay())

    /** The day picked in the calendar, as an epoch day; null when none is. */
    val selectedDay = handle.getStateFlow<Long?>(SELECTED_DAY, null)

    fun showMonth(delta: Int) {
        val next = LocalDate.ofEpochDay(month.value).plusMonths(delta.toLong())
        moveTo(firstOfMonth(next))
    }

    fun showToday() = moveTo(firstOfMonth(time.today().date))

    private fun moveTo(first: LocalDate) {
        if (first.toEpochDay() == month.value) return
        handle[MONTH] = first.toEpochDay()
        handle[SELECTED_DAY] = null as Long?
    }

    /** Picks a day, or, picked again, lets go of it. */
    fun selectDay(date: LocalDate) {
        val day = date.toEpochDay()
        handle[SELECTED_DAY] = if (selectedDay.value == day) null else day
    }

    /**
     * What happened on each day, under the filters of History: one entry per day with a matching
     * transaction, whether or not it is hidden from statistics. Weeks play no part here.
     */
    val calendarNets = request
        .flatMapLatest { (filter, today, _) ->
            transactions.observeExpandedDailyNet(filter, today, CALENDAR_FIRST_DAY)
        }
        .catch { emit(emptyMap()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    /** The days the date range of the filters allows; null when it is any time. */
    val calendarRange = request
        .map { (filter, today, _) ->
            filter.dateRange.selection()?.resolve(today.date, CALENDAR_FIRST_DAY)
        }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** The rows of the picked day, under the same filters apart from the date range. */
    val dayItems: Flow<PagingData<HistoryItem.Row>> = combine(request, selectedDay, ::Pair)
        .flatMapLatest { (current, day) ->
            if (day == null) return@flatMapLatest flowOf(PagingData.empty<HistoryItem.Row>())
            val date = LocalDate.ofEpochDay(day)
            val filter = current.filter.copy(dateRange = FilterDateRange.Custom(date, date))
            val rows: Flow<PagingData<HistoryItem.Row>> = if (current.expanded) {
                transactions.pagedExpanded(filter, current.today, CALENDAR_FIRST_DAY).map { page ->
                    page.map { it.toRow(date) }
                }
            } else {
                transactions.paged(filter, current.today, CALENDAR_FIRST_DAY).map { page ->
                    page.map { HistoryItem.Row(it, date) }
                }
            }
            rows
        }
        .cachedIn(viewModelScope)

    val options = combine(wallets.observeAll(), categories.observeAll()) { w, c -> FilterOptions(w, c) }
        .catch { emit(FilterOptions()) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), FilterOptions())

    /** How many transactions exist at all; null until known. */
    val total = transactions.observeCount()
        .map<Int, Int?> { it }
        .catch { emit(null) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    private val mutableMessage = MutableStateFlow<String?>(null)
    val message = mutableMessage.asStateFlow()
    private val deleting = mutableSetOf<Long>()
    private val showing = mutableSetOf<Long>()
    private val showingSplits = mutableSetOf<Long>()

    private val mutableShown = MutableStateFlow<Long?>(null)

    /** A transaction just shown in statistics again, for which undo is still to be offered. */
    val shown = mutableShown.asStateFlow()

    fun edit(change: (FilterForm) -> FilterForm) {
        handle[FORM] = change(form.value)
    }

    fun delete(id: Long) {
        if (!deleting.add(id)) return
        viewModelScope.launch {
            val result = deletions.delete(id)
            if (result is Outcome.Failure) mutableMessage.value = result.error.message
            deleting.remove(id)
        }
    }

    /** Copies the transaction, with its splits, tags and hidden flags, into a new preset. */
    fun saveAsPreset(id: Long, name: String, onResult: (error: String?) -> Unit) {
        viewModelScope.launch {
            onResult(
                when (val result = presets.saveTransactionAsPreset(id, name)) {
                    is Outcome.Success -> null
                    is Outcome.Failure -> result.error.message
                },
            )
        }
    }

    /** Shows one split in statistics again, leaving its siblings as they are. */
    fun showSplitInStatistics(id: Long, splitId: Long) {
        if (!showingSplits.add(splitId)) return
        viewModelScope.launch {
            when (val result = transactions.setSplitExcludedFromStatistics(splitId, false)) {
                is Outcome.Success -> {
                    hiddenBefore[id] = listOf(splitId)
                    mutableShown.value = id
                }
                is Outcome.Failure -> mutableMessage.value = result.error.message
            }
            showingSplits.remove(splitId)
        }
    }

    fun showInStatistics(id: Long) {
        if (!showing.add(id)) return
        viewModelScope.launch {
            // Remember which splits were hidden, so Undo hides exactly those again.
            val hiddenSplits = transactions.get(id)?.splits.orEmpty()
                .filter { it.split.excludedFromStatistics }.map { it.split.id }
            when (val result = transactions.setExcludedFromStatistics(id, false)) {
                is Outcome.Success -> {
                    hiddenBefore[id] = hiddenSplits
                    mutableShown.value = id
                }
                is Outcome.Failure -> mutableMessage.value = result.error.message
            }
            showing.remove(id)
        }
    }

    /** Undoes [showInStatistics]: the splits that were hidden are hidden again, no others. */
    suspend fun hideAgain(id: Long) {
        val splits = hiddenBefore.remove(id)
        val failure = if (splits.isNullOrEmpty()) {
            transactions.setExcludedFromStatistics(id, true)
        } else {
            splits.map { transactions.setSplitExcludedFromStatistics(it, true) }
                .firstOrNull { it is Outcome.Failure }
        }
        if (failure is Outcome.Failure) mutableMessage.value = failure.error.message
    }

    fun shownHandled() {
        mutableShown.value = null
    }

    fun messageShown() {
        mutableMessage.value = null
    }

    private val hiddenBefore = mutableMapOf<Long, List<Long>>()

    private data class Request(
        val filter: com.pesobudget.app.domain.model.TransactionFilter,
        val today: com.pesobudget.app.data.repository.Today,
        val expanded: Boolean,
    )

    private companion object {
        const val FORM = "filter"
        const val MONTH = "calendar_month"
        const val SELECTED_DAY = "calendar_day"
        const val SEARCH_DELAY = 200L
    }
}

/**
 * A row for one split, or for a transfer. A split of a transaction with several is titled by its
 * category, then the note of the transaction, so that its siblings can be told apart.
 */
private fun ExpandedRow.toRow(date: LocalDate): HistoryItem.Row {
    val id = splitId ?: return HistoryItem.Row(details, date)
    val one = details.onlySplit(id)
    val title = if (details.splits.size > 1) {
        listOfNotNull(
            one.orderedSplits().first().category.name,
            details.transaction.note?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
    } else {
        null
    }
    return HistoryItem.Row(one, date, splitId = id, title = title)
}

private fun firstOfMonth(date: LocalDate): LocalDate = date.withDayOfMonth(1)
