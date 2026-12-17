package com.pesobudget.app.ui.screens.presets

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.data.repository.PresetRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.ui.components.Loader
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

data class PresetsUiState(val items: List<PresetItem>)

class PresetsViewModel(
    private val presets: PresetRepository,
    wallets: WalletRepository,
    categories: CategoryRepository,
) : ViewModel() {
    private val loader = Loader(viewModelScope) {
        presetItemsFlow(presets, wallets, categories).map { PresetsUiState(it) }
    }
    val state = loader.state

    fun retry() = loader.retry()

    /** Saves the order the presets are now shown in. */
    fun reorder(orderedIds: List<Long>) {
        viewModelScope.launch { presets.reorderPresets(orderedIds) }
    }

    fun delete(id: Long) {
        viewModelScope.launch { presets.deletePreset(id) }
    }
}
