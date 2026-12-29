package com.pesobudget.app.ui.screens.addedit

import android.net.Uri
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.data.entity.PresetWithSplits
import com.pesobudget.app.data.entity.toLedgerEntry
import com.pesobudget.app.data.repository.AttachmentStore
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.data.repository.DeletionManager
import com.pesobudget.app.data.repository.PresetInput
import com.pesobudget.app.data.repository.PresetRepository
import com.pesobudget.app.data.repository.StoredReceipt
import com.pesobudget.app.data.repository.TimeSource
import com.pesobudget.app.data.repository.TransactionInput
import com.pesobudget.app.data.repository.TransactionRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.model.walletOf
import com.pesobudget.app.domain.money.LedgerEntry
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.WalletBalance
import com.pesobudget.app.domain.usecase.LedgerRules
import com.pesobudget.app.domain.usecase.Recency
import com.pesobudget.app.domain.usecase.SpendingWarning
import com.pesobudget.app.domain.usecase.TransactionValidation
import com.pesobudget.app.domain.usecase.ValidationError
import com.pesobudget.app.ui.components.Loader
import com.pesobudget.app.ui.screens.presets.PresetOrigin
import com.pesobudget.app.ui.screens.presets.presetPrefill
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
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
    /** The preset this form was started from, if any. */
    val origin: PresetOrigin? = null,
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

    /**
     * The archived wallets that splits use. With several splits an archived wallet has to be
     * replaced before saving; a single split in one is left to the usual rule at save time.
     */
    val archivedSplitWallets: Set<Long> =
        if (form.splitMode && form.type != TransactionType.TRANSFER) {
            form.splits.mapNotNull { form.walletOf(it) }
                .filter { id -> wallets.find { it.wallet.id == id }?.wallet?.isArchived == true }
                .toSet()
        } else {
            emptySet()
        }

    val canSave: Boolean = !flags.saving && (splitDifference == null || splitDifference == 0L) &&
        archivedSplitWallets.isEmpty()

    /**
     * Archived wallets are offered only if this transaction already uses them, and debt
     * wallets are not offered for income.
     */
    fun walletChoices(selected: Long?): List<WalletWithBalance> = Recency.order(
        wallets.filter {
            (!it.wallet.isArchived || it.wallet.id == selected) &&
                (form.type != TransactionType.INCOME || mayReceiveIncome(it))
        },
        lastUsedAt = { it.wallet.lastUsedAt },
        name = { it.wallet.name },
    )

    /** [current] switched to [type], dropping a wallet that the new type cannot use. */
    fun changeType(current: TransactionForm, type: TransactionType): TransactionForm {
        var changed = current.withType(type)
        // A transfer has one source, which is the first split's wallet if there were several.
        if (type == TransactionType.TRANSFER && current.type != TransactionType.TRANSFER &&
            current.splitMode
        ) {
            changed = changed.copy(walletId = current.walletOf(current.splits.first()))
        }
        if (type == TransactionType.INCOME) {
            fun blocked(id: Long?) =
                wallets.find { it.wallet.id == id }?.let { !mayReceiveIncome(it) } == true
            changed = changed.copy(
                walletId = changed.walletId.takeUnless { blocked(it) },
                splits = changed.splits.map { split ->
                    val own = split.walletId
                    if (own != null && blocked(own)) split.copy(walletId = SplitForm.NO_WALLET) else split
                },
            )
        }
        return changed
    }

    private fun mayReceiveIncome(item: WalletWithBalance) =
        LedgerRules.mayReceiveIncome(item.wallet.id, item.wallet.type, original)

    fun categoryChoices(selected: Long?): List<CategoryWithTags> {
        val type =
            if (form.type == TransactionType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
        return Recency.order(
            categories.filter {
                it.category.type == type && (!it.category.isArchived || it.category.id == selected)
            },
            lastUsedAt = { it.category.lastUsedAt },
            name = { it.category.name },
        )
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
    private val presets: PresetRepository,
    val time: TimeSource,
) : ViewModel() {
    private val id: Long = handle["id"] ?: -1L
    private val presetId: Long = handle["preset"] ?: -1L
    private val origin = handle.getStateFlow<PresetOrigin?>(ORIGIN, null)
    private val form = handle.getStateFlow<TransactionForm?>(FORM, null)
    private val original = MutableStateFlow<LedgerEntry?>(null)
    private val flags = MutableStateFlow(AddEditFlags())
    private val ready = MutableStateFlow(false)

    private val loader = Loader(viewModelScope) {
        combine(
            combine(form.filterNotNull(), ready, origin) { f, _, o -> f to o },
            wallets.observeAll(),
            categories.observeAll(),
            original,
            flags,
        ) { (form, presetOrigin), walletList, categoryList, originalEntry, flagState ->
            AddEditUiState(
                form, id > 0, walletList, categoryList, originalEntry, flagState, presetOrigin,
            )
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
            original.value = existing.toLedgerEntry()
            if (form.value == null) start(TransactionForm.from(existing))
        } else if (form.value == null) {
            start((if (presetId > 0) presetForm() else null) ?: newForm())
        }
        ready.value = true
    }

    /** The form a preset pre-fills, or null if the preset is gone. Remembers where it came from. */
    private suspend fun presetForm(): TransactionForm? =
        presets.get(presetId)?.let { prefill(it, time.nowMillis()) }

    private suspend fun prefill(
        preset: PresetWithSplits,
        dateTime: Long,
        attachments: List<AttachmentForm> = emptyList(),
    ): TransactionForm {
        val result = presetPrefill(
            preset = preset,
            wallets = wallets.getAll().map { it.wallet },
            categories = categories.observeAll().first().map { it.category },
            dateTime = dateTime,
            attachments = attachments,
        )
        handle[ORIGIN] = result.origin
        // Remembered for the save, which counts the preset as used.
        handle[USED_PRESET] = preset.preset.id
        return result.form
    }

    /** Replaces what is typed with a preset. The date and any receipts stay as they are. */
    fun loadPreset(id: Long) {
        viewModelScope.launch {
            val preset = presets.get(id)
            val current = form.value
            if (preset == null || current == null) {
                flags.update { it.copy(error = "This preset no longer exists.") }
                return@launch
            }
            handle[FORM] = prefill(preset, current.dateTime, current.attachments)
            flags.update { it.copy(error = null, showErrors = false) }
        }
    }

    /** Removes the "From preset" chip. The fields keep what the preset filled in. */
    fun dismissPresetChip() {
        handle[ORIGIN] = origin.value?.copy(name = null)
    }

    /**
     * Saves what is typed as a preset, not as a transaction. [onResult] gets null once it is
     * saved, or what is wrong; [formInvalid] says the fields themselves need attention.
     */
    fun saveAsPreset(name: String, onResult: (error: String?, formInvalid: Boolean) -> Unit) {
        val current = form.value ?: return
        viewModelScope.launch {
            val draft = current.toDraft()
            val result = presets.createPreset(
                PresetInput(
                    name = name,
                    type = draft.type,
                    walletId = draft.walletId,
                    toWalletId = draft.toWalletId,
                    amount = draft.amount,
                    feeAmount = draft.fee,
                    feePayer = draft.feePayer,
                    note = draft.note?.takeIf { it.isNotBlank() },
                    splits = draft.splits,
                ),
            )
            when (result) {
                is Outcome.Success -> onResult(null, false)
                is Outcome.Failure -> {
                    val invalid = result.error is AppError.Validation
                    if (invalid) flags.update { it.copy(showErrors = true) }
                    onResult(result.error.message, invalid)
                }
            }
        }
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
            // Every wallet the money leaves is checked; the first warning is the one shown.
            val walletIds = draft.splits.mapNotNull { draft.walletOf(it) }
                .ifEmpty { listOfNotNull(draft.walletId) }.distinct()
            if (walletIds.isEmpty()) return@launch
            val warning = walletIds.firstNotNullOfOrNull { id ->
                val wallet = wallets.get(id) ?: return@launch
                LedgerRules.spendingWarning(
                    draft.type, wallet.wallet.id, wallet.wallet.type, original.value,
                )
            }
            if (warning != null) flags.update { it.copy(confirm = warning) } else persist()
        }
    }

    /** Saves without asking again: a transaction is confirmed once. */
    fun confirmSpending() {
        flags.update { it.copy(confirm = null) }
        viewModelScope.launch { persist() }
    }

    fun cancelSpending() = flags.update { it.copy(confirm = null) }

    private suspend fun persist() {
        val current = form.value ?: return
        if (flags.value.saving) return
        flags.update { it.copy(saving = true, error = null) }
        val result = transactions.save(
            TransactionInput(
                id = id.takeIf { it > 0 },
                draft = current.toDraft(),
                attachments = current.attachments.map { it.toRef() },
                presetId = handle.get<Long>(USED_PRESET),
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
        const val ORIGIN = "preset_origin"
        const val USED_PRESET = "used_preset"
    }
}
