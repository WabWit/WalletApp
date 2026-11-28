package com.pesobudget.app.data.entity

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.pesobudget.app.domain.model.PeriodType
import java.time.LocalDate

/** One budget per category. Only expense categories may have one. */
@Entity(
    tableName = "budgets",
    foreignKeys = [
        ForeignKey(
            entity = CategoryEntity::class,
            parentColumns = ["id"],
            childColumns = ["categoryId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
    indices = [Index(value = ["categoryId"], unique = true)],
)
data class BudgetEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val categoryId: Long,
    val amount: Long,
    val periodType: PeriodType,
    /** Used by [PeriodType.CUSTOM] only. */
    val periodLengthDays: Int? = null,
    val startDate: LocalDate,
    val isActive: Boolean = true,
    val createdAt: Long,
)
