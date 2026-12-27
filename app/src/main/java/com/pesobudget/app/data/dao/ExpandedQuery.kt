package com.pesobudget.app.data.dao

import androidx.sqlite.db.SimpleSQLiteQuery
import com.pesobudget.app.domain.model.EffectiveRange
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
    ): EffectiveRange? = FilterQuery.rangeOf(filter, today, zone, firstDayOfWeek)

    private fun splitPart(filter: TransactionFilter, window: EffectiveRange?): Part =
        buildFilterQuery(filter, range = window).split.asPart()

    private fun transferPart(filter: TransactionFilter, window: EffectiveRange?): Part =
        buildFilterQuery(filter, range = window).transfer.asPart()

    /** An empty condition stands for "everything". */
    private fun SqlPart.asPart() = Part(sql.ifEmpty { "1 = 1" }, args)
}
