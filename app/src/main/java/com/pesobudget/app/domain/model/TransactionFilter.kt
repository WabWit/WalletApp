package com.pesobudget.app.domain.model

import com.pesobudget.app.domain.period.RangeSelection

/** Different kinds of filter are combined with AND; values within one kind with OR. */
data class TransactionFilter(
    val query: String = "",
    val types: Set<TransactionType> = emptySet(),
    val walletIds: Set<Long> = emptySet(),
    val categoryIds: Set<Long> = emptySet(),
    val tagIds: Set<Long> = emptySet(),
    val range: RangeSelection? = null,
    val minAmount: Long? = null,
    val maxAmount: Long? = null,
) {
    /** True when any search text or filter narrows the list. */
    val isActive: Boolean get() = this != TransactionFilter()
}
