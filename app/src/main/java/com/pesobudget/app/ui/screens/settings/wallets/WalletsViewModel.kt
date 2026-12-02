package com.pesobudget.app.ui.screens.settings.wallets

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.BalanceSummary
import com.pesobudget.app.ui.components.Loader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class WalletsUiState(
    val wallets: List<WalletWithBalance>,
    val summary: BalanceSummary,
    val showArchived: Boolean,
    val archivedCount: Int,
    val blocked: ArchiveBlocked?,
    /** Why an archive was refused for a reason other than the balance. */
    val notice: String?,
)

class WalletsViewModel(
    private val handle: SavedStateHandle,
    private val repository: WalletRepository,
) : ViewModel() {
    private val blocked = MutableStateFlow<ArchiveBlocked?>(null)
    private val notice = MutableStateFlow<String?>(null)

    private val loader = Loader(viewModelScope) {
        combine(
            repository.observeAll(),
            handle.getStateFlow(SHOW_ARCHIVED, false),
            blocked,
            notice,
        ) { all, showArchived, blocked, notice ->
            WalletsUiState(
                wallets = all.filter { showArchived || !it.wallet.isArchived },
                summary = all.summary(),
                showArchived = showArchived,
                archivedCount = all.count { it.wallet.isArchived },
                blocked = blocked,
                notice = notice,
            )
        }
    }
    val state = loader.state

    fun retry() = loader.retry()

    fun setShowArchived(show: Boolean) {
        handle[SHOW_ARCHIVED] = show
    }

    fun archive(id: Long) {
        viewModelScope.launch {
            val result = repository.archive(id)
            val error = (result as? Outcome.Failure)?.error
            if (error is AppError.BalanceNotZero) {
                val all = repository.getAll()
                val wallet = all.first { it.wallet.id == id }
                blocked.value = ArchiveBlocked(
                    walletId = id,
                    name = wallet.wallet.name,
                    balance = error.balance,
                    isDebt = wallet.wallet.type == WalletType.DEBT,
                    hasOtherWallet = all.any { it.wallet.id != id && !it.wallet.isArchived },
                )
            } else if (error is AppError.WalletHasBuckets) {
                notice.value = error.message
            }
        }
    }

    fun dismissNotice() {
        notice.value = null
    }

    fun dismissBlocked() {
        blocked.value = null
    }

    fun unarchive(id: Long) {
        viewModelScope.launch { repository.unarchive(id) }
    }

    /** Swaps a wallet with the neighbouring visible one. */
    fun move(id: Long, up: Boolean) {
        viewModelScope.launch {
            val showArchived = handle.get<Boolean>(SHOW_ARCHIVED) ?: false
            val all = repository.getAll()
            val ids = all.map { it.wallet.id }.toMutableList()
            val visible = all.filter { showArchived || !it.wallet.isArchived }.map { it.wallet.id }
            val other = visible.getOrNull(visible.indexOf(id) + if (up) -1 else 1) ?: return@launch
            val a = ids.indexOf(id)
            val b = ids.indexOf(other)
            ids[a] = other
            ids[b] = id
            repository.reorder(ids)
        }
    }

    private companion object {
        const val SHOW_ARCHIVED = "show_archived"
    }
}
