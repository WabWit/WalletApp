package com.pesobudget.app.ui.screens.presets

import android.os.Parcelable
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.PresetWithSplits
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.usecase.PresetRules
import com.pesobudget.app.ui.screens.addedit.AttachmentForm
import com.pesobudget.app.ui.screens.addedit.SplitForm
import com.pesobudget.app.ui.screens.addedit.TransactionForm
import kotlinx.parcelize.Parcelize

enum class HintField { WALLET, TO_WALLET, CATEGORY }

/** Something a preset refers to that is archived, so its field was left empty. */
@Parcelize
data class PresetHint(val target: HintField, val name: String, val splitKey: Int = 0) : Parcelable {
    val message: String
        get() = when (target) {
            HintField.CATEGORY -> "Category '$name' is archived — choose another"
            else -> "Wallet '$name' is archived — choose another"
        }
}

/**
 * Where a form came from. [name] is the "From preset" chip and can be dismissed on its own;
 * [hints] stay for as long as their field is empty.
 */
@Parcelize
data class PresetOrigin(val name: String?, val hints: List<PresetHint>) : Parcelable

data class PresetPrefill(val form: TransactionForm, val origin: PresetOrigin)

/**
 * The form a preset pre-fills. The date is [dateTime]. With [blankArchived], an archived wallet
 * or category is left empty, and its tags with it, and named in a hint instead of being
 * replaced; the preset editor keeps them so that a preset can be corrected.
 */
fun presetPrefill(
    preset: PresetWithSplits,
    wallets: List<WalletEntity>,
    categories: List<CategoryEntity>,
    dateTime: Long,
    attachments: List<AttachmentForm> = emptyList(),
    blankArchived: Boolean = true,
): PresetPrefill {
    val p = preset.preset
    val hints = mutableListOf<PresetHint>()
    val walletById = wallets.associateBy { it.id }
    val categoryById = categories.associateBy { it.id }

    fun walletOrNull(id: Long?, field: HintField): Long? {
        if (id == null) return null
        val wallet = walletById[id] ?: return null
        if (blankArchived && wallet.isArchived) {
            PresetHint(field, wallet.name).let { if (it !in hints) hints += it }
            return null
        }
        return id
    }

    val walletId = walletOrNull(p.walletId, HintField.WALLET)
    val toWalletId = if (p.type == TransactionType.TRANSFER) {
        walletOrNull(p.toWalletId, HintField.TO_WALLET)
    } else {
        null
    }
    val splits = preset.orderedSplits().mapIndexed { index, s ->
        val category = categoryById[s.split.categoryId]
        val usable = category != null && !(blankArchived && category.isArchived)
        if (category != null && !usable) {
            hints += PresetHint(HintField.CATEGORY, category.name, splitKey = index)
        }
        // A split in the preset's own wallet follows the form's wallet; any other names its own,
        // and one whose wallet is archived is left to be chosen.
        val splitWallet = walletOrNull(s.split.walletId, HintField.WALLET)
        SplitForm(
            key = index,
            walletId = when {
                splitWallet == walletId -> null
                splitWallet == null -> SplitForm.NO_WALLET
                else -> splitWallet
            },
            categoryId = if (usable) s.split.categoryId else null,
            amount = Money.toPlain(s.split.amount),
            note = s.split.note.orEmpty(),
            tagIds = if (usable) s.tags.map { it.id } else emptyList(),
            hidden = s.split.excludedFromStatistics,
        )
    }
    val form = TransactionForm(
        type = p.type,
        dateTime = dateTime,
        amount = Money.toPlain(p.amount),
        walletId = walletId,
        toWalletId = toWalletId,
        fee = if (p.feeAmount == 0L) "" else Money.toPlain(p.feeAmount),
        feePayer = p.feePayer,
        note = p.note.orEmpty(),
        splitMode = splits.size > 1,
        splits = splits.ifEmpty { listOf(SplitForm(0)) },
        attachments = attachments,
        nextKey = maxOf(splits.size, 1),
    )
    return PresetPrefill(form, PresetOrigin(p.name, hints))
}

/** A name to start from: the note's first line, else the first category, else the type. */
fun suggestedPresetName(note: String?, firstCategory: String?, transfer: Boolean): String {
    val fromNote = note?.lineSequence()?.firstOrNull()?.trim().orEmpty()
    val chosen = fromNote.ifEmpty { firstCategory.orEmpty() }.ifEmpty { if (transfer) "Transfer" else "" }
    return PresetRules.normalize(chosen.take(PresetRules.MAX_NAME_LENGTH)).trim()
}
