package com.pesobudget.app.domain.usecase

import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType.EXPENSE
import com.pesobudget.app.domain.model.TransactionType.INCOME
import com.pesobudget.app.domain.model.TransactionType.TRANSFER
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.LedgerEntry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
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
    fun savingsAndDebtWarnOnceForANewExpense() {
        val cases = listOf(
            WalletType.SAVINGS to SpendingWarning.SAVINGS,
            WalletType.DEBT to SpendingWarning.DEBT,
        )
        for ((walletType, warning) in cases) {
            fun warns(original: LedgerEntry?) =
                LedgerRules.spendingWarning(EXPENSE, 1, walletType, original)

            assertEquals(warning, warns(null))
            // Already confirmed when it was first saved.
            assertNull(warns(expense))
            assertEquals(warning, warns(expense.copy(walletId = 2)))
            assertEquals(warning, warns(expense.copy(type = INCOME)))
            assertNull(LedgerRules.spendingWarning(INCOME, 1, walletType, null))
            assertNull(LedgerRules.spendingWarning(TRANSFER, 1, walletType, null))
        }
    }

    @Test
    fun otherWalletsNeverWarn() {
        for (type in WalletType.entries - WalletType.SAVINGS - WalletType.DEBT) {
            assertNull(type.name, LedgerRules.spendingWarning(EXPENSE, 1, type, null))
        }
    }

    @Test
    fun newIncomeCannotGoIntoDebtButSavedIncomeStaysEditable() {
        fun allows(original: LedgerEntry?, type: WalletType = WalletType.DEBT) =
            LedgerRules.mayReceiveIncome(1, type, original)

        for (type in WalletType.entries - WalletType.DEBT) {
            assertTrue(type.name, allows(null, type))
        }
        assertFalse(allows(null))
        assertFalse(allows(expense))
        assertFalse(allows(LedgerEntry(INCOME, 2, amount = 100)))
        assertTrue(allows(LedgerEntry(INCOME, 1, amount = 100)))
    }
}
