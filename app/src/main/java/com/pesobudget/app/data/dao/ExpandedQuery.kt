package com.pesobudget.app.data.dao

import androidx.sqlite.db.SimpleSQLiteQuery
import com.pesobudget.app.domain.model.HiddenFilter
import com.pesobudget.app.domain.model.TransactionFilter
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/**
 * The SQL of History when every split is a row of its own. Where [TransactionQuery] narrows
 * whole transactions, every condition here applies to one split at a time: a transaction is in
 * the list when some single split satisfies all of them, and only the splits that do are shown.
 * A transfer has no splits, so it is judged on its own columns, and a category, tag or
 * "hidden" filter, which are about splits, leaves it out.
 *
 * In the SQL, `t` is the transaction and `s` its split.
 */
object ExpandedQuery {
    private class Part(val sql: String, val args: List<Any>)

    /** Transactions having a split that matches, or a transfer that does, in list order. */
    fun rows(
        filter: TransactionFilter,
        today: LocalDate,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
    ): SimpleSQLiteQuery {
        val window = window(filter, today, zone, firstDayOfWeek)
        val split = splitPart(filter, window)
        val transfer = transferPart(filter, window)
        return SimpleSQLiteQuery(
            "SELECT t.* FROM transactions t WHERE (EXISTS (SELECT 1 FROM transaction_splits s " +
                "WHERE s.transactionId = t.id AND ${split.sql}) " +
                "OR (t.type = 'TRANSFER' AND ${transfer.sql})) " +
                "ORDER BY t.dateTime DESC, t.id DESC",
            (split.args + transfer.args).toTypedArray(),
        )
    }

    /** The splits of [transactionId] that match, in the order they were entered. */
    fun matchingSplitIds(
        filter: TransactionFilter,
        transactionId: Long,
        today: LocalDate,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
    ): SimpleSQLiteQuery {
        val split = splitPart(filter, window(filter, today, zone, firstDayOfWeek))
        return SimpleSQLiteQuery(
            "SELECT s.id FROM transaction_splits s INNER JOIN transactions t " +
                "ON t.id = s.transactionId WHERE t.id = ? AND ${split.sql} " +
                "ORDER BY s.sortOrder, s.id",
            (listOf<Any>(transactionId) + split.args).toTypedArray(),
        )
    }

    /**
     * What the rows add up to per day: each matching split once, with its own amount, and the
     * matching transfers, which add nothing but still make their day.
     */
    fun amounts(
        filter: TransactionFilter,
        today: LocalDate,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
    ): SimpleSQLiteQuery {
        val window = window(filter, today, zone, firstDayOfWeek)
        val split = splitPart(filter, window)
        val transfer = transferPart(filter, window)
        return SimpleSQLiteQuery(
            "SELECT t.dateTime AS dateTime, t.type AS type, s.amount AS amount " +
                "FROM transaction_splits s INNER JOIN transactions t ON t.id = s.transactionId " +
                "WHERE ${split.sql} " +
                "UNION ALL " +
                "SELECT t.dateTime AS dateTime, t.type AS type, t.amount AS amount " +
                "FROM transactions t WHERE t.type = 'TRANSFER' AND ${transfer.sql}",
            (split.args + transfer.args).toTypedArray(),
        )
    }

    private fun window(
        filter: TransactionFilter,
        today: LocalDate,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
    ): Pair<Long, Long>? = filter.range?.resolve(today, firstDayOfWeek)?.let {
        it.startMillis(zone) to it.endMillisExclusive(zone)
    }

    private fun marks(count: Int) = List(count) { "?" }.joinToString(",")

    private fun splitPart(filter: TransactionFilter, window: Pair<Long, Long>?): Part {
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
        window?.let { (start, end) ->
            clauses += "t.dateTime >= ? AND t.dateTime < ?"
            args.add(start)
            args.add(end)
        }
        filter.minAmount?.let {
            clauses += "s.amount >= ?"
            args.add(it)
        }
        filter.maxAmount?.let {
            clauses += "s.amount <= ?"
            args.add(it)
        }
        when (filter.hidden) {
            HiddenFilter.ANY -> Unit
            HiddenFilter.ONLY_HIDDEN -> clauses += "s.excludedFromStatistics = 1"
            HiddenFilter.ONLY_SHOWN -> clauses += "s.excludedFromStatistics = 0"
        }

        val text = filter.query.trim()
        if (text.isNotEmpty()) {
            val pattern = "%${TransactionQuery.escapeLike(text)}%"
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
            amountDigits(text)?.let {
                any += "printf('%d.%02d', s.amount / 100, s.amount % 100) LIKE ?"
                args.add("%$it%")
            }
            clauses += any.joinToString(" OR ", "(", ")")
        }
        return Part(clauses.ifEmpty { listOf("1 = 1") }.joinToString(" AND "), args)
    }

    private fun transferPart(filter: TransactionFilter, window: Pair<Long, Long>?): Part {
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
        window?.let { (start, end) ->
            clauses += "t.dateTime >= ? AND t.dateTime < ?"
            args.add(start)
            args.add(end)
        }
        filter.minAmount?.let {
            clauses += "t.amount >= ?"
            args.add(it)
        }
        filter.maxAmount?.let {
            clauses += "t.amount <= ?"
            args.add(it)
        }

        val text = filter.query.trim()
        if (text.isNotEmpty()) {
            val pattern = "%${TransactionQuery.escapeLike(text)}%"
            val any = mutableListOf(
                "t.note LIKE ? ESCAPE '\\'",
                "EXISTS (SELECT 1 FROM wallets w WHERE (w.id = t.walletId OR w.id = t.toWalletId) " +
                    "AND w.name LIKE ? ESCAPE '\\')",
            )
            repeat(any.size) { args.add(pattern) }
            amountDigits(text)?.let {
                any += "printf('%d.%02d', t.amount / 100, t.amount % 100) LIKE ?"
                args.add("%$it%")
            }
            clauses += any.joinToString(" OR ", "(", ")")
        }
        return Part(clauses.ifEmpty { listOf("1 = 1") }.joinToString(" AND "), args)
    }

    /** "₱1,234.5" searches amounts as the plain text 1234.5; null when the text is no amount. */
    private fun amountDigits(text: String): String? {
        val digits = text.replace("₱", "").replace(",", "").replace(" ", "")
            .removePrefix("-").removePrefix("+")
        return digits.takeIf { TransactionQuery.AMOUNT_TEXT.matches(it) }
    }
}
