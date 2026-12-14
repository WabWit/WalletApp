package com.pesobudget.app.ui.screens.settings.totals

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.CustomTotalRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.ui.components.Loader
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

data class CustomTotalsUiState(val items: List<CustomTotalItem>)

class CustomTotalsViewModel(
    private val totals: CustomTotalRepository,
    wallets: WalletRepository,
) : ViewModel() {
    private val loader = Loader(viewModelScope) {
        combine(totals.observeAll(), wallets.observeAll()) { all, walletList ->
            CustomTotalsUiState(customTotalItems(all, walletList))
        }
    }
    val state = loader.state

    fun retry() = loader.retry()

    fun setVisible(id: Long, visible: Boolean) {
        viewModelScope.launch { totals.setVisible(id, visible) }
    }

    /** Saves the order the totals are now shown in. */
    fun reorder(orderedIds: List<Long>) {
        viewModelScope.launch { totals.reorder(orderedIds) }
    }

    fun delete(id: Long) {
        viewModelScope.launch { totals.delete(id) }
    }
}
