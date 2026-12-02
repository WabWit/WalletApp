package com.pesobudget.app.ui.screens.dashboard

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.data.repository.BudgetRepository
import com.pesobudget.app.data.repository.BudgetStatus
import com.pesobudget.app.data.repository.TransactionRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.money.BalanceSummary
import com.pesobudget.app.domain.usecase.SafeToSpend
import com.pesobudget.app.ui.components.Loader
import kotlinx.coroutines.flow.combine

data class DashboardUiState(
    /** False when there is no wallet that is not archived. */
    val hasWallets: Boolean,
    val balances: BalanceSummary,
    val safeToSpend: Long,
    val activeBudgets: List<BudgetStatus>,
    val hasAnyBudget: Boolean,
    val recent: List<TransactionWithDetails>,
    /** Wallets, not archived, whose savings buckets are no longer covered by the balance. */
    val overspent: List<WalletWithBalance> = emptyList(),
)

class DashboardViewModel(
    wallets: WalletRepository,
    budgets: BudgetRepository,
    transactions: TransactionRepository,
) : ViewModel() {
    private val loader = Loader(viewModelScope) {
        combine(
            wallets.observeAll(),
            budgets.observeStatuses(),
            transactions.observeRecent(RECENT),
        ) { walletList, statuses, recent ->
            val balances = walletList.summary()
            val active = statuses.filter { it.budget.isActive }
            DashboardUiState(
                hasWallets = walletList.any { !it.wallet.isArchived },
                balances = balances,
                safeToSpend = SafeToSpend.calculate(
                    balances.available,
                    active.map { it.progress },
                ),
                activeBudgets = active,
                hasAnyBudget = statuses.isNotEmpty(),
                recent = recent,
                overspent = walletList.filter { !it.wallet.isArchived && it.overdrawn > 0 },
            )
        }
    }
    val state = loader.state

    fun retry() = loader.retry()

    private companion object {
        const val RECENT = 5
    }
}
