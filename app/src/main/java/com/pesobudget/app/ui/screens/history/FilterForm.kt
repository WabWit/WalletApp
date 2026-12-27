package com.pesobudget.app.ui.screens.history

import android.os.Parcelable
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.domain.model.FilterDateRange
import com.pesobudget.app.domain.model.HiddenFilter
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.MoneyExpression
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import kotlinx.parcelize.Parcelize
import java.time.LocalDate

/** The search text and filters as chosen on screen. Survives process death. */
@Parcelize
data class FilterForm(
    val query: String = "",
    val types: List<TransactionType> = emptyList(),
    val walletIds: List<Long> = emptyList(),
    val categoryIds: List<Long> = emptyList(),
    val tagIds: List<Long> = emptyList(),
    val preset: RangePreset? = null,
    /** Epoch days, both inclusive; used by the custom range only. */
    val customStart: Long? = null,
    val customEnd: Long? = null,
    val minAmount: String = "",
    val maxAmount: String = "",
    val hidden: HiddenFilter = HiddenFilter.ANY,
) : Parcelable {

    fun toFilter() = TransactionFilter(
        searchQuery = query.trim(),
        types = types.toSet(),
        walletIds = walletIds.toSet(),
        categoryIds = categoryIds.toSet(),
        tagIds = tagIds.toSet(),
        dateRange = FilterDateRange.of(
            preset?.let {
                RangeSelection(
                    it,
                    customStart?.let(LocalDate::ofEpochDay),
                    customEnd?.let(LocalDate::ofEpochDay),
                )
            },
        ),
        amountMin = MoneyExpression.centavos(minAmount),
        amountMax = MoneyExpression.centavos(maxAmount),
        hidden = hidden,
    )

    /** How many filters, not counting search text, are narrowing the list. */
    val filterCount: Int
        get() = types.size + walletIds.size + categoryIds.size + tagIds.size +
            listOfNotNull(
                preset,
                MoneyExpression.centavos(minAmount),
                MoneyExpression.centavos(maxAmount),
                hidden.takeIf { it != HiddenFilter.ANY },
            ).size

    val amountRangeIsEmpty: Boolean
        get() {
            val min = MoneyExpression.centavos(minAmount) ?: return false
            val max = MoneyExpression.centavos(maxAmount) ?: return false
            return min > max
        }

    fun toggleType(type: TransactionType) = copy(types = types.toggle(type))

    fun toggleWallet(id: Long) = copy(walletIds = walletIds.toggle(id))

    /** Narrowing categories also drops selected tags that belong to other categories. */
    fun toggleCategory(id: Long, categories: List<CategoryWithTags>): FilterForm {
        val next = categoryIds.toggle(id)
        if (next.isEmpty()) return copy(categoryIds = next)
        val allowed = categories.filter { it.category.id in next }
            .flatMap { it.tags }
            .map { it.id }
            .toSet()
        return copy(categoryIds = next, tagIds = tagIds.filter { it in allowed })
    }

    fun toggleTag(id: Long) = copy(tagIds = tagIds.toggle(id))

    fun withPreset(next: RangePreset?, today: LocalDate): FilterForm = when (next) {
        RangePreset.CUSTOM -> copy(
            preset = next,
            customStart = customStart ?: today.withDayOfMonth(1).toEpochDay(),
            customEnd = customEnd ?: today.toEpochDay(),
        )
        else -> copy(preset = next, customStart = null, customEnd = null)
    }

    /** Removes every filter but keeps the search text. */
    fun clearFilters() = FilterForm(query = query)

    private fun <T> List<T>.toggle(value: T): List<T> =
        if (value in this) this - value else this + value

    companion object {
        /** The form that shows [filter]: what History keeps in DataStore, as typed on screen. */
        fun of(filter: TransactionFilter): FilterForm {
            val selection = filter.dateRange.selection()
            return FilterForm(
                query = filter.searchQuery,
                types = filter.types.sortedBy { it.ordinal },
                walletIds = filter.walletIds.sorted(),
                categoryIds = filter.categoryIds.sorted(),
                tagIds = filter.tagIds.sorted(),
                preset = selection?.preset,
                customStart = selection?.customStart?.takeIf { selection.preset == RangePreset.CUSTOM }
                    ?.toEpochDay(),
                customEnd = selection?.customEnd?.takeIf { selection.preset == RangePreset.CUSTOM }
                    ?.toEpochDay(),
                minAmount = filter.amountMin?.let(Money::toPlain).orEmpty(),
                maxAmount = filter.amountMax?.let(Money::toPlain).orEmpty(),
                hidden = filter.hidden,
            )
        }
    }
}
