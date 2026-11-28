package com.pesobudget.app.domain.usecase

import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType.EXPENSE
import com.pesobudget.app.domain.model.TransactionType.INCOME
import com.pesobudget.app.domain.model.TransactionType.TRANSFER
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.LedgerEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LedgerRulesTest {
    private val expense = LedgerEntry(EXPENSE, 1, amount = 100)

    @Test
    fun archivedWalletsMayNotChangeBalance() {
        val archived = setOf(1L)
        assertEquals(setOf(1L), LedgerRules.archivedWalletsAffected(null, expense, archived))
        assertEquals(setOf(1L), LedgerRules.archivedWalletsAffected(expense, null, archived))
        assertEquals(
            setOf(1L),
            LedgerRules.archivedWalletsAffected(expense, expense.copy(amount = 101), archived),
        )
        assertEquals(
            emptySet<Long>(),
            LedgerRules.archivedWalletsAffected(expense, expense.copy(), archived),
        )
    }

    @Test
    fun feePayerChangeAffectsArchivedDestination() {
        val before = LedgerEntry(TRANSFER, 1, 2, 100, 5, FeePayer.SOURCE)
        val after = before.copy(feePayer = FeePayer.DESTINATION)
        assertEquals(setOf(2L), LedgerRules.archivedWalletsAffected(before, after, setOf(2L)))
    }

    @Test
    fun savingsWarningOnlyForNewExpensesFromSavings() {
        fun warns(original: LedgerEntry?, walletType: WalletType = WalletType.SAVINGS) =
            LedgerRules.needsSavingsWarning(EXPENSE, 1, walletType, original)

        assertTrue(warns(null))
        assertFalse(warns(null, WalletType.BANK))
        assertFalse(warns(expense))
        assertTrue(warns(expense.copy(walletId = 2)))
        assertTrue(warns(expense.copy(type = INCOME)))
        assertFalse(LedgerRules.needsSavingsWarning(INCOME, 1, WalletType.SAVINGS, null))
        assertFalse(LedgerRules.needsSavingsWarning(TRANSFER, 1, WalletType.SAVINGS, null))
    }
}
