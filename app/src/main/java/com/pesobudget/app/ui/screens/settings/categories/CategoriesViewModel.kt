package com.pesobudget.app.ui.screens.settings.categories

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.data.entity.TagEntity
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.ui.components.Loader
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface CategoryDialog {
    data class Delete(val category: CategoryEntity) : CategoryDialog
    data class InUse(val category: CategoryEntity) : CategoryDialog
    data class RenameTag(val tag: TagEntity, val error: String? = null) : CategoryDialog
    data class DeleteTag(val tag: TagEntity) : CategoryDialog
}

data class TagEntry(val categoryId: Long? = null, val text: String = "", val error: String? = null)

data class CategoriesUiState(
    val type: CategoryType,
    val categories: List<CategoryWithTags>,
    val showArchived: Boolean,
    val archivedCount: Int,
    val expandedId: Long?,
    val tagEntry: TagEntry,
    val dialog: CategoryDialog?,
)

class CategoriesViewModel(
    private val handle: SavedStateHandle,
    private val repository: CategoryRepository,
) : ViewModel() {
    private data class View(val type: CategoryType, val archived: Boolean, val expanded: Long?)

    private val tagEntry = MutableStateFlow(TagEntry())
    private val dialog = MutableStateFlow<CategoryDialog?>(null)
    private val view = MutableStateFlow(
        View(
            type = handle.get<String>("type")?.let(CategoryType::valueOf) ?: CategoryType.EXPENSE,
            archived = false,
            expanded = null,
        ),
    )

    private val loader = Loader(viewModelScope) {
        combine(repository.observeAll(), view, tagEntry, dialog) { all, view, entry, dialog ->
            val ofType = all.filter { it.category.type == view.type }
            CategoriesUiState(
                type = view.type,
                categories = ofType.filter { view.archived || !it.category.isArchived },
                showArchived = view.archived,
                archivedCount = ofType.count { it.category.isArchived },
                expandedId = view.expanded,
                tagEntry = entry,
                dialog = dialog,
            )
        }
    }
    val state = loader.state

    fun retry() = loader.retry()

    fun setType(type: CategoryType) {
        handle["type"] = type.name
        view.update { it.copy(type = type, expanded = null) }
    }

    fun setShowArchived(show: Boolean) = view.update { it.copy(archived = show) }

    fun toggleExpanded(id: Long) {
        view.update { it.copy(expanded = if (it.expanded == id) null else id) }
        tagEntry.value = TagEntry(id)
    }

    fun move(categories: List<CategoryWithTags>, id: Long, up: Boolean) {
        val ids = categories.map { it.category.id }.toMutableList()
        val from = ids.indexOf(id)
        val to = from + if (up) -1 else 1
        if (from < 0 || to !in ids.indices) return
        ids[from] = ids[to]
        ids[to] = id
        viewModelScope.launch { repository.reorder(ids) }
    }

    fun setArchived(id: Long, archived: Boolean) {
        dialog.value = null
        viewModelScope.launch { repository.setArchived(id, archived) }
    }

    /** A category with transactions can only be archived. */
    fun requestDelete(category: CategoryEntity) {
        viewModelScope.launch {
            dialog.value = if (repository.isUsed(category.id)) {
                CategoryDialog.InUse(category)
            } else {
                CategoryDialog.Delete(category)
            }
        }
    }

    fun delete(category: CategoryEntity) {
        viewModelScope.launch {
            dialog.value = when (repository.delete(category.id)) {
                is Outcome.Success -> null
                is Outcome.Failure -> CategoryDialog.InUse(category)
            }
        }
    }

    fun setTagText(text: String) = tagEntry.update { it.copy(text = text, error = null) }

    fun addTag(categoryId: Long) {
        val text = tagEntry.value.text
        viewModelScope.launch {
            tagEntry.value = when (val result = repository.addTag(categoryId, text)) {
                is Outcome.Success -> TagEntry(categoryId)
                is Outcome.Failure -> TagEntry(categoryId, text, result.error.message)
            }
        }
    }

    fun show(next: CategoryDialog?) {
        dialog.value = next
    }

    fun renameTag(tag: TagEntity, name: String) {
        viewModelScope.launch {
            dialog.value = when (val result = repository.renameTag(tag.id, name)) {
                is Outcome.Success -> null
                is Outcome.Failure -> CategoryDialog.RenameTag(tag, result.error.message)
            }
        }
    }

    fun deleteTag(tag: TagEntity) {
        dialog.value = null
        viewModelScope.launch { repository.deleteTag(tag.id) }
    }
}
