package com.pesobudget.app.domain.usecase

/**
 * How pickers order wallets, categories, tags and presets: the most recently used first, then
 * those never used, each group by name without regard to case. Choosing something does not move
 * it; only saving a transaction that uses it does.
 */
object Recency {
    fun <T> order(items: List<T>, lastUsedAt: (T) -> Long?, name: (T) -> String): List<T> =
        items.sortedWith(
            compareBy<T, Long?>(nullsLast(reverseOrder<Long>())) { lastUsedAt(it) }
                .thenBy(String.CASE_INSENSITIVE_ORDER) { name(it) },
        )
}
