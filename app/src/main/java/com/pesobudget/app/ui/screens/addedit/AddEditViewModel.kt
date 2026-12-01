package com.pesobudget.app.ui.screens.addedit

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.data.entity.toLedgerEntry
import com.pesobudget.app.data.repository.AttachmentStore
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.data.repository.DeletionManager
import com.pesobudget.app.data.repository.StoredReceipt
import com.pesobudget.app.data.repository.TimeSource
import com.pesobudget.app.data.repository.TransactionInput
import com.pesobudget.app.data.repository.TransactionRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.LedgerEntry
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.WalletBalance
import com.pesobudget.app.domain.usecase.LedgerRules
import com.pesobudget.app.domain.usecase.SpendingWarning
import com.pesobudget.app.domain.usecase.TransactionValidation
import com.pesobudget.app.domain.usecase.ValidationError
import com.pesobudget.app.ui.components.Loader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** Transient screen state that is not worth restoring. */
data class AddEditFlags(
    val showErrors: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
    /** The confirmation being asked for before saving. */
    val confirm: SpendingWarning? = null,
    /** Centavos of saved money the transaction would spend, while that is being asked. */
    val confirmSavedMoney: Long? = null,
    val done: Boolean = false,
)

data class BalancePreview(
    val name: String,
    val type: WalletType,
    val before: Long,
    val after: Long,
)

data class AddEditUiState(
    val form: TransactionForm,
    val isEditing: Boolean,
    val wallets: List<WalletWithBalance>,
    val categories: List<CategoryWithTags>,
    val original: LedgerEntry?,
    val flags: AddEditFlags,
) {
    private val draft = form.toDraft()
    private val allErrors = TransactionValidation.validate(draft)

    /** Shown after the first attempt to save; identical wallets are flagged at once. */
    val errors: List<ValidationError> =
        if (flags.showErrors) allErrors else allErrors.filter { it == ValidationError.SameWallet }

    /** Total minus splits while splitting; null until the total can be read. */
    val splitDifference: Long? = draft.amount
        ?.takeIf { form.splitMode && form.type != TransactionType.TRANSFER }
        ?.let { TransactionValidation.splitDifference(it, draft.splits) }

    val canSave: Boolean = !flags.saving && (splitDifference == null || splitDifference == 0L)

    /**
     * Archived wallets are offered only if this transaction already uses them, and debt
     * wallets are not offered for income.
     */
    fun walletChoices(selected: Long?): List<WalletWithBalance> = wallets.filter {
        (!it.wallet.isArchived || it.wallet.id == selected) &&
            (form.type != TransactionType.INCOME || mayReceiveIncome(it))
    }

    /** [current] switched to [type], dropping a wallet that the new type cannot use. */
    fun changeType(current: TransactionForm, type: TransactionType): TransactionForm {
        val changed = current.withType(type)
        val wallet = wallets.find { it.wallet.id == changed.walletId } ?: return changed
        return if (type == TransactionType.INCOME && !mayReceiveIncome(wallet)) {
            changed.copy(walletId = null)
        } else {
            changed
        }
    }

    private fun mayReceiveIncome(item: WalletWithBalance) =
        LedgerRules.mayReceiveIncome(item.wallet.id, item.wallet.type, original)

    fun categoryChoices(selected: Long?): List<CategoryWithTags> {
        val type =
            if (form.type == TransactionType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
        return categories.filter {
            it.category.type == type && (!it.category.isArchived || it.category.id == selected)
        }
    }

    /** Before and after balances of both sides of the transfer being entered. */
    val transferPreview: List<BalancePreview> = if (form.type != TransactionType.TRANSFER) {
        emptyList()
    } else {
        listOfNotNull(form.walletId, form.toWalletId).distinct().mapNotNull { id ->
            val wallet = wallets.find { it.wallet.id == id } ?: return@mapNotNull null
            val before = original?.let { WalletBalance.without(id, wallet.balance, it) }
                ?: wallet.balance
            val entry = form.previewEntry()
            val after =
                if (form.walletId == form.toWalletId) before
                else WalletBalance.after(id, before, entry)
            BalancePreview(wallet.wallet.name, wallet.wallet.type, before, after)
        }
    }
}

class AddEditViewModel(
    private val handle: SavedStateHandle,
    private val transactions: TransactionRepository,
    private val wallets: WalletRepository,
    private val categories: CategoryRepository,
    private val deletions: DeletionManager,
    private val store: AttachmentStore,
    val time: TimeSource,
) : ViewModel() {
    private val id: Long = handle["id"] ?: -1L
    private val form = handle.getStateFlow<TransactionForm?>(FORM, null)
    private val original = MutableStateFlow<LedgerEntry?>(null)
    private val flags = MutableStateFlow(AddEditFlags())
    private val ready = MutableStateFlow(false)

    private val loader = Loader(viewModelScope) {
        combine(
            combine(form.filterNotNull(), ready) { f, r -> f to r },
            wallets.observeAll(),
            categories.observeAll(),
            original,
            flags,
        ) { (form, _), walletList, categoryList, originalEntry, flagState ->
            AddEditUiState(form, id > 0, walletList, categoryList, originalEntry, flagState)
        }
    }
    val state = loader.state

    init {
        viewModelScope.launch { initialise() }
    }

    fun retry() = loader.retry()

    private suspend fun initialise() {
        if (id > 0) {
            val existing = transactions.get(id)
            if (existing == null) {
                flags.update { it.copy(done = true) }
                return
            }
            original.value = existing.transaction.toLedgerEntry()
            if (form.value == null) start(TransactionForm.from(existing))
        } else if (form.value == null) {
            start(newForm())
        }
        ready.value = true
    }

    private suspend fun newForm(): TransactionForm {
        val type = handle.get<String>("type")?.let(TransactionType::valueOf)
            ?: TransactionType.EXPENSE
        val from = handle.get<Long>("from")?.takeIf { it > 0 }
        val to = handle.get<Long>("to")?.takeIf { it > 0 }
        val amount = handle.get<Long>("amount") ?: 0
        // A pre-filled transfer into a wallet leaves the source for the user to choose.
        val fallback = if (to != null) {
            null
        } else {
            // A debt wallet is never chosen for the user.
            wallets.getAll()
                .firstOrNull { !it.wallet.isArchived && it.wallet.type != WalletType.DEBT }
                ?.wallet?.id
        }
        return TransactionForm(
            type = type,
            dateTime = time.nowMillis(),
            amount = if (amount > 0) Money.toPlain(amount) else "",
            walletId = from ?: fallback,
            toWalletId = to,
        )
    }

    private fun start(initial: TransactionForm) {
        handle[INITIAL] = initial
        handle[FORM] = initial
    }

    fun edit(change: (TransactionForm) -> TransactionForm) {
        val current = form.value ?: return
        handle[FORM] = change(current)
        flags.update { it.copy(error = null) }
    }

    val hasChanges: Boolean get() = form.value != handle.get<TransactionForm>(INITIAL)

    fun save() {
        val current = form.value ?: return
        val draft = current.toDraft()
        if (TransactionValidation.validate(draft).isNotEmpty()) {
            flags.update { it.copy(showErrors = true, error = "Check the highlighted fields.") }
            return
        }
        viewModelScope.launch {
            val wallet = wallets.get(draft.walletId ?: return@launch) ?: return@launch
            val warning = LedgerRules.spendingWarning(
                draft.type, wallet.wallet.id, wallet.wallet.type, original.value,
            )
            if (warning != null) {
                flags.update { it.copy(confirm = warning) }
                return@launch
            }
            val spent = savedMoneySpent(wallet, original.value, current.previewEntry())
            if (spent > 0) {
                flags.update { it.copy(confirmSavedMoney = spent) }
            } else {
                persist()
            }
        }
    }

    /** Saves without asking again: a transaction is confirmed once. */
    fun confirmSpending() {
        flags.update { it.copy(confirm = null, confirmSavedMoney = null) }
        viewModelScope.launch { persist() }
    }

    fun cancelSpending() = flags.update { it.copy(confirm = null, confirmSavedMoney = null) }

    private suspend fun persist() {
        val current = form.value ?: return
        if (flags.value.saving) return
        flags.update { it.copy(saving = true, error = null) }
        val result = transactions.save(
            TransactionInput(
                id = id.takeIf { it > 0 },
                draft = current.toDraft(),
                attachments = current.attachments.map { it.toRef() },
            ),
        )
        flags.update {
            when (result) {
                is Outcome.Success -> it.copy(done = true)
                is Outcome.Failure -> it.copy(saving = false, error = result.error.message)
            }
        }
    }

    fun delete() {
        viewModelScope.launch {
            when (val result = deletions.delete(id)) {
                is Outcome.Success -> discard()
                is Outcome.Failure -> flags.update { it.copy(error = result.error.message) }
            }
        }
    }

    /** Leaves without saving and removes receipts that were only added on this screen. */
    fun discard() {
        val added = form.value?.attachments.orEmpty().filter { it.id == 0L }
        viewModelScope.launch {
            store.delete(added.map { it.localPath })
            flags.update { it.copy(done = true) }
        }
    }

    fun importImages(uris: List<Uri>) {
        viewModelScope.launch {
            for (uri in uris) attach { store.importFrom(uri) }
        }
    }

    /** Creates the file the camera will write into and remembers it across restarts. */
    fun prepareCamera(): File = store.newCameraFile().also { handle[CAMERA] = it.absolutePath }

    fun onCameraResult(taken: Boolean) {
        val path = handle.remove<String>(CAMERA) ?: return
        val file = File(path)
        if (!taken) {
            file.delete()
            return
        }
        viewModelScope.launch { attach { store.importCameraFile(file) } }
    }

    private suspend fun attach(import: suspend () -> StoredReceipt) {
        runCatching { import() }
            .onSuccess { receipt ->
                edit {
                    it.copy(
                        attachments = it.attachments +
                            AttachmentForm(0, receipt.localPath, receipt.mimeType),
                    )
                }
            }
            .onFailure { e ->
                flags.update { it.copy(error = "Could not add the image: ${e.message}") }
            }
    }

    fun removeAttachment(attachment: AttachmentForm) {
        edit { it.copy(attachments = it.attachments - attachment) }
        // Saved receipts are deleted only when the transaction is saved.
        if (attachment.id == 0L) {
            viewModelScope.launch { store.delete(listOf(attachment.localPath)) }
        }
    }

    private companion object {
        const val FORM = "form"
        const val INITIAL = "initial"
        const val CAMERA = "camera_path"
    }
}
