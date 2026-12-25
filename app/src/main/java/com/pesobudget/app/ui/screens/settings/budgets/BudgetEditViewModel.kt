package com.pesobudget.app.ui.screens.settings.budgets

import android.os.Parcelable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.data.repository.BudgetInput
import com.pesobudget.app.data.repository.BudgetRepository
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.data.repository.TimeSource
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.MoneyExpression
import com.pesobudget.app.domain.period.BudgetPeriods
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.ui.components.Loader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize
import java.time.LocalDate

@Parcelize
data class BudgetForm(
    val categoryId: Long? = null,
    val amount: String = "",
    val periodType: PeriodType = PeriodType.MONTHLY,
    val length: String = "30",
    /** Epoch day of the period anchor. */
    val startDate: Long,
) : Parcelable {
    val lengthDays: Int?
        get() = length.toIntOrNull()?.takeIf { it in 1..BudgetRepository.MAX_DAYS }
}

data class BudgetEditFlags(
    val showErrors: Boolean = false,
    val saving: Boolean = false,
    val error: String? = null,
    val done: Boolean = false,
)

data class BudgetEditUiState(
    val form: BudgetForm,
    val isEditing: Boolean,
    val categories: List<CategoryWithTags>,
    /** Another budget already covering the chosen category. */
    val duplicateId: Long?,
    val currentPeriod: DateRange?,
    val flags: BudgetEditFlags,
)

class BudgetEditViewModel(
    private val handle: SavedStateHandle,
    private val budgets: BudgetRepository,
    private val categories: CategoryRepository,
    private val time: TimeSource,
) : ViewModel() {
    private val id: Long = handle["id"] ?: -1L
    private val form = handle.getStateFlow<BudgetForm?>(FORM, null)
    private val flags = MutableStateFlow(BudgetEditFlags())

    private val loader = Loader(viewModelScope) {
        combine(
            form.filterNotNull(),
            categories.observeAll(),
            budgets.observeStatuses(),
            flags,
        ) { form, allCategories, statuses, flagState ->
            val choices = allCategories.filter {
                it.category.type == CategoryType.EXPENSE &&
                    (!it.category.isArchived || it.category.id == form.categoryId)
            }
            val duplicate = statuses.firstOrNull {
                it.budget.categoryId == form.categoryId && it.budget.id != id
            }
            val length = form.lengthDays
            val period = if (form.periodType == PeriodType.CUSTOM && length == null) {
                null
            } else {
                BudgetPeriods.containing(
                    form.periodType,
                    LocalDate.ofEpochDay(form.startDate),
                    time.today().date,
                    length,
                )
            }
            BudgetEditUiState(
                form, id > 0, choices, duplicate?.budget?.id, period, flagState,
            )
        }
    }
    val state = loader.state

    init {
        viewModelScope.launch {
            val existing = if (id > 0) budgets.get(id) else null
            if (id > 0 && existing == null) {
                flags.update { it.copy(done = true) }
                handle[FORM] = form.value ?: BudgetForm(startDate = time.today().date.toEpochDay())
                return@launch
            }
            if (form.value != null) return@launch
            handle[FORM] = if (existing != null) {
                BudgetForm(
                    categoryId = existing.categoryId,
                    amount = Money.toPlain(existing.amount),
                    periodType = existing.periodType,
                    length = existing.periodLengthDays?.toString() ?: "30",
                    startDate = existing.startDate.toEpochDay(),
                )
            } else {
                // Monthly budgets start on the first of this month unless changed.
                BudgetForm(startDate = time.today().date.withDayOfMonth(1).toEpochDay())
            }
        }
    }

    fun retry() = loader.retry()

    fun edit(change: (BudgetForm) -> BudgetForm) {
        val current = form.value ?: return
        handle[FORM] = change(current)
        flags.update { it.copy(error = null) }
    }

    fun save() {
        val current = form.value ?: return
        if (flags.value.saving) return
        flags.update { it.copy(saving = true, showErrors = true, error = null) }
        viewModelScope.launch {
            val result = budgets.save(
                BudgetInput(
                    id = id.takeIf { it > 0 },
                    categoryId = current.categoryId,
                    amount = MoneyExpression.centavos(current.amount),
                    periodType = current.periodType,
                    periodLengthDays = current.lengthDays,
                    startDate = LocalDate.ofEpochDay(current.startDate),
                ),
            )
            flags.update {
                when (result) {
                    is Outcome.Success -> it.copy(done = true)
                    is Outcome.Failure -> it.copy(saving = false, error = result.error.message)
                }
            }
        }
    }

    fun delete() {
        viewModelScope.launch {
            budgets.delete(id)
            flags.update { it.copy(done = true) }
        }
    }

    private companion object {
        const val FORM = "form"
    }
}
