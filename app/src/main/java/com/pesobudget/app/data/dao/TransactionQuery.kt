package com.pesobudget.app.data.dao

import androidx.sqlite.db.SimpleSQLiteQuery
import com.pesobudget.app.domain.model.HiddenFilter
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
        val clauses = mutableListOf<String>()
        val args = mutableListOf<Any>()

        fun marks(count: Int) = List(count) { "?" }.joinToString(",")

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
        filter.range?.let {
            val range = it.resolve(today, firstDayOfWeek)
            clauses += "t.dateTime >= ? AND t.dateTime < ?"
            args.add(range.startMillis(zone))
            args.add(range.endMillisExclusive(zone))
        }
        filter.minAmount?.let {
            clauses += "t.amount >= ?"
            args.add(it)
        }
        filter.maxAmount?.let {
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

        val text = filter.query.trim()
        if (text.isNotEmpty()) {
            val any = mutableListOf<String>()
            val pattern = "%${escapeLike(text)}%"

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
            val digits = text.replace("₱", "").replace(",", "").replace(" ", "")
                .removePrefix("-").removePrefix("+")
            if (AMOUNT_TEXT.matches(digits)) {
                like("printf('%d.%02d', t.amount / 100, t.amount % 100) LIKE ?", "%$digits%")
                like(
                    "EXISTS (SELECT 1 FROM transaction_splits s WHERE s.transactionId = t.id " +
                        "AND printf('%d.%02d', s.amount / 100, s.amount % 100) LIKE ?)",
                    "%$digits%",
                )
            }
            clauses += any.joinToString(" OR ", "(", ")")
        }

        val where = if (clauses.isEmpty()) "" else clauses.joinToString(" AND ", " WHERE ")
        return SimpleSQLiteQuery(select + where + order, args.toTypedArray())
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
