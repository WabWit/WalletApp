package com.pesobudget.app.data.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.pesobudget.app.data.entity.BudgetEntity
import com.pesobudget.app.data.entity.BudgetWithCategory
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetDao {
    @Transaction
    @Query(
        """
        SELECT budgets.* FROM budgets
        INNER JOIN categories ON categories.id = budgets.categoryId
        ORDER BY categories.sortOrder, categories.id
        """,
    )
    fun observeAll(): Flow<List<BudgetWithCategory>>

    @Query("SELECT * FROM budgets WHERE id = :id")
    suspend fun getById(id: Long): BudgetEntity?

    @Query("SELECT * FROM budgets WHERE categoryId = :categoryId LIMIT 1")
    suspend fun findByCategory(categoryId: Long): BudgetEntity?

    @Insert
    suspend fun insert(budget: BudgetEntity): Long

    @Update
    suspend fun update(budget: BudgetEntity)

    @Query("UPDATE budgets SET isActive = :active WHERE id = :id")
    suspend fun setActive(id: Long, active: Boolean)

    @Query("DELETE FROM budgets WHERE id = :id")
    suspend fun delete(id: Long)

    /** Expense split amounts for a category in `[start, end)`. Transfers never count. */
    @Query(
        """
        SELECT COALESCE(SUM(s.amount), 0) FROM transaction_splits s
        INNER JOIN transactions t ON t.id = s.transactionId
        WHERE t.type = 'EXPENSE' AND s.categoryId = :categoryId
          AND t.dateTime >= :start AND t.dateTime < :end
        """,
    )
    fun observeSpent(categoryId: Long, start: Long, end: Long): Flow<Long>
}
