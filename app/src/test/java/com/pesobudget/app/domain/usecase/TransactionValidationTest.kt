package com.pesobudget.app.domain.usecase

import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import org.junit.Assert.assertEquals
import org.junit.Test

class TransactionValidationTest {
    private fun expense(vararg splits: Long, amount: Long? = 1_000) = TransactionDraft(
        type = TransactionType.EXPENSE,
        dateTime = 0,
        walletId = 1,
        amount = amount,
        splits = splits.map { SplitDraft(categoryId = 1, amount = it) },
    )

    private fun errors(draft: TransactionDraft) = TransactionValidation.validate(draft)

    @Test
    fun exactSplitSumIsValid() {
        assertEquals(emptyList<ValidationError>(), errors(expense(1_000)))
        assertEquals(emptyList<ValidationError>(), errors(expense(333, 333, 334)))
    }

    @Test
    fun splitSumOffByOneCentavoIsBlocked() {
        assertEquals(listOf(ValidationError.SplitSumMismatch(1)), errors(expense(500, 499)))
        assertEquals(listOf(ValidationError.SplitSumMismatch(-1)), errors(expense(500, 501)))
    }

    @Test
    fun everyExpenseNeedsASplit() {
        assertEquals(listOf(ValidationError.NoSplits), errors(expense()))
    }

    @Test
    fun splitsNeedCategoryAndPositiveAmount() {
        val draft = expense().copy(
            splits = listOf(SplitDraft(null, 1_000), SplitDraft(1, 0)),
        )
        assertEquals(
            listOf(
                ValidationError.SplitCategoryMissing(0),
                ValidationError.SplitAmountNotPositive(1),
            ),
            errors(draft),
        )
    }

    @Test
    fun amountMustBePositive() {
        assertEquals(
            true,
            ValidationError.AmountNotPositive in errors(expense(amount = null)),
        )
        assertEquals(
            true,
            ValidationError.AmountNotPositive in errors(expense(amount = 0)),
        )
    }

    @Test
    fun transferRules() {
        val transfer = TransactionDraft(TransactionType.TRANSFER, 0, walletId = 1, toWalletId = 2, amount = 5)
        assertEquals(emptyList<ValidationError>(), errors(transfer))
        assertEquals(listOf(ValidationError.SameWallet), errors(transfer.copy(toWalletId = 1)))
        assertEquals(listOf(ValidationError.DestinationMissing), errors(transfer.copy(toWalletId = null)))
        assertEquals(listOf(ValidationError.FeeInvalid), errors(transfer.copy(fee = -1)))
        assertEquals(listOf(ValidationError.FeeInvalid), errors(transfer.copy(fee = null)))
        assertEquals(listOf(ValidationError.WalletMissing), errors(transfer.copy(walletId = null)))
    }
}
