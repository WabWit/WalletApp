package com.pesobudget.app.ui.screens.addedit

import android.os.Parcelable
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.data.repository.AttachmentRef
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.money.LedgerEntry
import com.pesobudget.app.domain.money.Money
import kotlinx.parcelize.Parcelize

@Parcelize
data class SplitForm(
    /** Stable identity while editing; not a database id. */
    val key: Int,
    val categoryId: Long? = null,
    val amount: String = "",
    val note: String = "",
    val tagIds: List<Long> = emptyList(),
    /** Left out of Statistics. Outside split mode only the first split's flag is used. */
    val hidden: Boolean = false,
    /**
     * This split's own wallet. Null means the form's wallet, which is how a transaction in a
     * single wallet reads. [NO_WALLET] is a wallet that was not available, left to be chosen.
     */
    val walletId: Long? = null,
) : Parcelable {
    companion object {
        const val NO_WALLET = 0L
    }
}

@Parcelize
data class AttachmentForm(val id: Long, val localPath: String, val mimeType: String) : Parcelable {
    fun toRef() = AttachmentRef(id, localPath, mimeType)
}

/** Everything typed on the add and edit screen. Survives process death. */
@Parcelize
data class TransactionForm(
    val type: TransactionType,
    val dateTime: Long,
    val amount: String = "",
    val walletId: Long? = null,
    val toWalletId: Long? = null,
    val fee: String = "",
    val feePayer: FeePayer = FeePayer.SOURCE,
    val note: String = "",
    val splitMode: Boolean = false,
    /** Never empty. Outside split mode only the first is used, for the full amount. */
    val splits: List<SplitForm> = listOf(SplitForm(0)),
    val attachments: List<AttachmentForm> = emptyList(),
    val nextKey: Int = 1,
) : Parcelable {

    /** Every split is hidden. */
    val allSplitsHidden: Boolean get() = splits.all { it.hidden }

    /** Hides every split, or shows them all. */
    fun setAllHidden(hidden: Boolean): TransactionForm =
        copy(splits = splits.map { it.copy(hidden = hidden) })

    /** Every split uses [id], whatever wallet it had. */
    fun withWallet(id: Long?): TransactionForm =
        copy(walletId = id, splits = splits.map { it.copy(walletId = null) })

    /** Some split's wallet is still to be chosen. */
    val anyWalletToChoose: Boolean get() = splits.any { it.walletId == SplitForm.NO_WALLET }

    fun toDraft(): TransactionDraft {
        val total = Money.parse(amount)
        val drafts = when {
            type == TransactionType.TRANSFER -> emptyList()
            splitMode -> splits.map { it.toDraft(Money.parse(it.amount)) }
            else -> listOf(splits.first().toDraft(total))
        }
        // A split with no wallet to take must not fall back to the form's: it leaves the draft
        // without one, and saving asks for it.
        val pending = type != TransactionType.TRANSFER && anyWalletToChoose
        return TransactionDraft(
            type = type,
            dateTime = dateTime,
            walletId = if (pending) null else walletId,
            toWalletId = toWalletId,
            amount = total,
            fee = if (fee.isBlank()) 0 else Money.parse(fee),
            feePayer = feePayer,
            note = note,
            splits = drafts,
        )
    }

    /** The balance effect of what is typed so far; unreadable amounts count as zero. */
    fun previewEntry() = LedgerEntry(
        type = type,
        walletId = walletId ?: NO_WALLET,
        toWalletId = toWalletId,
        amount = Money.parse(amount) ?: 0,
        fee = Money.parse(fee) ?: 0,
        feePayer = feePayer,
    )

    /** Categories and tags depend on the type, so switching between income and expense drops them. */
    fun withType(newType: TransactionType): TransactionForm {
        if (newType == type) return this
        val keepCategories = newType == TransactionType.TRANSFER ||
            (type == TransactionType.TRANSFER && splits.none { it.categoryId != null })
        return copy(
            type = newType,
            splits = if (keepCategories) {
                splits
            } else {
                splits.map { it.copy(categoryId = null, tagIds = emptyList()) }
            },
        )
    }

    fun enableSplit(): TransactionForm = copy(
        splitMode = true,
        splits = listOf(splits.first().copy(amount = amount), SplitForm(nextKey)),
        nextKey = nextKey + 1,
    )

    /** Goes back to a single line, keeping the first split's category, tags and note. */
    fun disableSplit(): TransactionForm = copy(
        splitMode = false,
        splits = splits.take(1).map { it.copy(walletId = null) },
    )

    fun addSplit(): TransactionForm =
        copy(splits = splits + SplitForm(nextKey), nextKey = nextKey + 1)

    fun removeSplit(key: Int): TransactionForm =
        if (splits.size <= 1) this else copy(splits = splits.filterNot { it.key == key })

    fun updateSplit(key: Int, change: (SplitForm) -> SplitForm): TransactionForm =
        copy(splits = splits.map { if (it.key == key) change(it) else it })

    /** Tags are scoped to a category, so a new category starts with none selected. */
    fun selectCategory(key: Int, categoryId: Long): TransactionForm = updateSplit(key) {
        if (it.categoryId == categoryId) it
        else it.copy(categoryId = categoryId, tagIds = emptyList())
    }

    private fun SplitForm.toDraft(value: Long?) = SplitDraft(
        categoryId, value, note, tagIds.toSet(), excludedFromStatistics = hidden,
        walletId = when (walletId) {
            null -> this@TransactionForm.walletId
            SplitForm.NO_WALLET -> null
            else -> walletId
        },
    )

    companion object {
        private const val NO_WALLET = -1L

        fun from(details: TransactionWithDetails): TransactionForm {
            val t = details.transaction
            // A transaction in one wallet leaves its splits to follow the form's wallet.
            val mixed = details.orderedSplits().map { it.split.walletId }.distinct().size > 1
            val splits = details.orderedSplits().mapIndexed { index, s ->
                SplitForm(
                    key = index,
                    walletId = if (mixed) s.split.walletId else null,
                    categoryId = s.split.categoryId,
                    amount = Money.toPlain(s.split.amount),
                    note = s.split.note.orEmpty(),
                    tagIds = s.tags.map { it.id },
                    hidden = s.split.excludedFromStatistics,
                )
            }
            return TransactionForm(
                type = t.type,
                dateTime = t.dateTime,
                amount = Money.toPlain(t.amount),
                walletId = t.walletId ?: details.orderedSplits().firstOrNull()?.split?.walletId,
                toWalletId = t.toWalletId,
                fee = if (t.feeAmount == 0L) "" else Money.toPlain(t.feeAmount),
                feePayer = t.feePayer,
                note = t.note.orEmpty(),
                splitMode = splits.size > 1,
                splits = splits.ifEmpty { listOf(SplitForm(0)) },
                attachments = details.attachments
                    .sortedWith(compareBy({ it.createdAt }, { it.id }))
                    .map { AttachmentForm(it.id, it.localPath, it.mimeType) },
                nextKey = maxOf(splits.size, 1),
            )
        }
    }
}
