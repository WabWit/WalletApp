package com.pesobudget.app.ui

import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.data.entity.TagEntity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.HiddenFilter
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.ui.screens.history.FilterForm
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class FilterFormTest {
    private fun category(id: Long, vararg tags: Long) = CategoryWithTags(
        CategoryEntity(
            id = id, name = "c$id", type = CategoryType.EXPENSE, icon = "category", color = 0,
        ),
        tags.map { TagEntity(id = it, categoryId = id, name = "t$it") },
    )

    private val categories = listOf(category(1, 10), category(2, 20))
    private val today = LocalDate.of(2026, 11, 28)

    @Test
    fun anEmptyFormIsNotAFilter() {
        assertFalse(FilterForm().toFilter().isActive)
        assertEquals(TransactionFilter(), FilterForm(query = "  ").toFilter())
        assertEquals(0, FilterForm(query = "rice").filterCount)
    }

    @Test
    fun everyChoiceReachesTheFilter() {
        val form = FilterForm(
            query = " rice ", minAmount = "1", maxAmount = "2.50",
            hidden = HiddenFilter.ONLY_HIDDEN,
        )
            .toggleType(TransactionType.EXPENSE)
            .toggleWallet(4)
            .toggleCategory(1, categories)
            .toggleTag(10)
            .withPreset(RangePreset.CUSTOM, today)
        val filter = form.toFilter()
        assertEquals("rice", filter.searchQuery)
        assertEquals(setOf(TransactionType.EXPENSE), filter.types)
        assertEquals(setOf(4L), filter.walletIds)
        assertEquals(setOf(1L), filter.categoryIds)
        assertEquals(setOf(10L), filter.tagIds)
        assertEquals(LocalDate.of(2026, 11, 1), filter.dateRange.selection()?.customStart)
        assertEquals(today, filter.dateRange.selection()?.customEnd)
        assertEquals(100L, filter.amountMin)
        assertEquals(250L, filter.amountMax)
        assertEquals(HiddenFilter.ONLY_HIDDEN, filter.hidden)
        assertEquals(8, form.filterCount)
    }

    @Test
    fun narrowingCategoriesDropsForeignTags() {
        val form = FilterForm().toggleTag(10).toggleTag(20).toggleCategory(1, categories)
        assertEquals(listOf(10L), form.tagIds)
    }

    @Test
    fun clearingKeepsTheSearchAndInvertedAmountsAreFlagged() {
        val form = FilterForm(query = "a", minAmount = "5", maxAmount = "1")
        assertTrue(form.amountRangeIsEmpty)
        assertEquals(FilterForm(query = "a"), form.clearFilters())
    }
}
