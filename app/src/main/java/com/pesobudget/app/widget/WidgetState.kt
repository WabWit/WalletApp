package com.pesobudget.app.widget

import com.pesobudget.app.data.repository.BudgetRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.usecase.SafeToSpend
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeoutOrNull

/** What the home-screen widget has to say. */
sealed interface WidgetState {
    /** There is no wallet that is not archived; the app has onboarding or a wallet to add. */
    data object NoWallets : WidgetState

    /** The figures could not be read in time. */
    data object Unavailable : WidgetState

    /** The two figures of the dashboard, in centavos. */
    data class Figures(val available: Long, val safeToSpend: Long) : WidgetState
}

/** Works the widget's figures out with the very calls the dashboard makes. */
object WidgetFigures {
    /**
     * Available is the summary of the wallets, as on the dashboard; safe to spend is that less
     * what active budgets still reserve ([SafeToSpend]).
     */
    suspend fun load(wallets: WalletRepository, budgets: BudgetRepository): WidgetState {
        val walletList = wallets.observeAll().first()
        if (walletList.none { !it.wallet.isArchived }) return WidgetState.NoWallets
        val balances = walletList.summary()
        val active = budgets.observeStatuses().first().filter { it.budget.isActive }
        return WidgetState.Figures(
            available = balances.available,
            safeToSpend = SafeToSpend.calculate(balances.available, active.map { it.progress }),
        )
    }

    /** [load], or [WidgetState.Unavailable] when it fails or takes longer than [timeoutMillis]. */
    suspend fun loadWithin(
        wallets: WalletRepository,
        budgets: BudgetRepository,
        timeoutMillis: Long,
    ): WidgetState = try {
        withTimeoutOrNull(timeoutMillis) { load(wallets, budgets) } ?: WidgetState.Unavailable
    } catch (e: Exception) {
        WidgetState.Unavailable
    }
}
