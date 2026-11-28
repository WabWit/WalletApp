package com.pesobudget.app.domain.usecase

import java.math.BigInteger

/** Visual state of a budget: neutral/green, amber, or red. */
enum class BudgetLevel { NORMAL, WARNING, OVER }

data class BudgetProgress(val amount: Long, val spent: Long) {
    init {
        require(amount > 0) { "Budget amount must be positive" }
        require(spent >= 0) { "Spent cannot be negative" }
    }

    val remaining: Long get() = amount - spent

    /** Whole percent used, rounded down so the label never reaches a threshold early. */
    val percent: Long
        get() = BigInteger.valueOf(spent)
            .multiply(BigInteger.valueOf(100))
            .divide(BigInteger.valueOf(amount))
            .toLong()

    val level: BudgetLevel
        get() = when {
            spent >= amount -> BudgetLevel.OVER
            percent >= 80 -> BudgetLevel.WARNING
            else -> BudgetLevel.NORMAL
        }
}

object SafeToSpend {
    /**
     * Available balance minus what is still reserved by active budgets. Overspent budgets
     * reserve nothing. The result may be negative and is never clamped.
     */
    fun calculate(availableBalance: Long, activeBudgets: Iterable<BudgetProgress>): Long =
        availableBalance - activeBudgets.sumOf { maxOf(0L, it.remaining) }
}
