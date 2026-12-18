package com.pesobudget.app.domain.usecase

import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.walletOf

sealed interface ValidationError {
    data object AmountNotPositive : ValidationError
    data object WalletMissing : ValidationError
    data object DestinationMissing : ValidationError
    data object SameWallet : ValidationError
    data object FeeInvalid : ValidationError
    data object NoSplits : ValidationError
    data class SplitCategoryMissing(val index: Int) : ValidationError
    data class SplitAmountNotPositive(val index: Int) : ValidationError

    /** [difference] is the total minus the split sum: positive means still unallocated. */
    data class SplitSumMismatch(val difference: Long) : ValidationError
}

object TransactionValidation {

    /** Total minus the sum of the splits; zero is the only value that may be saved. */
    fun splitDifference(total: Long, splits: List<SplitDraft>): Long =
        total - splits.sumOf { it.amount ?: 0L }

    fun validate(draft: TransactionDraft): List<ValidationError> = buildList {
        val amount = draft.amount
        if (amount == null || amount <= 0) add(ValidationError.AmountNotPositive)
        // A transfer needs its source. Anything else needs a wallet for every split.
        val noWallet = if (draft.type == TransactionType.TRANSFER || draft.splits.isEmpty()) {
            draft.walletId == null
        } else {
            draft.splits.any { draft.walletOf(it) == null }
        }
        if (noWallet) add(ValidationError.WalletMissing)

        if (draft.type == TransactionType.TRANSFER) {
            if (draft.toWalletId == null) {
                add(ValidationError.DestinationMissing)
            } else if (draft.toWalletId == draft.walletId) {
                add(ValidationError.SameWallet)
            }
            if (draft.fee == null || draft.fee < 0) add(ValidationError.FeeInvalid)
        } else {
            if (draft.splits.isEmpty()) add(ValidationError.NoSplits)
            draft.splits.forEachIndexed { index, split ->
                if (split.categoryId == null) add(ValidationError.SplitCategoryMissing(index))
                if (split.amount == null || split.amount <= 0) {
                    add(ValidationError.SplitAmountNotPositive(index))
                }
            }
            if (amount != null && draft.splits.isNotEmpty()) {
                val difference = splitDifference(amount, draft.splits)
                if (difference != 0L) add(ValidationError.SplitSumMismatch(difference))
            }
        }
    }
}
