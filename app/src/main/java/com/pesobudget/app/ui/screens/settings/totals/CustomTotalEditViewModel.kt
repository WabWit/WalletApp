package com.pesobudget.app.ui.screens.settings.totals

import android.os.Parcelable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.CustomTotalInput
import com.pesobudget.app.data.repository.CustomTotalRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.domain.model.CustomTotalMode
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.CustomTotalRule
import com.pesobudget.app.domain.usecase.CustomTotalRules
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize

/** What the person has chosen so far. Both selections are kept when the mode is switched. */
@Parcelize
data class CustomTotalForm(
    val name: String = "",
    val mode: CustomTotalMode = CustomTotalMode.BY_TYPE,
    val types: Set<WalletType> = emptySet(),
    val walletIds: Set<Long> = emptySet(),
    val isVisible: Boolean = true,
) : Parcelable

data class CustomTotalEditUiState(
    val loading: Boolean = true,
    val isEditing: Boolean = false,
    val form: CustomTotalForm = CustomTotalForm(),
    /** The wallets that are not archived, in the order of the wallet list. */
    val wallets: List<WalletWithBalance> = emptyList(),
    /** How many wallets that are not archived each type has now. */
    val typeCounts: Map<WalletType, Int> = emptyMap(),
    /** What the choice adds up to, and the wallets it counts. */
    val previewValue: Long = 0,
    val previewWallets: List<WalletWithBalance> = emptyList(),
    val nameError: String? = null,
    val selectionError: String? = null,
    /** A problem the save itself reported. */
    val saveError: String? = null,
    val done: Boolean = false,
) {
    val previewRule: CustomTotalRule
        get() = CustomTotalRule(form.mode, form.types, form.walletIds)
}

class CustomTotalEditViewModel(
    private val handle: SavedStateHandle,
    private val totals: CustomTotalRepository,
    private val walletRepository: WalletRepository,
) : ViewModel() {
    private val id: Long = handle["id"] ?: -1L
    private val mutable = MutableStateFlow(CustomTotalEditUiState(isEditing = id > 0))
    val state = mutable.asStateFlow()

    private var form: CustomTotalForm? = null
    private var allWallets: List<WalletWithBalance> = emptyList()

    /** Name keys of the other totals. */
    private var takenNames: Set<String> = emptySet()
    private var attempted = false
    private var saveError: String? = null
    private var saving = false

    init {
        viewModelScope.launch { load() }
        viewModelScope.launch {
            walletRepository.observeAll().collect {
                allWallets = it
                publish()
            }
        }
        viewModelScope.launch {
            totals.observeAll().collect { all ->
                takenNames = all.filter { it.total.id != id }
                    .map { CustomTotalRules.nameKey(it.total.name) }
                    .toSet()
                publish()
            }
        }
    }

    private suspend fun load() {
        val existing = if (id > 0) totals.get(id) else null
        if (id > 0 && existing == null) {
            mutable.update { it.copy(done = true) }
            return
        }
        form = handle.get<CustomTotalForm>(FORM)
            ?: existing?.let {
                CustomTotalForm(
                    name = it.total.name,
                    mode = it.total.mode,
                    types = it.rule.types,
                    walletIds = it.rule.walletIds,
                    isVisible = it.total.isVisible,
                )
            }
            ?: CustomTotalForm()
        publish()
    }

    fun setForm(new: CustomTotalForm) {
        form = new
        handle[FORM] = new
        saveError = null
        publish()
    }

    fun save() {
        val current = form ?: return
        attempted = true
        val snapshot = compute(current)
        if (snapshot.nameError != null || snapshot.selectionError != null) {
            publish()
            return
        }
        if (saving) return
        saving = true
        val input = CustomTotalInput(
            name = current.name,
            mode = current.mode,
            types = if (current.mode == CustomTotalMode.BY_TYPE) current.types else emptySet(),
            walletIds = if (current.mode == CustomTotalMode.BY_WALLET) openSelection(current) else emptySet(),
            isVisible = current.isVisible,
        )
        viewModelScope.launch {
            val result = if (id > 0) totals.update(id, input) else totals.create(input)
            saving = false
            when (result) {
                is Outcome.Success -> mutable.update { it.copy(done = true) }
                is Outcome.Failure -> {
                    saveError = result.error.message
                    publish()
                }
            }
        }
    }

    fun delete() {
        viewModelScope.launch {
            totals.delete(id)
            mutable.update { it.copy(done = true) }
        }
    }

    private fun openWallets() = allWallets.filter { !it.wallet.isArchived }

    /** The chosen wallets that can still be counted. */
    private fun openSelection(form: CustomTotalForm): Set<Long> {
        val open = openWallets().map { it.wallet.id }.toSet()
        return form.walletIds.filter { it in open }.toSet()
    }

    private fun publish() {
        val current = form ?: return
        mutable.update { compute(current).copy(done = it.done) }
    }

    private fun compute(current: CustomTotalForm): CustomTotalEditUiState {
        val open = openWallets()
        val chosen = openSelection(current)
        val rule = CustomTotalRule(current.mode, current.types, chosen)
        val matched = matchedWallets(rule, allWallets)
        val name = CustomTotalRules.normalize(current.name)
        val nameError = when {
            name.isNotEmpty() && CustomTotalRules.nameKey(name) in takenNames ->
                "A custom total named “$name” already exists."
            attempted -> CustomTotalRules.nameError(name)
            else -> null
        }
        val selectionError = if (attempted && rule.isEmpty) {
            when (current.mode) {
                CustomTotalMode.BY_TYPE -> "Choose at least one wallet type."
                CustomTotalMode.BY_WALLET -> "Choose at least one wallet."
            }
        } else {
            null
        }
        return CustomTotalEditUiState(
            loading = false,
            isEditing = id > 0,
            form = current,
            wallets = open,
            typeCounts = WalletType.entries.associateWith { type ->
                open.count { it.wallet.type == type }
            },
            previewValue = matched.sumOf { it.balance },
            previewWallets = matched,
            nameError = nameError,
            selectionError = selectionError,
            saveError = saveError,
        )
    }

    private companion object {
        const val FORM = "form"
    }
}
