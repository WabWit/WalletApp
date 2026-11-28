package com.pesobudget.app.domain.usecase

import org.junit.Assert.assertEquals
import org.junit.Test

class BudgetMathTest {
    private fun level(spent: Long, amount: Long = 100_000) = BudgetProgress(amount, spent).level

    @Test
    fun thresholds() {
        assertEquals(BudgetLevel.NORMAL, level(0))
        assertEquals(BudgetLevel.NORMAL, level(79_000))
        assertEquals(BudgetLevel.NORMAL, level(79_999))
        assertEquals(BudgetLevel.WARNING, level(80_000))
        assertEquals(BudgetLevel.WARNING, level(99_999))
        assertEquals(BudgetLevel.OVER, level(100_000))
        assertEquals(BudgetLevel.OVER, level(250_000))
    }

    @Test
    fun percentLabelAgreesWithColor() {
        assertEquals(79, BudgetProgress(100_000, 79_999).percent)
        assertEquals(80, BudgetProgress(100_000, 80_000).percent)
        assertEquals(99, BudgetProgress(100_000, 99_999).percent)
        assertEquals(100, BudgetProgress(100_000, 100_000).percent)
        assertEquals(33, BudgetProgress(300, 100).percent)
    }

    @Test
    fun remainingCanBeNegative() {
        assertEquals(-500, BudgetProgress(1_000, 1_500).remaining)
    }

    @Test
    fun safeToSpendReservesOnlyUnspentBudget() {
        val budgets = listOf(
            BudgetProgress(10_000, 4_000), // reserves 6,000
            BudgetProgress(5_000, 8_000), // overspent, reserves nothing
        )
        assertEquals(14_000, SafeToSpend.calculate(20_000, budgets))
    }

    @Test
    fun safeToSpendWithoutBudgetsIsAvailable() {
        assertEquals(20_000, SafeToSpend.calculate(20_000, emptyList()))
    }

    @Test
    fun safeToSpendMayBeNegative() {
        assertEquals(-7_000, SafeToSpend.calculate(3_000, listOf(BudgetProgress(10_000, 0))))
        assertEquals(-100, SafeToSpend.calculate(-100, emptyList()))
    }
}
