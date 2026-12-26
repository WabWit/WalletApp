package com.pesobudget.app.ui.screens.statistics

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.data.repository.BudgetRepository
import com.pesobudget.app.data.repository.BudgetStatus
import com.pesobudget.app.data.repository.Statistics
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.data.repository.TimeSource
import com.pesobudget.app.data.repository.TransactionRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.StatisticsFilter
import com.pesobudget.app.domain.model.StatsTypeFilter
import com.pesobudget.app.domain.money.BalanceSummary
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import com.pesobudget.app.domain.usecase.BudgetHealth
import com.pesobudget.app.domain.usecase.StatsMath
import com.pesobudget.app.domain.period.PeriodLabels
import com.pesobudget.app.data.repository.PreferencesRepository
import java.time.DayOfWeek
import kotlinx.coroutines.flow.first
import com.pesobudget.app.ui.components.Loader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

data class StatsFilter(
    val preset: RangePreset = RangePreset.THIS_MONTH,
    /** Epoch days, both inclusive; used by the custom range only. */
    val customStart: Long? = null,
    val customEnd: Long? = null,
    /** Null means every wallet; the same as [StatisticsFilter.walletId]. */
    val walletId: Long? = null,
) {
    fun selection() = RangeSelection(
        preset,
        customStart?.let(LocalDate::ofEpochDay),
        customEnd?.let(LocalDate::ofEpochDay),
    )
}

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
    val statFilter: StatisticsFilter = StatisticsFilter(walletId = filter.walletId),
    /** Every category with its tags, for choosing what to filter by. */
    val categories: List<CategoryWithTags> = emptyList(),
) {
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
    /**
     * The period and the filters live in DataStore, so they outlast the app. Wallets, categories
     * and tags that have been deleted since are dropped from the filter before it is used.
     */
    private val statFilter = combine(
        preferences.statsFilter, wallets.observeAll(), categories.observeAll(),
    ) { saved, walletList, categoryList ->
        saved.keeping(
            walletIds = walletList.map { it.wallet.id }.toSet(),
            categories = categoryList.map { it.category.id }.toSet(),
            tags = categoryList.flatMap { it.tags }.map { it.id }.toSet(),
        )
    }.distinctUntilChanged()

    private val filter = combine(preferences.statsRange, statFilter) { selection, narrowed ->
        StatsFilter(
            selection.preset,
            selection.customStart?.toEpochDay(),
            selection.customEnd?.toEpochDay(),
            narrowed.walletId,
        ) to narrowed
    }

    private val loader = Loader(viewModelScope) {
        combine(filter, time.todayFlow()) { f, today -> f to today }
            .flatMapLatest { (pair, today) ->
                val (current, narrowed) = pair
                val selection = current.selection()
                val range = selection.resolve(today.date, WEEK_STARTS_ON)
                val previous = selection.previousRange(today.date, WEEK_STARTS_ON)
                val label = PeriodLabels.resolved(selection, today.date, WEEK_STARTS_ON, Locale.getDefault())
                combine(
                    stats.observe(range, today.zone, narrowed, previous),
                    wallets.observeAll(),
                    stats.hidden(range, today.zone, narrowed),
                    budgets.observeStatuses(),
                    this@StatisticsViewModel.categories.observeAll(),
                ) { statistics, walletList, hidden, budgetList, categoryList ->
                    StatisticsUiState(
                        filter = current,
                        range = range,
                        statistics = statistics,
                        wallets = walletList,
                        hidden = hidden,
                        budgets = budgetList,
                        previousRange = previous,
                        statFilter = narrowed,
                        categories = categoryList,
                        periodLabel = label,
                        today = today.date,
                    )
                }
            }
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

    fun setWallet(id: Long?) = editFilter { it.copy(walletId = id) }

    fun setCategories(ids: Set<Long>) = editFilter { it.copy(categoryIds = ids) }

    fun setTags(ids: Set<Long>) = editFilter { it.copy(tagIds = ids) }

    fun setType(type: StatsTypeFilter) = editFilter { it.copy(type = type) }

    /** Takes every wallet, category, tag and type filter off; the period stays. */
    fun clearFilters() = editFilter { StatisticsFilter.NONE }

    private fun editFilter(change: (StatisticsFilter) -> StatisticsFilter) {
        viewModelScope.launch {
            preferences.setStatsFilter(change(preferences.statsFilter.first()))
        }
    }

    private companion object {
        /** Weeks run Monday to Sunday here, whatever the device's locale. */
        val WEEK_STARTS_ON = DayOfWeek.MONDAY
    }
}
