package com.pesobudget.app.ui.screens.statistics

import android.os.Parcelable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.Statistics
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.data.repository.TimeSource
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.money.BalanceSummary
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import com.pesobudget.app.ui.components.Loader
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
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
) {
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
    private val time: TimeSource,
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
                ) { statistics, walletList ->
                    StatisticsUiState(current, range, statistics, walletList)
                }
            }
    }
    val state = loader.state

    fun retry() = loader.retry()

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
