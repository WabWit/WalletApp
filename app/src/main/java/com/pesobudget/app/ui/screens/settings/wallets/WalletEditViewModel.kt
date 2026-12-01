package com.pesobudget.app.ui.screens.settings.wallets

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.entity.SavingsBucketEntity
import com.pesobudget.app.data.repository.SavingsBucketRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.Earmark
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.usecase.BucketRules
import com.pesobudget.app.ui.components.WalletForm
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** The savings bucket being added or edited; [id] is null for a new one. */
data class BucketEditor(
    val id: Long?,
    val name: String,
    val amount: String,
    val error: String? = null,
)

data class WalletEditUiState(
    val loading: Boolean = true,
    val isEditing: Boolean = false,
    val form: WalletForm = WalletForm(),
    val isArchived: Boolean = false,
    val balance: Long = 0,
    val error: String? = null,
    val blocked: ArchiveBlocked? = null,
    val done: Boolean = false,
    /** The type the wallet has been saved with; the form may hold an unsaved change. */
    val savedType: WalletType = WalletType.CASH,
    /** The sum of the wallet's savings buckets. */
    val earmarked: Long = 0,
    val buckets: List<SavingsBucketEntity> = emptyList(),
    val editor: BucketEditor? = null,
) {
    /** Savings and debt wallets cannot have buckets, and an archived wallet is empty. */
    val canHaveBuckets: Boolean get() = isEditing && !isArchived && Earmark.mayHold(savedType)
}

class WalletEditViewModel(
    private val handle: SavedStateHandle,
    private val repository: WalletRepository,
    private val bucketRepository: SavingsBucketRepository,
) : ViewModel() {
    private val id: Long = handle["id"] ?: -1L
    private val mutable = MutableStateFlow(WalletEditUiState(isEditing = id > 0))
    val state = mutable.asStateFlow()
    private var saving = false
    private var savingBucket = false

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
        val bucketRows = if (existing != null) bucketRepository.getForWallet(id) else emptyList()
        mutable.update {
            it.copy(
                loading = false,
                form = form,
                isArchived = existing?.wallet?.isArchived ?: false,
                balance = existing?.balance ?: 0,
                savedType = existing?.wallet?.type ?: it.savedType,
                earmarked = existing?.earmarked ?: 0,
                buckets = bucketRows,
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

    fun dismissBlocked() = mutable.update { it.copy(blocked = null) }

    fun addBucket() = mutable.update {
        if (it.canHaveBuckets) it.copy(editor = BucketEditor(null, "", "")) else it
    }

    fun editBucket(bucket: SavingsBucketEntity) = mutable.update {
        it.copy(editor = BucketEditor(bucket.id, bucket.name, Money.toPlain(bucket.amount)))
    }

    fun changeBucket(name: String, amount: String) = mutable.update {
        it.copy(editor = it.editor?.copy(name = name, amount = amount, error = null))
    }

    fun closeBucketEditor() = mutable.update { it.copy(editor = null) }

    /** The wallet's own rules decide whether the amount fits; this only reads the fields. */
    fun saveBucket() {
        val state = mutable.value
        val editor = state.editor ?: return
        val name = BucketRules.normalize(editor.name)
        val amount = Money.parse(editor.amount)
        val problem = when {
            !state.canHaveBuckets -> "Savings and debt wallets can’t have savings buckets."
            else -> BucketRules.nameError(name)
                ?: "Enter an amount above zero.".takeIf { amount == null || amount <= 0 }
        }
        if (problem != null || amount == null) {
            bucketError(problem)
            return
        }
        if (savingBucket) return
        savingBucket = true
        viewModelScope.launch {
            val result = if (editor.id == null) {
                bucketRepository.create(id, name, amount)
            } else {
                bucketRepository.update(editor.id, name, amount)
            }
            savingBucket = false
            when (result) {
                is Outcome.Success -> {
                    load()
                    mutable.update { it.copy(editor = null) }
                }
                is Outcome.Failure -> bucketError(result.error.message)
            }
        }
    }

    /** Releases the reservation; no money moves. */
    fun deleteBucket() {
        val bucketId = mutable.value.editor?.id ?: return
        viewModelScope.launch {
            bucketRepository.delete(bucketId)
            load()
            mutable.update { it.copy(editor = null) }
        }
    }

    private fun bucketError(message: String?) =
        mutable.update { it.copy(editor = it.editor?.copy(error = message)) }

    /** Re-reads the balance, for instance after returning from a transfer. */
    fun refresh() {
        viewModelScope.launch { load() }
    }

    private companion object {
        const val FORM = "form"
    }
}
