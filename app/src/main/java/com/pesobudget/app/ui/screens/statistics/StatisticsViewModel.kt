package com.pesobudget.app.ui.screens.statistics

import android.os.Parcelable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.entity.TransactionWithDetails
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
import com.pesobudget.app.domain.money.BalanceSummary
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import com.pesobudget.app.domain.usecase.BudgetHealth
import com.pesobudget.app.ui.components.Loader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import java.time.LocalDate
import java.time.temporal.WeekFields
import java.util.Locale

@Parcelize
data class StatsFilter(
    val preset: RangePreset = RangePreset.THIS_MONTH,
    /** Epoch days, both inclusive; used by the custom range only. */
    val customStart: Long? = null,
    val customEnd: Long? = null,
    /** Null means every wallet. */
    val walletId: Long? = null,
) : Parcelable {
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
) {
    /** The active budgets by state; null when there are none, and then nothing is shown. */
    val budgetHealth: BudgetHealth? = budgets.filter { it.budget.isActive }
        .takeIf { it.isNotEmpty() }
        ?.let { BudgetHealth.of(it.map { status -> status.progress }) }

    val selectedWallet: WalletWithBalance? = wallets.find { it.wallet.id == filter.walletId }

    /** Archived wallets are hidden, unless one was archived while it was the filter. */
    val walletChoices: List<WalletWithBalance> = wallets.filter {
        !it.wallet.isArchived || it.wallet.id == filter.walletId
    }

    /** Current balances to compare; archived wallets are left out. */
    val comparison: List<WalletWithBalance> = wallets.filter {
        !it.wallet.isArchived && (filter.walletId == null || it.wallet.id == filter.walletId)
    }

    /** Today's totals over the compared wallets; the date range does not change them. */
    val balances: BalanceSummary = comparison.summary()
}

class StatisticsViewModel(
    private val handle: SavedStateHandle,
    private val stats: StatsRepository,
    private val wallets: WalletRepository,
    private val transactions: TransactionRepository,
    private val time: TimeSource,
    private val budgets: BudgetRepository,
) : ViewModel() {
    private val filter = handle.getStateFlow(FILTER, StatsFilter())

    private val loader = Loader(viewModelScope) {
        combine(filter, time.todayFlow()) { f, today -> f to today }
            .flatMapLatest { (current, today) ->
                val firstDay = WeekFields.of(Locale.getDefault()).firstDayOfWeek
                val range = current.selection().resolve(today.date, firstDay)
                combine(
                    stats.observe(range, today.zone, current.walletId),
                    wallets.observeAll(),
                    stats.hidden(range, today.zone, current.walletId),
                    budgets.observeStatuses(),
                ) { statistics, walletList, hidden, budgetList ->
                    StatisticsUiState(current, range, statistics, walletList, hidden, budgetList)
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

    fun setPreset(preset: RangePreset) {
        val current = filter.value
        val today = time.today().date
        handle[FILTER] = if (preset == RangePreset.CUSTOM) {
            current.copy(
                preset = preset,
                customStart = current.customStart ?: today.withDayOfMonth(1).toEpochDay(),
                customEnd = current.customEnd ?: today.toEpochDay(),
            )
        } else {
            current.copy(preset = preset, customStart = null, customEnd = null)
        }
    }

    fun setCustomStart(date: LocalDate) {
        handle[FILTER] = filter.value.copy(customStart = date.toEpochDay())
    }

    fun setCustomEnd(date: LocalDate) {
        handle[FILTER] = filter.value.copy(customEnd = date.toEpochDay())
    }

    fun setWallet(id: Long?) {
        handle[FILTER] = filter.value.copy(walletId = id)
    }

    private companion object {
        const val FILTER = "stats_filter"
    }
}
