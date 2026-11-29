package com.pesobudget.app.domain.money

import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType.EXPENSE
import com.pesobudget.app.domain.model.TransactionType.INCOME
import com.pesobudget.app.domain.model.TransactionType.TRANSFER
import com.pesobudget.app.domain.model.WalletType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WalletBalanceTest {
    private val a = 1L
    private val b = 2L

    private fun transfer(payer: FeePayer, amount: Long = 10_000, fee: Long = 1_500) =
        LedgerEntry(TRANSFER, a, b, amount, fee, payer)

    @Test
    fun noTransactionsGivesInitialBalance() {
        assertEquals(50_000, WalletBalance.of(a, 50_000, emptyList()))
    }

    @Test
    fun incomeAddsAndExpenseSubtracts() {
        val entries = listOf(
            LedgerEntry(INCOME, a, amount = 20_000),
            LedgerEntry(EXPENSE, a, amount = 7_525),
            LedgerEntry(INCOME, b, amount = 999),
        )
        assertEquals(62_475, WalletBalance.of(a, 50_000, entries))
        assertEquals(999, WalletBalance.of(b, 0, entries))
    }

    @Test
    fun sourcePaysFee() {
        val entries = listOf(transfer(FeePayer.SOURCE))
        assertEquals(50_000L - 10_000 - 1_500, WalletBalance.of(a, 50_000, entries))
        assertEquals(20_000L + 10_000, WalletBalance.of(b, 20_000, entries))
    }

    @Test
    fun destinationPaysFee() {
        val entries = listOf(transfer(FeePayer.DESTINATION))
        assertEquals(50_000L - 10_000, WalletBalance.of(a, 50_000, entries))
        assertEquals(20_000L + 10_000 - 1_500, WalletBalance.of(b, 20_000, entries))
    }

    @Test
    fun sourceIsTheDefaultPayer() {
        val entry = LedgerEntry(TRANSFER, a, b, amount = 100, fee = 10)
        assertEquals(-110, WalletBalance.of(a, 0, listOf(entry)))
        assertEquals(100, WalletBalance.of(b, 0, listOf(entry)))
    }

    @Test
    fun bothPayersRemoveExactlyTheFeeFromTheTotal() {
        for (payer in FeePayer.entries) {
            val entries = listOf(transfer(payer))
            val total = WalletBalance.of(a, 50_000, entries) + WalletBalance.of(b, 20_000, entries)
            assertEquals(payer.name, 68_500, total)
        }
    }

    @Test
    fun feeLargerThanAmountMayMakeDestinationNegative() {
        val entries = listOf(transfer(FeePayer.DESTINATION, amount = 100, fee = 250))
        assertEquals(-150, WalletBalance.of(b, 0, entries))
    }

    @Test
    fun mixedHistoryMatchesEachFormulaLine() {
        val entries = listOf(
            LedgerEntry(INCOME, a, amount = 100_000),
            LedgerEntry(EXPENSE, a, amount = 10_000),
            LedgerEntry(TRANSFER, a, b, 5_000, 100, FeePayer.SOURCE),
            LedgerEntry(TRANSFER, a, b, 3_000, 200, FeePayer.DESTINATION),
            LedgerEntry(TRANSFER, b, a, 2_000, 300, FeePayer.SOURCE),
            LedgerEntry(TRANSFER, b, a, 1_000, 400, FeePayer.DESTINATION),
        )
        assertEquals(
            BalanceTotals(
                income = 100_000, expense = 10_000, outSourcePays = 5_100,
                outDestinationPays = 3_000, incoming = 3_000, incomingFees = 400,
            ),
            WalletBalance.totalsFor(a, entries),
        )
        assertEquals(84_500, WalletBalance.of(a, 0, entries))
        // b: +5000 +3000 -200 -(2000+300) -1000
        assertEquals(4_500, WalletBalance.of(b, 0, entries))
    }

    @Test
    fun previewAndEditingBaselineAreInverse() {
        for (payer in FeePayer.entries) {
            val entry = transfer(payer)
            for (wallet in listOf(a, b)) {
                val after = WalletBalance.after(wallet, 40_000, entry)
                assertEquals(40_000, WalletBalance.without(wallet, after, entry))
            }
        }
    }

    @Test
    fun savingsIsExcludedFromAvailableButInNetWorth() {
        val summary = BalanceSummary.of(
            listOf(
                WalletStanding(WalletType.CASH, false, 1_000),
                WalletStanding(WalletType.CREDIT, false, -300),
                WalletStanding(WalletType.SAVINGS, false, 9_000),
                WalletStanding(WalletType.BANK, true, 5_000),
                WalletStanding(WalletType.SAVINGS, true, 7_000),
            ),
        )
        assertEquals(700, summary.available)
        assertEquals(9_000, summary.savings)
        assertEquals(9_700, summary.netWorth)
    }

    @Test
    fun savingTransferMovesMoneyOutOfAvailableAndFeeLowersNetWorth() {
        val entry = LedgerEntry(TRANSFER, a, b, 4_000, 50, FeePayer.SOURCE)
        val summary = BalanceSummary.of(
            listOf(
                WalletStanding(WalletType.BANK, false, WalletBalance.of(a, 10_000, listOf(entry))),
                WalletStanding(WalletType.SAVINGS, false, WalletBalance.of(b, 0, listOf(entry))),
            ),
        )
        assertEquals(5_950, summary.available)
        assertEquals(4_000, summary.savings)
        assertEquals(9_950, summary.netWorth)
    }

    private fun standing(type: WalletType, balance: Long, archived: Boolean = false) =
        WalletStanding(type, archived, balance)

    @Test
    fun debtLeavesAvailableAndSavingsAloneAndLowersNetWorth() {
        val assets = listOf(standing(WalletType.CASH, 100_000), standing(WalletType.SAVINGS, 50_000))
        val without = BalanceSummary.of(assets)
        val with = BalanceSummary.of(assets + standing(WalletType.DEBT, -300_000))

        assertEquals(100_000, without.available)
        assertEquals(100_000, with.available)
        assertEquals(50_000, with.savings)
        assertEquals(0, without.totalDebt)
        assertEquals(300_000, with.totalDebt)
        assertEquals(150_000, without.netWorth)
        assertEquals(150_000L - 300_000, with.netWorth)
        assertFalse(without.hasDebtWallet)
        assertTrue(with.hasDebtWallet)
    }

    @Test
    fun totalDebtNetsTheDebtWalletsAndIsNeverBelowZero() {
        val partlyOffset = BalanceSummary.of(
            listOf(standing(WalletType.DEBT, -300_000), standing(WalletType.DEBT, 100_000)),
        )
        assertEquals(200_000, partlyOffset.totalDebt)
        assertEquals(-200_000, partlyOffset.netWorth)

        val overpaid = BalanceSummary.of(
            listOf(standing(WalletType.CASH, 1_000), standing(WalletType.DEBT, 500)),
        )
        assertEquals(0, overpaid.totalDebt)
        assertEquals(1_000, overpaid.available)
        assertEquals(1_500, overpaid.netWorth)
    }

    @Test
    fun archivedDebtWalletsAreNotCounted() {
        val summary = BalanceSummary.of(
            listOf(
                standing(WalletType.CASH, 1_000),
                standing(WalletType.DEBT, -700, archived = true),
            ),
        )
        assertEquals(0, summary.totalDebt)
        assertEquals(1_000, summary.netWorth)
        assertFalse(summary.hasDebtWallet)
    }

    /** Wallet [a] is cash and wallet [b] is a debt wallet. */
    private fun cashAndDebt(cash: Long, debt: Long, entry: LedgerEntry? = null): BalanceSummary {
        val entries = listOfNotNull(entry)
        return BalanceSummary.of(
            listOf(
                standing(WalletType.CASH, WalletBalance.of(a, cash, entries)),
                standing(WalletType.DEBT, WalletBalance.of(b, debt, entries)),
            ),
        )
    }

    @Test
    fun borrowingRaisesCashAndDebtButNotNetWorth() {
        val after = cashAndDebt(0, -300_000, LedgerEntry(TRANSFER, b, a, 300_000))
        assertEquals(300_000, after.available)
        assertEquals(600_000, after.totalDebt)
        assertEquals(cashAndDebt(0, -300_000).netWorth, after.netWorth)
    }

    @Test
    fun repayingLowersCashAndDebtButNotNetWorth() {
        val after = cashAndDebt(500_000, -300_000, LedgerEntry(TRANSFER, a, b, 100_000))
        assertEquals(400_000, after.available)
        assertEquals(200_000, after.totalDebt)
        assertEquals(200_000, after.netWorth)
    }

    @Test
    fun aFeeOnABorrowOrRepaymentLowersNetWorthWhoeverPays() {
        for (payer in FeePayer.entries) {
            val borrow = cashAndDebt(0, -300_000, LedgerEntry(TRANSFER, b, a, 10_000, 250, payer))
            val repay =
                cashAndDebt(500_000, -300_000, LedgerEntry(TRANSFER, a, b, 10_000, 250, payer))
            val sourcePays = payer == FeePayer.SOURCE

            assertEquals(if (sourcePays) 10_000L else 9_750L, borrow.available)
            assertEquals(if (sourcePays) 310_250L else 310_000L, borrow.totalDebt)
            assertEquals(-300_250, borrow.netWorth)
            assertEquals(if (sourcePays) 489_750L else 490_000L, repay.available)
            assertEquals(if (sourcePays) 290_000L else 290_250L, repay.totalDebt)
            assertEquals(199_750, repay.netWorth)
        }
    }

    @Test
    fun anExpenseFromDebtAddsToTheDebtAndLeavesAvailableAlone() {
        val after = cashAndDebt(100_000, -300_000, LedgerEntry(EXPENSE, b, amount = 40_000))
        assertEquals(100_000, after.available)
        assertEquals(340_000, after.totalDebt)
        assertEquals(-240_000, after.netWorth)
    }

    @Test
    fun onlyZeroBalanceCanBeArchived() {
        assertTrue(WalletBalance.canArchive(0))
        assertFalse(WalletBalance.canArchive(1))
        assertFalse(WalletBalance.canArchive(-1))
    }

    @Test
    fun zeroingTransferPointsTheRightWay() {
        assertEquals(ZeroingTransfer(a, null, 500), WalletBalance.zeroingTransfer(a, 500))
        assertEquals(ZeroingTransfer(null, a, 500), WalletBalance.zeroingTransfer(a, -500))
        assertNull(WalletBalance.zeroingTransfer(a, 0))
    }
}
