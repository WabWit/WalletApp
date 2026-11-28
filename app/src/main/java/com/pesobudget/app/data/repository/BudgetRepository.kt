package com.pesobudget.app.data.repository

import androidx.room.withTransaction
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.BudgetEntity
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.period.BudgetPeriods
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.usecase.BudgetProgress
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/** A budget measured against the period that contains today. */
data class BudgetStatus(
    val budget: BudgetEntity,
    val category: CategoryEntity,
    val period: DateRange,
    val progress: BudgetProgress,
)

data class BudgetInput(
    val id: Long? = null,
    val categoryId: Long?,
    val amount: Long?,
    val periodType: PeriodType,
    val periodLengthDays: Int? = null,
    val startDate: LocalDate,
)

class BudgetRepository(private val db: AppDatabase, private val time: TimeSource) {
    private val dao = db.budgetDao()

    /** Every budget, active or not. Updates with the ledger, the budgets and the date. */
    @OptIn(ExperimentalCoroutinesApi::class)
    fun observeStatuses(): Flow<List<BudgetStatus>> =
        combine(dao.observeAll(), time.todayFlow()) { budgets, today -> budgets to today }
            .flatMapLatest { (budgets, today) ->
                if (budgets.isEmpty()) return@flatMapLatest flowOf(emptyList<BudgetStatus>())
                val statuses = budgets.map { (budget, category) ->
                    val period = BudgetPeriods.containing(
                        budget.periodType, budget.startDate, today.date, budget.periodLengthDays,
                    )
                    dao.observeSpent(
                        budget.categoryId,
                        period.startMillis(today.zone),
                        period.endMillisExclusive(today.zone),
                    ).map { spent ->
                        BudgetStatus(budget, category, period, BudgetProgress(budget.amount, spent))
                    }
                }
                combine(statuses) { it.toList() }
            }

    suspend fun get(id: Long): BudgetEntity? = dao.getById(id)

    suspend fun findByCategory(categoryId: Long): BudgetEntity? = dao.findByCategory(categoryId)

    suspend fun save(input: BudgetInput): Outcome<Long> = db.withTransaction {
        val categoryId = input.categoryId
            ?: return@withTransaction invalid("Choose a category.")
        val amount = input.amount
        if (amount == null || amount <= 0 || amount > Money.MAX_CENTAVOS) {
            return@withTransaction invalid("Enter an amount greater than zero.")
        }
        val length = input.periodLengthDays.takeIf { input.periodType == PeriodType.CUSTOM }
        if (input.periodType == PeriodType.CUSTOM && (length == null || length !in 1..MAX_DAYS)) {
            return@withTransaction invalid("Enter a length from 1 to $MAX_DAYS days.")
        }
        val category = db.categoryDao().getById(categoryId)
        if (category == null || category.type != CategoryType.EXPENSE) {
            return@withTransaction invalid("Budgets apply to expense categories only.")
        }
        val clash = dao.findByCategory(categoryId)
        if (clash != null && clash.id != input.id) {
            return@withTransaction Outcome.Failure(AppError.DuplicateBudget(clash.id))
        }
        val existing = input.id?.let {
            dao.getById(it) ?: return@withTransaction invalid("This budget no longer exists.")
        }
        val budget = BudgetEntity(
            id = existing?.id ?: 0,
            categoryId = categoryId,
            amount = amount,
            periodType = input.periodType,
            periodLengthDays = length,
            startDate = input.startDate,
            isActive = existing?.isActive ?: true,
            createdAt = existing?.createdAt ?: time.nowMillis(),
        )
        if (existing == null) {
            Outcome.Success(dao.insert(budget))
        } else {
            dao.update(budget)
            Outcome.Success(budget.id)
        }
    }

    suspend fun setActive(id: Long, active: Boolean) = dao.setActive(id, active)

    suspend fun delete(id: Long) = dao.delete(id)

    private fun invalid(message: String) = Outcome.Failure(AppError.Invalid(message))

    companion object {
        const val MAX_DAYS = 3650
    }
}
