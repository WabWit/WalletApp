package com.pesobudget.app.data.repository

import androidx.room.withTransaction
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.data.entity.TagEntity
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.usecase.NameRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

data class CategoryInput(
    val name: String,
    val type: CategoryType,
    val icon: String,
    val color: Long,
)

class CategoryRepository(private val db: AppDatabase) {
    private val dao = db.categoryDao()
    private val tags = db.tagDao()

    /** All categories, archived included, each with its own tags in name order. */
    fun observeAll(): Flow<List<CategoryWithTags>> = dao.observeAllWithTags().map { list ->
        list.map { item -> item.copy(tags = item.tags.sortedBy { it.name.lowercase() }) }
    }

    suspend fun get(id: Long): CategoryEntity? = dao.getById(id)

    suspend fun create(input: CategoryInput): Outcome<Long> = db.withTransaction {
        val name = NameRules.normalize(input.name)
        checkName(input.type, name, ownId = null)?.let { return@withTransaction it }
        Outcome.Success(
            dao.insert(
                CategoryEntity(
                    name = name,
                    type = input.type,
                    icon = input.icon,
                    color = input.color,
                    sortOrder = dao.nextSortOrder(input.type),
                ),
            ),
        )
    }

    /** The type is fixed once created, because existing transactions depend on it. */
    suspend fun update(id: Long, input: CategoryInput): Outcome<Long> = db.withTransaction {
        val existing = dao.getById(id)
            ?: return@withTransaction invalid("This category no longer exists.")
        val name = NameRules.normalize(input.name)
        checkName(existing.type, name, ownId = id)?.let { return@withTransaction it }
        dao.update(existing.copy(name = name, icon = input.icon, color = input.color))
        Outcome.Success(id)
    }

    suspend fun setArchived(id: Long, archived: Boolean) = dao.setArchived(id, archived)

    suspend fun isUsed(id: Long): Boolean = dao.splitCount(id) > 0

    /**
     * Only categories without any transaction or preset can be removed; their tags go with
     * them.
     */
    suspend fun delete(id: Long): Outcome<Unit> = db.withTransaction {
        if (dao.splitCount(id) > 0) {
            Outcome.Failure(AppError.CategoryInUse)
        } else {
            val preset = db.presetDao().firstNameUsingCategory(id)
            if (preset != null) {
                Outcome.Failure(AppError.UsedByPreset(preset))
            } else {
                dao.delete(id)
                Outcome.Success(Unit)
            }
        }
    }

    suspend fun reorder(orderedIds: List<Long>) = db.withTransaction {
        orderedIds.forEachIndexed { index, id -> dao.setSortOrder(id, index) }
    }

    suspend fun addTag(categoryId: Long, rawName: String): Outcome<Long> = db.withTransaction {
        val name = NameRules.normalize(rawName)
        checkTag(categoryId, name, ownId = null)?.let { return@withTransaction it }
        Outcome.Success(tags.insert(TagEntity(categoryId = categoryId, name = name)))
    }

    suspend fun renameTag(id: Long, rawName: String): Outcome<Long> = db.withTransaction {
        val tag = tags.getById(id) ?: return@withTransaction invalid("This tag no longer exists.")
        val name = NameRules.normalize(rawName)
        checkTag(tag.categoryId, name, ownId = id)?.let { return@withTransaction it }
        tags.update(tag.copy(name = name))
        Outcome.Success(id)
    }

    suspend fun deleteTag(id: Long) = tags.delete(id)

    private suspend fun checkName(type: CategoryType, name: String, ownId: Long?): Outcome.Failure? {
        if (name.isEmpty()) return invalid("Enter a category name.")
        val clash = dao.findByName(type, name)
        return if (clash != null && clash.id != ownId) {
            invalid("A category named “${clash.name}” already exists.")
        } else {
            null
        }
    }

    private suspend fun checkTag(categoryId: Long, name: String, ownId: Long?): Outcome.Failure? {
        if (name.isEmpty()) return invalid("Enter a tag name.")
        if (NameRules.TAG_SEPARATOR in name) return invalid("A tag cannot contain “|”.")
        val clash = tags.findByName(categoryId, name)
        return if (clash != null && clash.id != ownId) {
            invalid("This category already has the tag “${clash.name}”.")
        } else {
            null
        }
    }

    private fun invalid(message: String) = Outcome.Failure(AppError.Invalid(message))
}
