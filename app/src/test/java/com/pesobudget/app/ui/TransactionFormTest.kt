package com.pesobudget.app.ui

import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.usecase.TransactionValidation
import com.pesobudget.app.domain.usecase.ValidationError
import com.pesobudget.app.ui.screens.addedit.TransactionForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TransactionFormTest {
    private val base = TransactionForm(
        type = TransactionType.EXPENSE, dateTime = 0, amount = "100", walletId = 1,
    ).selectCategory(0, 7)

    @Test
    fun singleLineUsesTheFullAmount() {
        val draft = base.toDraft()
        assertEquals(10_000L, draft.splits.single().amount)
        assertEquals(emptyList<ValidationError>(), TransactionValidation.validate(draft))
    }

    @Test
    fun splittingBlocksSaveUntilTheSumMatches() {
        var form = base.enableSplit().selectCategory(1, 8)
        form = form.updateSplit(0) { it.copy(amount = "60") }
        form = form.updateSplit(1) { it.copy(amount = "39.99") }
        assertEquals(
            listOf(ValidationError.SplitSumMismatch(1)),
            TransactionValidation.validate(form.toDraft()),
        )
        form = form.updateSplit(1) { it.copy(amount = "40") }
        assertEquals(emptyList<ValidationError>(), TransactionValidation.validate(form.toDraft()))
    }

    @Test
    fun changingCategoryOrTypeClearsTags() {
        val tagged = base.updateSplit(0) { it.copy(tagIds = listOf(3)) }
        assertEquals(emptyList<Long>(), tagged.selectCategory(0, 9).splits[0].tagIds)
        assertEquals(listOf(3L), tagged.selectCategory(0, 7).splits[0].tagIds)
        val income = tagged.withType(TransactionType.INCOME)
        assertNull(income.splits[0].categoryId)
        assertEquals(emptyList<Long>(), income.splits[0].tagIds)
    }

    @Test
    fun transfersHaveNoSplitsAndABlankFeeIsZero() {
        val draft = base.withType(TransactionType.TRANSFER).copy(toWalletId = 2).toDraft()
        assertEquals(emptyList<Any>(), draft.splits)
        assertEquals(0L, draft.fee)
    }
}
