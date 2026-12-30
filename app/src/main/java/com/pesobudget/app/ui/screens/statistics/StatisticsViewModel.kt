package com.pesobudget.app.ui.screens.statistics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.data.repository.BudgetRepository
import com.pesobudget.app.data.repository.BudgetStatus
import com.pesobudget.app.data.repository.Statistics
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.data.repository.TimeSource
import com.pesobudget.app.data.repository.Today
import com.pesobudget.app.data.repository.TransactionRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.FilterDateRange
import com.pesobudget.app.domain.model.STATS_DEFAULT_RANGE
import com.pesobudget.app.domain.model.StatsTypeFilter
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.money.BalanceSummary
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.period.StatsWindow
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import com.pesobudget.app.domain.usecase.BudgetHealth
import com.pesobudget.app.domain.usecase.NetWorthTrend
import com.pesobudget.app.domain.usecase.StatsMath
import com.pesobudget.app.domain.period.PeriodLabels
import com.pesobudget.app.data.repository.PreferencesRepository
import java.time.DayOfWeek
import kotlinx.coroutines.flow.first
import com.pesobudget.app.ui.components.Loader
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.YearMonth
import java.util.Locale

data class StatsFilter(
    val preset: RangePreset = RangePreset.THIS_MONTH,
    /** Epoch days, both inclusive; used by the custom range only. */
    val customStart: Long? = null,
    val customEnd: Long? = null,
    /** Null means every wallet; the same as [TransactionFilter.walletId]. */
    val walletId: Long? = null,
) {
    fun selection() = RangeSelection(
        preset,
        customStart?.let(LocalDate::ofEpochDay),
        customEnd?.let(LocalDate::ofEpochDay),
    )
}

/** The anchor transaction, as the chip names it. */
data class AnchorInfo(val id: Long, val dateTime: Long, val label: String)

data class StatisticsUiState(
    val filter: StatsFilter,
    val range: DateRange,
    val statistics: Statistics,
    /** Every wallet, archived included. */
    val wallets: List<WalletWithBalance>,
    /** The transactions with a split hidden from [statistics] in this range and wallet, newest first. */
    val hidden: List<TransactionWithDetails> = emptyList(),
    /**
     * Every budget with its progress in its own current period, which is not [range]. Budgets
     * count every expense, hidden or not, as everywhere else.
     */
    val budgets: List<BudgetStatus> = emptyList(),
    /** What [Statistics.previousTotals] covers: the window the comparison card is about. */
    val previousRange: DateRange = StatsMath.previousRange(range),
    /** The period in words, as of when it was resolved. */
    val periodLabel: String = "",
    /** The date the period was resolved on. */
    val today: LocalDate = range.start,
    /** Everything Statistics is narrowed to besides the period; only ids that still exist. */
    val statFilter: TransactionFilter = TransactionFilter(dateRange = STATS_DEFAULT_RANGE).withWallet(filter.walletId),
    /** Every category with its tags, for choosing what to filter by. */
    val categories: List<CategoryWithTags> = emptyList(),
    /** The transaction that starts the period, when one is chosen and still exists. */
    val anchor: AnchorInfo? = null,
    /** Net worth over [range]; every wallet, and no filter but the range applies. */
    val netWorth: NetWorthTrend = NetWorthTrend.EMPTY,
) {
    /**
     * Anything but the default period and no filter is narrowing what is shown: the Filtered
     * total card is shown and Clear filters is offered while this is true.
     */
    val hasActiveFilter: Boolean = statFilter.isActiveAgainst(STATS_DEFAULT_RANGE)

    /** Visible income and expense splits that pass every filter in the range. */
    val filteredSplitCount: Int = statistics.incomeSummary.count + statistics.expenseSummary.count

    /** The active budgets by state; null when there are none, and then nothing is shown. */
    val budgetHealth: BudgetHealth? = budgets.filter { it.budget.isActive }
        .takeIf { it.isNotEmpty() }
        ?.let { BudgetHealth.of(it.map { status -> status.progress }) }

    val selectedWallet: WalletWithBalance? = wallets.find { it.wallet.id == filter.walletId }

    /** Archived wallets are hidden, unless one was archived while it was the filter. */
    val walletChoices: List<WalletWithBalance> = wallets.filter {
        !it.wallet.isArchived || it.wallet.id == filter.walletId
    }

    /** Current balances to compare; archived wallets are left out, and no filter narrows them. */
    val comparison: List<WalletWithBalance> = wallets.filter { !it.wallet.isArchived }

    /** Today's totals over the compared wallets; the date range does not change them. */
    val balances: BalanceSummary = comparison.summary()
}

class StatisticsViewModel(
    private val stats: StatsRepository,
    private val wallets: WalletRepository,
    private val transactions: TransactionRepository,
    private val time: TimeSource,
    private val budgets: BudgetRepository,
    private val preferences: PreferencesRepository,
    private val categories: CategoryRepository,
) : ViewModel() {
    /** The saved filter with the transaction its anchor names, when it has one. */
    private class Saved(val filter: TransactionFilter, val anchor: TransactionWithDetails?)

    private val saved = preferences.statsFilter.flatMapLatest { filter ->
        val id = filter.dateAnchorTransactionId
        if (id == null) {
            flowOf(Saved(filter, null))
        } else {
            transactions.observeDetails(id).map { Saved(filter, it) }
        }
    }.onEach { saved ->
        // The anchor transaction is gone: forget it, quietly, for good.
        val id = saved.filter.dateAnchorTransactionId
        if (id != null && saved.anchor == null) {
            editFilter { if (it.dateAnchorTransactionId == id) it.withAnchor(null) else it }
        }
    }

    /**
     * The period and the filters live in DataStore, so they outlast the app. Wallets, categories
     * and tags that have been deleted since are dropped from the filter before it is used, and
     * so is an anchor transaction that no longer exists.
     */
    private val statFilter = combine(
        saved, wallets.observeAll(), categories.observeAll(),
    ) { saved, walletList, categoryList ->
        val kept = saved.filter.keeping(
            walletIds = walletList.map { it.wallet.id }.toSet(),
            categories = categoryList.map { it.category.id }.toSet(),
            tags = categoryList.flatMap { it.tags }.map { it.id }.toSet(),
        )
        val anchor = saved.anchor?.let { AnchorInfo(it.transaction.id, it.transaction.dateTime, anchorLabel(it)) }
        Narrowed(if (anchor == null) kept.withAnchor(null) else kept, anchor)
    }.distinctUntilChanged()

    private class Narrowed(val filter: TransactionFilter, val anchor: AnchorInfo?) {
        override fun equals(other: Any?) =
            other is Narrowed && other.filter == filter && other.anchor == anchor

        override fun hashCode() = 31 * filter.hashCode() + (anchor?.hashCode() ?: 0)
    }

    private val filter = statFilter.map { narrowed ->
        val selection = narrowed.filter.dateRange.selection() ?: RangeSelection.DEFAULT
        StatsFilter(
            selection.preset,
            selection.customStart?.toEpochDay(),
            selection.customEnd?.toEpochDay(),
            narrowed.filter.walletId,
        ) to narrowed
    }

    private val anchorFormat: DateTimeFormatter =
        DateTimeFormatter.ofLocalizedDateTime(FormatStyle.MEDIUM, FormatStyle.SHORT)
            .withLocale(Locale.getDefault())

    private val loader = Loader(viewModelScope) {
        combine(filter, time.todayFlow()) { f, today -> f to today }
            .flatMapLatest { (pair, today) ->
                val (current, narrowed) = pair
                // From an anchor "now" is the end, so it keeps moving; a picked period is fixed.
                val clock = if (narrowed.anchor != null) time.nowFlow() else flowOf(time.nowMillis())
                clock.flatMapLatest { now -> load(current, narrowed, today, now) }
            }
    }

    private fun load(
        current: StatsFilter,
        narrowed: Narrowed,
        today: Today,
        now: Long,
    ): Flow<StatisticsUiState> {
        val selection = current.selection()
        val anchor = narrowed.anchor
        val window = if (anchor != null) {
            val pinnedEnd = (narrowed.filter.dateRange as? FilterDateRange.Anchor)?.pinnedEnd
            StatsWindow.anchored(anchor.dateTime, pinnedEnd ?: now, today.zone)
        } else {
            StatsWindow.ofDays(
                selection.resolve(today.date, WEEK_STARTS_ON),
                selection.previousRange(today.date, WEEK_STARTS_ON),
                today.zone,
            )
        }
        val label = if (anchor != null) {
            "From ${anchorFormat.format(Instant.ofEpochMilli(anchor.dateTime).atZone(today.zone))} until now"
        } else {
            PeriodLabels.resolved(selection, today.date, WEEK_STARTS_ON, Locale.getDefault())
        }
        return combine(
            stats.observe(window, today.zone, narrowed.filter),
            wallets.observeAll(),
            stats.hidden(window, narrowed.filter),
            combine(
                budgets.observeStatuses(),
                categories.observeAll(),
                stats.observeNetWorth(window.range, today.zone, now),
            ) { budgetList, categoryList, netWorth -> Triple(budgetList, categoryList, netWorth) },
        ) { statistics, walletList, hidden, extras ->
            val (budgetList, categoryList, netWorth) = extras
            StatisticsUiState(
                filter = current,
                range = window.range,
                statistics = statistics,
                wallets = walletList,
                hidden = hidden,
                budgets = budgetList,
                previousRange = window.previousRange,
                statFilter = narrowed.filter,
                categories = categoryList,
                periodLabel = label,
                today = today.date,
                anchor = anchor,
                netWorth = netWorth,
            )
        }
    }

    private fun anchorLabel(details: TransactionWithDetails): String =
        details.transaction.note.orEmpty().trim().ifEmpty {
            details.orderedSplits().firstOrNull()?.category?.name ?: "Transfer"
        }

    val state = loader.state

    private val mutableMessage = MutableStateFlow<String?>(null)
    val message = mutableMessage.asStateFlow()

    fun retry() = loader.retry()

    /** Shows one hidden split in statistics again, and no other split. */
    fun showSplitInStatistics(splitId: Long) {
        viewModelScope.launch {
            val result = transactions.setSplitExcludedFromStatistics(splitId, false)
            if (result is Outcome.Failure) mutableMessage.value = result.error.message
        }
    }

    fun messageShown() {
        mutableMessage.value = null
    }

    /** Picks a relative preset, or [RangePreset.CUSTOM] with the dates it already has. */
    fun setPreset(preset: RangePreset) {
        viewModelScope.launch {
            val current = preferences.statsRange.first()
            val today = time.today().date
            preferences.setStatsRange(
                if (preset == RangePreset.CUSTOM) {
                    RangeSelection(
                        preset,
                        current.customStart.takeIf { current.preset == preset } ?: today.withDayOfMonth(1),
                        current.customEnd.takeIf { current.preset == preset } ?: today,
                    )
                } else {
                    RangeSelection(preset)
                },
            )
        }
    }

    fun setMonth(month: YearMonth) {
        viewModelScope.launch {
            preferences.setStatsRange(RangeSelection(RangePreset.MONTH_PICKER, month.atDay(1)))
        }
    }

    fun setYear(year: Int) {
        viewModelScope.launch {
            preferences.setStatsRange(RangeSelection(RangePreset.YEAR_PICKER, LocalDate.of(year, 1, 1)))
        }
    }

    fun setCustomStart(date: LocalDate) = editCustom { it.copy(customStart = date) }

    fun setCustomEnd(date: LocalDate) = editCustom { it.copy(customEnd = date) }

    private fun editCustom(change: (RangeSelection) -> RangeSelection) {
        viewModelScope.launch {
            val current = preferences.statsRange.first()
            if (current.preset == RangePreset.CUSTOM) preferences.setStatsRange(change(current))
        }
    }

    fun setWallet(id: Long?) = editFilter { it.withWallet(id) }

    fun setCategories(ids: Set<Long>) = editFilter { it.copy(categoryIds = ids) }

    fun setTags(ids: Set<Long>) = editFilter { it.copy(tagIds = ids) }

    fun setType(type: StatsTypeFilter) = editFilter { it.withType(type) }

    /** Search text; History's search, applied to every split. Blank takes the search off. */
    fun setSearch(text: String) = editFilter { it.copy(searchQuery = text) }

    /** Smallest and largest split amount in centavos, either may be null. */
    fun setAmountRange(min: Long?, max: Long?) =
        editFilter { it.copy(amountMin = min, amountMax = max) }

    /** Starts the period at this transaction; null goes back to the period picker. */
    fun setAnchor(transactionId: Long?) =
        editFilter { it.withAnchor(transactionId) }

    private val pickerQuery = MutableStateFlow<String?>(null)

    /** Transactions to choose an anchor from, newest first, for what was last asked of [searchPicker]. */
    @OptIn(ExperimentalCoroutinesApi::class)
    val pickerRows: StateFlow<List<TransactionWithDetails>> = pickerQuery
        .filterNotNull()
        .mapLatest { text ->
            // Typing waits a moment; opening the list does not.
            if (text.isNotEmpty()) delay(PICKER_DELAY_MILLIS)
            transactions.findForPicker(text, time.today(), WEEK_STARTS_ON)
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(STOP_TIMEOUT_MILLIS), emptyList())

    fun searchPicker(text: String) {
        pickerQuery.value = text
    }

    /** Takes every filter and the anchor off, and the period goes back to its default. */
    fun clearFilters() {
        viewModelScope.launch {
            preferences.setStatsFilter(TransactionFilter(dateRange = STATS_DEFAULT_RANGE))
        }
    }

    /** Changes the filter Statistics is narrowed to, and keeps the result. */
    fun edit(change: (TransactionFilter) -> TransactionFilter) = editFilter(change)

    private fun editFilter(change: (TransactionFilter) -> TransactionFilter) {
        viewModelScope.launch {
            preferences.setStatsFilter(change(preferences.statsFilter.first()))
        }
    }

    private companion object {
        const val PICKER_DELAY_MILLIS = 300L
        const val STOP_TIMEOUT_MILLIS = 5_000L
        /** Weeks run Monday to Sunday here, whatever the device's locale. */
        val WEEK_STARTS_ON = DayOfWeek.MONDAY
    }
}
