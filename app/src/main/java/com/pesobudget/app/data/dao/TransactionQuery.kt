package com.pesobudget.app.data.dao

import androidx.sqlite.db.SimpleSQLiteQuery
import com.pesobudget.app.domain.model.TransactionFilter
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId

/** Turns a [TransactionFilter] into parameterised SQL. User text is only ever bound. */
object TransactionQuery {
    internal val AMOUNT_TEXT = Regex("""\d+(\.\d{0,2})?|\.\d{1,2}""")

    fun rows(
        filter: TransactionFilter,
        today: LocalDate,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
        limit: Int? = null,
    ): SimpleSQLiteQuery = build(
        "SELECT t.* FROM transactions t",
        " ORDER BY t.dateTime DESC, t.id DESC" + (limit?.let { " LIMIT $it" } ?: ""),
        filter, today, zone, firstDayOfWeek,
    )

    fun amounts(
        filter: TransactionFilter,
        today: LocalDate,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
    ): SimpleSQLiteQuery = build(
        "SELECT t.dateTime AS dateTime, t.type AS type, t.amount AS amount FROM transactions t",
        "",
        filter, today, zone, firstDayOfWeek,
    )

    private fun build(
        select: String,
        order: String,
        filter: TransactionFilter,
        today: LocalDate,
        zone: ZoneId,
        firstDayOfWeek: DayOfWeek,
    ): SimpleSQLiteQuery {
        val range = FilterQuery.rangeOf(filter, today, zone, firstDayOfWeek)
        val part = buildFilterQuery(filter, range = range).transaction
        val where = if (part.sql.isEmpty()) "" else " WHERE ${part.sql}"
        return SimpleSQLiteQuery(select + where + order, part.args.toTypedArray())
    }

    /** "₱1,234.5" searches amounts as the plain text 1234.5; null when the text is no amount. */
    internal fun amountDigits(text: String): String? {
        val digits = text.replace("₱", "").replace(",", "").replace(" ", "")
            .removePrefix("-").removePrefix("+")
        return digits.takeIf { AMOUNT_TEXT.matches(it) }
    }

    /** The `LIKE` pattern History's search uses for [text]: it anywhere, case-insensitively. */
    internal fun likePattern(text: String): String = "%${escapeLike(text)}%"

    internal fun escapeLike(text: String): String =
        text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
}
