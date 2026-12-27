package com.pesobudget.app.data.dao

import com.pesobudget.app.domain.model.EffectiveRange
import com.pesobudget.app.domain.model.HiddenFilter
import com.pesobudget.app.domain.model.TransactionFilter
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** A piece of a WHERE clause with the values it binds, in order. Empty SQL means "no condition". */
class SqlPart(val sql: String, val args: List<Any>)

/**
 * One filter, in the three shapes the two tabs need. All three mean the same thing and are built
 * together, so no tab can read a filter differently from the other:
 *
 * - [transaction]: whole transactions, as History lists them grouped (`t` is the transaction).
 * - [split]: one split at a time, as Statistics adds up and as History lists them expanded (`t`
 *   is the transaction, `s` its split).
 * - [transfer]: transfers, which have no splits, judged on their own columns (`t`).
 */
class FilterSql(val transaction: SqlPart, val split: SqlPart, val transfer: SqlPart)

/**
 * Turns [filter] into parameterised SQL conditions; user text is only ever bound. With
 * [ignoreDateRange] the date range is left out whatever [range] is: Statistics compares a
 * window with the one before it, so it applies the other filters to each and sets the dates
 * itself. Otherwise [range], the date range resolved by the caller, is applied if there is one.
 */
fun buildFilterQuery(
    filter: TransactionFilter,
    ignoreDateRange: Boolean = false,
    range: EffectiveRange? = null,
): FilterSql {
    val window = range.takeUnless { ignoreDateRange }
    return FilterSql(
        transaction = FilterQuery.transactionPart(filter, window),
        split = FilterQuery.splitPart(filter, window),
        transfer = FilterQuery.transferPart(filter, window),
    )
}

object FilterQuery {
    /** The date range of [filter] for a list of days, as of [today]; null for any time. */
    fun rangeOf(
        filter: TransactionFilter,
        today: LocalDate,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
    ): EffectiveRange? = filter.dateRange.selection()?.resolve(today, firstDayOfWeek)?.let {
        EffectiveRange(it.startMillis(zone), it.endMillisExclusive(zone))
    }

    private fun marks(count: Int) = List(count) { "?" }.joinToString(",")

    private fun part(clauses: List<String>, args: List<Any>) =
        SqlPart(clauses.joinToString(" AND "), args)

    fun transactionPart(filter: TransactionFilter, window: EffectiveRange?): SqlPart {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<Any>()

        if (filter.types.isNotEmpty()) {
            clauses += "t.type IN (${marks(filter.types.size)})"
            args.addAll(filter.types.map { it.name })
        }
        if (filter.walletIds.isNotEmpty()) {
            val list = marks(filter.walletIds.size)
            clauses += "(t.walletId IN ($list) OR t.toWalletId IN ($list) OR EXISTS " +
                "(SELECT 1 FROM transaction_splits s WHERE s.transactionId = t.id " +
                "AND s.walletId IN ($list)))"
            repeat(3) { args.addAll(filter.walletIds) }
        }
        if (filter.categoryIds.isNotEmpty()) {
            clauses += "EXISTS (SELECT 1 FROM transaction_splits s WHERE s.transactionId = t.id " +
                "AND s.categoryId IN (${marks(filter.categoryIds.size)}))"
            args.addAll(filter.categoryIds)
        }
        if (filter.tagIds.isNotEmpty()) {
            clauses += "EXISTS (SELECT 1 FROM transaction_splits s " +
                "INNER JOIN split_tag_cross_ref x ON x.splitId = s.id " +
                "WHERE s.transactionId = t.id AND x.tagId IN (${marks(filter.tagIds.size)}))"
            args.addAll(filter.tagIds)
        }
        window?.let {
            clauses += "t.dateTime >= ? AND t.dateTime < ?"
            args.add(it.startMillis)
            args.add(it.endMillisExclusive)
        }
        filter.amountMin?.let {
            clauses += "t.amount >= ?"
            args.add(it)
        }
        filter.amountMax?.let {
            clauses += "t.amount <= ?"
            args.add(it)
        }

        when (filter.hidden) {
            HiddenFilter.ANY -> Unit
            // Hidden: some split is hidden. Shown: none is, so the two never overlap.
            HiddenFilter.ONLY_HIDDEN -> clauses += "EXISTS (SELECT 1 FROM transaction_splits h " +
                "WHERE h.transactionId = t.id AND h.excludedFromStatistics = 1)"
            HiddenFilter.ONLY_SHOWN -> clauses += "NOT EXISTS (SELECT 1 FROM transaction_splits h " +
                "WHERE h.transactionId = t.id AND h.excludedFromStatistics = 1)"
        }

        val text = filter.searchText
        if (text.isNotEmpty()) {
            val any = mutableListOf<String>()
            val pattern = TransactionQuery.likePattern(text)

            fun like(clause: String, value: String = pattern) {
                any += clause
                args.add(value)
            }

            like("t.note LIKE ? ESCAPE '\\'")
            like(
                "EXISTS (SELECT 1 FROM transaction_splits s " +
                    "WHERE s.transactionId = t.id AND s.note LIKE ? ESCAPE '\\')",
            )
            like(
                "EXISTS (SELECT 1 FROM transaction_splits s " +
                    "INNER JOIN categories c ON c.id = s.categoryId " +
                    "WHERE s.transactionId = t.id AND c.name LIKE ? ESCAPE '\\')",
            )
            like(
                "EXISTS (SELECT 1 FROM transaction_splits s " +
                    "INNER JOIN split_tag_cross_ref x ON x.splitId = s.id " +
                    "INNER JOIN tags g ON g.id = x.tagId " +
                    "WHERE s.transactionId = t.id AND g.name LIKE ? ESCAPE '\\')",
            )
            like(
                "EXISTS (SELECT 1 FROM wallets w " +
                    "WHERE (w.id = t.walletId OR w.id = t.toWalletId) " +
                    "AND w.name LIKE ? ESCAPE '\\')",
            )
            like(
                "EXISTS (SELECT 1 FROM transaction_splits s " +
                    "INNER JOIN wallets w ON w.id = s.walletId " +
                    "WHERE s.transactionId = t.id AND w.name LIKE ? ESCAPE '\\')",
            )

            // "₱1,234.5" searches amounts as the plain text 1234.5.
            TransactionQuery.amountDigits(text)?.let { digits ->
                like("printf('%d.%02d', t.amount / 100, t.amount % 100) LIKE ?", "%$digits%")
                like(
                    "EXISTS (SELECT 1 FROM transaction_splits s WHERE s.transactionId = t.id " +
                        "AND printf('%d.%02d', s.amount / 100, s.amount % 100) LIKE ?)",
                    "%$digits%",
                )
            }
            clauses += any.joinToString(" OR ", "(", ")")
        }
        return part(clauses, args)
    }

    fun splitPart(filter: TransactionFilter, window: EffectiveRange?): SqlPart {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<Any>()

        if (filter.types.isNotEmpty()) {
            clauses += "t.type IN (${marks(filter.types.size)})"
            args.addAll(filter.types.map { it.name })
        }
        if (filter.walletIds.isNotEmpty()) {
            clauses += "s.walletId IN (${marks(filter.walletIds.size)})"
            args.addAll(filter.walletIds)
        }
        if (filter.categoryIds.isNotEmpty()) {
            clauses += "s.categoryId IN (${marks(filter.categoryIds.size)})"
            args.addAll(filter.categoryIds)
        }
        if (filter.tagIds.isNotEmpty()) {
            clauses += "EXISTS (SELECT 1 FROM split_tag_cross_ref x " +
                "WHERE x.splitId = s.id AND x.tagId IN (${marks(filter.tagIds.size)}))"
            args.addAll(filter.tagIds)
        }
        window?.let {
            clauses += "t.dateTime >= ? AND t.dateTime < ?"
            args.add(it.startMillis)
            args.add(it.endMillisExclusive)
        }
        filter.amountMin?.let {
            clauses += "s.amount >= ?"
            args.add(it)
        }
        filter.amountMax?.let {
            clauses += "s.amount <= ?"
            args.add(it)
        }
        when (filter.hidden) {
            HiddenFilter.ANY -> Unit
            HiddenFilter.ONLY_HIDDEN -> clauses += "s.excludedFromStatistics = 1"
            HiddenFilter.ONLY_SHOWN -> clauses += "s.excludedFromStatistics = 0"
        }

        val text = filter.searchText
        if (text.isNotEmpty()) {
            val pattern = TransactionQuery.likePattern(text)
            val any = mutableListOf(
                "t.note LIKE ? ESCAPE '\\'",
                "s.note LIKE ? ESCAPE '\\'",
                "EXISTS (SELECT 1 FROM categories c WHERE c.id = s.categoryId " +
                    "AND c.name LIKE ? ESCAPE '\\')",
                "EXISTS (SELECT 1 FROM split_tag_cross_ref x " +
                    "INNER JOIN tags g ON g.id = x.tagId " +
                    "WHERE x.splitId = s.id AND g.name LIKE ? ESCAPE '\\')",
                "EXISTS (SELECT 1 FROM wallets w WHERE w.id = s.walletId " +
                    "AND w.name LIKE ? ESCAPE '\\')",
            )
            repeat(any.size) { args.add(pattern) }
            TransactionQuery.amountDigits(text)?.let {
                any += "printf('%d.%02d', s.amount / 100, s.amount % 100) LIKE ?"
                args.add("%$it%")
            }
            clauses += any.joinToString(" OR ", "(", ")")
        }
        return part(clauses, args)
    }

    fun transferPart(filter: TransactionFilter, window: EffectiveRange?): SqlPart {
        val clauses = mutableListOf<String>()
        val args = mutableListOf<Any>()

        // Categories, tags and the hide flag belong to splits, which a transfer does not have.
        if (filter.categoryIds.isNotEmpty() || filter.tagIds.isNotEmpty() ||
            filter.hidden == HiddenFilter.ONLY_HIDDEN
        ) {
            clauses += "1 = 0"
        }
        if (filter.types.isNotEmpty()) {
            clauses += "t.type IN (${marks(filter.types.size)})"
            args.addAll(filter.types.map { it.name })
        }
        if (filter.walletIds.isNotEmpty()) {
            val list = marks(filter.walletIds.size)
            clauses += "(t.walletId IN ($list) OR t.toWalletId IN ($list))"
            repeat(2) { args.addAll(filter.walletIds) }
        }
        window?.let {
            clauses += "t.dateTime >= ? AND t.dateTime < ?"
            args.add(it.startMillis)
            args.add(it.endMillisExclusive)
        }
        filter.amountMin?.let {
            clauses += "t.amount >= ?"
            args.add(it)
        }
        filter.amountMax?.let {
            clauses += "t.amount <= ?"
            args.add(it)
        }

        val text = filter.searchText
        if (text.isNotEmpty()) {
            val pattern = TransactionQuery.likePattern(text)
            val any = mutableListOf(
                "t.note LIKE ? ESCAPE '\\'",
                "EXISTS (SELECT 1 FROM wallets w WHERE (w.id = t.walletId OR w.id = t.toWalletId) " +
                    "AND w.name LIKE ? ESCAPE '\\')",
            )
            repeat(any.size) { args.add(pattern) }
            TransactionQuery.amountDigits(text)?.let {
                any += "printf('%d.%02d', t.amount / 100, t.amount % 100) LIKE ?"
                args.add("%$it%")
            }
            clauses += any.joinToString(" OR ", "(", ")")
        }
        return part(clauses, args)
    }
}
