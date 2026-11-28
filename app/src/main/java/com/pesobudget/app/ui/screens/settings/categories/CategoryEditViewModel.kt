package com.pesobudget.app.ui.screens.settings.categories

import android.os.Parcelable
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.CategoryInput
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.ui.components.IconCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.parcelize.Parcelize

@Parcelize
data class CategoryForm(
    val name: String = "",
    val type: CategoryType = CategoryType.EXPENSE,
    val color: Long = IconCatalog.colors.first(),
    val icon: String = "category",
) : Parcelable

data class CategoryEditUiState(
    val loading: Boolean = true,
    val isEditing: Boolean = false,
    val form: CategoryForm = CategoryForm(),
    val error: String? = null,
    val done: Boolean = false,
)

class CategoryEditViewModel(
    private val handle: SavedStateHandle,
    private val repository: CategoryRepository,
) : ViewModel() {
    private val id: Long = handle["id"] ?: -1L
    private val mutable = MutableStateFlow(CategoryEditUiState(isEditing = id > 0))
    val state = mutable.asStateFlow()
    private var saving = false

    init {
        viewModelScope.launch {
            val existing = if (id > 0) repository.get(id) else null
            if (id > 0 && existing == null) {
                mutable.update { it.copy(done = true) }
                return@launch
            }
            val type = handle.get<String>("type")?.let(CategoryType::valueOf)
                ?: CategoryType.EXPENSE
            val form = handle.get<CategoryForm>(FORM)
                ?: existing?.let { CategoryForm(it.name, it.type, it.color, it.icon) }
                ?: CategoryForm(type = type)
            mutable.update { it.copy(loading = false, form = form) }
        }
    }

    fun setForm(form: CategoryForm) {
        handle[FORM] = form
        mutable.update { it.copy(form = form, error = null) }
    }

    fun save() {
        if (saving) return
        saving = true
        val form = state.value.form
        val input = CategoryInput(form.name, form.type, form.icon, form.color)
        viewModelScope.launch {
            val result = if (id > 0) repository.update(id, input) else repository.create(input)
            saving = false
            mutable.update {
                when (result) {
                    is Outcome.Success -> it.copy(done = true)
                    is Outcome.Failure -> it.copy(error = result.error.message)
                }
            }
        }
    }

    private companion object {
        const val FORM = "form"
    }
}
