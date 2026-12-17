package com.pesobudget.app.ui.screens.presets

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.data.repository.PresetInput
import com.pesobudget.app.data.repository.PresetRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.usecase.PresetRules
import com.pesobudget.app.ui.components.Loader
import com.pesobudget.app.ui.screens.addedit.AddEditFlags
import com.pesobudget.app.ui.screens.addedit.AddEditUiState
import com.pesobudget.app.ui.screens.addedit.TransactionForm
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** What the preset editor shows: the transaction fields, plus the name. */
data class PresetEditState(
    val ui: AddEditUiState,
    val name: String,
    val nameError: String?,
)

class PresetEditViewModel(
    private val handle: SavedStateHandle,
    private val presets: PresetRepository,
    private val wallets: WalletRepository,
    private val categories: CategoryRepository,
) : ViewModel() {
    private val id: Long = handle["id"] ?: -1L
    private val form = handle.getStateFlow<TransactionForm?>(FORM, null)
    private val name = handle.getStateFlow(NAME, "")
    private val flags = MutableStateFlow(AddEditFlags())
    private val ready = MutableStateFlow(false)

    private val loader = Loader(viewModelScope) {
        combine(
            combine(form.filterNotNull(), name, ready) { f, n, _ -> f to n },
            wallets.observeAll(),
            categories.observeAll(),
            flags,
        ) { (form, name), walletList, categoryList, flagState ->
            val ui = AddEditUiState(form, id > 0, walletList, categoryList, null, flagState)
            val nameError = PresetRules.nameError(PresetRules.normalize(name))
                .takeIf { flagState.showErrors }
            PresetEditState(ui, name, nameError)
        }
    }
    val state = loader.state

    init {
        viewModelScope.launch { initialise() }
    }

    fun retry() = loader.retry()

    private suspend fun initialise() {
        if (form.value == null) {
            if (id > 0) {
                val preset = presets.get(id)
                if (preset == null) {
                    flags.update { it.copy(done = true) }
                    return
                }
                // Archived wallets and categories stay, so that the preset can be corrected.
                val prefill = presetPrefill(
                    preset = preset,
                    wallets = wallets.getAll().map { it.wallet },
                    categories = categories.observeAll().first().map { it.category },
                    dateTime = 0,
                    blankArchived = false,
                )
                handle[NAME] = preset.preset.name
                handle[FORM] = prefill.form
            } else {
                val wallet = wallets.getAll()
                    .firstOrNull { !it.wallet.isArchived && it.wallet.type != WalletType.DEBT }
                handle[FORM] = TransactionForm(
                    type = TransactionType.EXPENSE,
                    dateTime = 0,
                    walletId = wallet?.wallet?.id,
                )
            }
        }
        ready.value = true
    }

    fun edit(change: (TransactionForm) -> TransactionForm) {
        val current = form.value ?: return
        handle[FORM] = change(current)
        flags.update { it.copy(error = null) }
    }

    fun setName(value: String) {
        handle[NAME] = value
        flags.update { it.copy(error = null) }
    }

    fun save() {
        val current = form.value ?: return
        if (flags.value.saving) return
        val draft = current.toDraft()
        flags.update { it.copy(saving = true, showErrors = true, error = null) }
        viewModelScope.launch {
            val input = PresetInput(
                name = name.value,
                type = draft.type,
                walletId = draft.walletId,
                toWalletId = draft.toWalletId,
                amount = draft.amount,
                feeAmount = draft.fee,
                feePayer = draft.feePayer,
                note = draft.note?.takeIf { it.isNotBlank() },
                splits = draft.splits,
            )
            val result = if (id > 0) {
                presets.updatePreset(id, input)
            } else {
                when (val created = presets.createPreset(input)) {
                    is Outcome.Success -> Outcome.Success(Unit)
                    is Outcome.Failure -> created
                }
            }
            flags.update {
                when (result) {
                    is Outcome.Success -> it.copy(done = true)
                    is Outcome.Failure -> it.copy(saving = false, error = result.error.message)
                }
            }
        }
    }

    private companion object {
        const val FORM = "form"
        const val NAME = "name"
    }
}
