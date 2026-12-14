package com.pesobudget.app.ui.screens.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.data.repository.BudgetRepository
import com.pesobudget.app.data.repository.BudgetStatus
import com.pesobudget.app.data.repository.CustomTotalRepository
import com.pesobudget.app.data.repository.PreferencesRepository
import com.pesobudget.app.data.repository.TransactionRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.money.BalanceSummary
import com.pesobudget.app.domain.usecase.SafeToSpend
import com.pesobudget.app.ui.components.Loader
import com.pesobudget.app.ui.screens.settings.totals.CustomTotalItem
import com.pesobudget.app.ui.screens.settings.totals.customTotalItems
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class DashboardUiState(
    /** Whether the dashboard leaves out everything but what is to hand. */
    val compact: Boolean,
    /** The wallets that are not archived, in the order of the wallet list. */
    val wallets: List<WalletWithBalance>,
    val balances: BalanceSummary,
    val safeToSpend: Long,
    val activeBudgets: List<BudgetStatus>,
    val hasAnyBudget: Boolean,
    val recent: List<TransactionWithDetails>,
    /** The custom totals that are switched on, in their saved order. */
    val customTotals: List<CustomTotalItem> = emptyList(),
) {
    /** False when there is no wallet that is not archived. */
    val hasWallets: Boolean get() = wallets.isNotEmpty()
}

class DashboardViewModel(
    wallets: WalletRepository,
    budgets: BudgetRepository,
    transactions: TransactionRepository,
    private val preferences: PreferencesRepository,
    customTotals: CustomTotalRepository,
) : ViewModel() {
    private val loader = Loader(viewModelScope) {
        combine(
            wallets.observeAll(),
            budgets.observeStatuses(),
            transactions.observeRecent(RECENT),
            preferences.dashboardCompact,
            customTotals.observeAll(),
        ) { walletList, statuses, recent, compact, totals ->
            val balances = walletList.summary()
            val active = statuses.filter { it.budget.isActive }
            DashboardUiState(
                compact = compact,
                wallets = walletList.filterNot { it.wallet.isArchived },
                balances = balances,
                safeToSpend = SafeToSpend.calculate(
                    balances.available,
                    active.map { it.progress },
                ),
                activeBudgets = active,
                hasAnyBudget = statuses.isNotEmpty(),
                recent = recent,
                customTotals = customTotalItems(totals, walletList).filter { it.isVisible },
            )
        }
    }
    val state = loader.state

    fun retry() = loader.retry()

    fun setCompact(compact: Boolean) {
        viewModelScope.launch { preferences.setDashboardCompact(compact) }
    }

    private companion object {
        const val RECENT = 5
    }
}
