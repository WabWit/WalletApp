package com.pesobudget.app.ui.screens.settings.wallets

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.ReconciliationRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.Reconciled
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.MoneyExpression
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.ui.components.WalletForm
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class WalletEditUiState(
    val loading: Boolean = true,
    val isEditing: Boolean = false,
    val form: WalletForm = WalletForm(),
    val isArchived: Boolean = false,
    val balance: Long = 0,
    val error: String? = null,
    val blocked: ArchiveBlocked? = null,
    val done: Boolean = false,
)

class WalletEditViewModel(
    private val handle: SavedStateHandle,
    private val repository: WalletRepository,
    private val reconciliation: ReconciliationRepository,
) : ViewModel() {
    private val id: Long = handle["id"] ?: -1L
    private val mutable = MutableStateFlow(WalletEditUiState(isEditing = id > 0))
    val state = mutable.asStateFlow()
    private var saving = false

    init {
        viewModelScope.launch { load() }
    }

    private suspend fun load() {
        val existing = if (id > 0) repository.get(id) else null
        if (id > 0 && existing == null) {
            mutable.update { it.copy(done = true) }
            return
        }
        val form = handle.get<WalletForm>(FORM)
            ?: existing?.let { WalletForm.from(it.wallet) }
            ?: WalletForm()
        mutable.update {
            it.copy(
                loading = false,
                form = form,
                isArchived = existing?.wallet?.isArchived ?: false,
                balance = existing?.balance ?: 0,
            )
        }
    }

    fun setForm(form: WalletForm) {
        handle[FORM] = form
        mutable.update { it.copy(form = form, error = null) }
    }

    fun save() {
        val input = state.value.form.toInput()
        if (input == null) {
            mutable.update { it.copy(error = "Enter a valid balance.") }
            return
        }
        if (saving) return
        saving = true
        viewModelScope.launch {
            val result =
                if (id > 0) repository.update(id, input) else repository.create(input)
            saving = false
            mutable.update {
                when (result) {
                    is Outcome.Success -> it.copy(done = true)
                    is Outcome.Failure -> it.copy(error = result.error.message)
                }
            }
        }
    }

    fun archive() {
        viewModelScope.launch {
            when (val result = repository.archive(id)) {
                is Outcome.Success -> mutable.update { it.copy(done = true) }
                is Outcome.Failure -> {
                    val error = result.error
                    if (error is AppError.BalanceNotZero) {
                        val others = repository.getAll()
                            .any { it.wallet.id != id && !it.wallet.isArchived }
                        mutable.update {
                            it.copy(
                                blocked = ArchiveBlocked(
                                    walletId = id,
                                    name = it.form.name,
                                    balance = error.balance,
                                    hasOtherWallet = others,
                                    isDebt = it.form.type == WalletType.DEBT,
                                ),
                            )
                        }
                    } else {
                        mutable.update { it.copy(error = error.message) }
                    }
                }
            }
        }
    }

    fun unarchive() {
        viewModelScope.launch {
            repository.unarchive(id)
            load()
        }
    }

    /**
     * Records the difference between the typed balance and the derived one. [onResult] gets
     * what to tell the person, and whether that finishes the dialog (it does not for a typo or
     * a refusal, which stay on screen for another try).
     */
    fun reconcile(actualText: String, onResult: (message: String, done: Boolean) -> Unit) {
        val actual = MoneyExpression.centavos(actualText)
        if (actual == null) {
            onResult("Enter a valid amount.", false)
            return
        }
        viewModelScope.launch {
            when (val result = reconciliation.reconcile(id, actual)) {
                is Outcome.Failure -> onResult(result.error.message, false)
                is Outcome.Success -> {
                    load()
                    onResult(
                        when (val done = result.value) {
                            Reconciled.AlreadyMatches -> "Already matches"
                            is Reconciled.Adjusted -> {
                                val kind = if (done.delta > 0) "income" else "expense"
                                "Reconciled: recorded ${Money.format(kotlin.math.abs(done.delta))} as $kind"
                            }
                        },
                        true,
                    )
                }
            }
        }
    }

    fun dismissBlocked() = mutable.update { it.copy(blocked = null) }

    /** Re-reads the balance, for instance after returning from a transfer. */
    fun refresh() {
        viewModelScope.launch { load() }
    }

    private companion object {
        const val FORM = "form"
    }
}
