package com.pesobudget.app.data.dao

import androidx.sqlite.db.SimpleSQLiteQuery
import com.pesobudget.app.domain.model.EffectiveRange
import com.pesobudget.app.domain.model.HiddenFilter
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.TransactionType

/**
 * The SQL of Statistics. Every condition on a split comes from [buildFilterQuery], the builder
 * History uses too, with the date range left out ([buildFilterQuery]'s `ignoreDateRange`): a
 * window is given on its own, so that the window before it can be read with the same filter.
 * Statistics adds only what is its own: income and expense splits, and whether they are hidden.
 */
object StatsQuery {
    private val STATS_TYPES = "t.type IN ('${TransactionType.INCOME.name}', '${TransactionType.EXPENSE.name}')"

    /** The conditions on a split of a window: the filter, the window and its type and visibility. */
    private fun splits(
        filter: TransactionFilter,
        window: EffectiveRange,
        hidden: Boolean,
        type: TransactionType? = null,
    ): SqlPart {
        // Statistics decides itself which splits are hidden; History's hidden filter is not its own.
        val part = buildFilterQuery(filter.copy(hidden = HiddenFilter.ANY), ignoreDateRange = true).split
        val clauses = buildList {
            add(type?.let { "t.type = '${it.name}'" } ?: STATS_TYPES)
            add("t.dateTime >= ? AND t.dateTime < ?")
            add("s.excludedFromStatistics = ${if (hidden) 1 else 0}")
            if (part.sql.isNotEmpty()) add("(${part.sql})")
        }
        return SqlPart(
            clauses.joinToString(" AND "),
            listOf<Any>(window.startMillis, window.endMillisExclusive) + part.args,
        )
    }

    private const val FROM_SPLITS =
        "FROM transaction_splits s INNER JOIN transactions t ON t.id = s.transactionId"

    /**
     * Income and expenses are the sums of their visible splits. With a wallet filter, each
     * split counts for its own wallet, and a transfer fee belongs to whichever wallet paid it.
     */
    fun totals(filter: TransactionFilter, window: EffectiveRange): SimpleSQLiteQuery {
        val income = splits(filter, window, hidden = false, type = TransactionType.INCOME)
        val expense = splits(filter, window, hidden = false, type = TransactionType.EXPENSE)
        val feeClauses = mutableListOf(
            "t.type = '${TransactionType.TRANSFER.name}'",
            "t.dateTime >= ? AND t.dateTime < ?",
        )
        val feeArgs = mutableListOf<Any>(window.startMillis, window.endMillisExclusive)
        if (!filter.includesFees) feeClauses += "1 = 0"
        if (filter.walletIds.isNotEmpty()) {
            val list = List(filter.walletIds.size) { "?" }.joinToString(",")
            feeClauses += "((t.feePayer = 'SOURCE' AND t.walletId IN ($list)) " +
                "OR (t.feePayer = 'DESTINATION' AND t.toWalletId IN ($list)))"
            repeat(2) { feeArgs.addAll(filter.walletIds) }
        }
        val sql = "SELECT " +
            "COALESCE((SELECT SUM(s.amount) $FROM_SPLITS WHERE ${income.sql}), 0) AS income, " +
            "COALESCE((SELECT SUM(s.amount) $FROM_SPLITS WHERE ${expense.sql}), 0) AS expense, " +
            "COALESCE((SELECT SUM(t.feeAmount) FROM transactions t " +
            "WHERE ${feeClauses.joinToString(" AND ")}), 0) AS fees"
        return SimpleSQLiteQuery(sql, (income.args + expense.args + feeArgs).toTypedArray())
    }

    /** What the visible splits of one [type] add up to per category, biggest first. */
    fun categoryTotals(
        filter: TransactionFilter,
        window: EffectiveRange,
        type: TransactionType,
    ): SimpleSQLiteQuery {
        val part = splits(filter, window, hidden = false, type = type)
        return SimpleSQLiteQuery(
            "SELECT c.id AS categoryId, c.name AS name, c.color AS color, c.icon AS icon, " +
                "SUM(s.amount) AS total $FROM_SPLITS " +
                "INNER JOIN categories c ON c.id = s.categoryId " +
                "WHERE ${part.sql} GROUP BY c.id ORDER BY total DESC, c.name",
            part.args.toTypedArray(),
        )
    }

    /**
     * What the visible splits that pass [filter] add up to for each tag on them, biggest first.
     * A split with two tags counts in both, so the lines can add up to more than the total.
     */
    fun tagTotals(filter: TransactionFilter, window: EffectiveRange): SimpleSQLiteQuery {
        val part = splits(filter, window, hidden = false)
        return SimpleSQLiteQuery(
            "SELECT tg.id AS tagId, tg.name AS name, SUM(s.amount) AS total $FROM_SPLITS " +
                "INNER JOIN split_tag_cross_ref sx ON sx.splitId = s.id " +
                "INNER JOIN tags tg ON tg.id = sx.tagId " +
                "WHERE ${part.sql} GROUP BY tg.id ORDER BY total DESC, tg.name",
            part.args.toTypedArray(),
        )
    }

    /** How many visible splits that pass [filter] have no tag, and their sum. */
    fun untagged(filter: TransactionFilter, window: EffectiveRange): SimpleSQLiteQuery {
        val part = splits(filter, window, hidden = false)
        return SimpleSQLiteQuery(
            "SELECT COUNT(*) AS count, COALESCE(SUM(s.amount), 0) AS total $FROM_SPLITS " +
                "WHERE ${part.sql} " +
                "AND NOT EXISTS (SELECT 1 FROM split_tag_cross_ref ux WHERE ux.splitId = s.id)",
            part.args.toTypedArray(),
        )
    }

    /** One row per visible split of one [type], for the trends and the summary figures. */
    fun amounts(
        filter: TransactionFilter,
        window: EffectiveRange,
        type: TransactionType,
    ): SimpleSQLiteQuery {
        val part = splits(filter, window, hidden = false, type = type)
        return SimpleSQLiteQuery(
            "SELECT t.dateTime AS dateTime, t.type AS type, s.amount AS amount " +
                "$FROM_SPLITS WHERE ${part.sql}",
            part.args.toTypedArray(),
        )
    }

    /** How many splits of expenses and income the queries above skip, that pass the filter. */
    fun hiddenCount(filter: TransactionFilter, window: EffectiveRange): SimpleSQLiteQuery {
        val part = splits(filter, window, hidden = true)
        return SimpleSQLiteQuery(
            "SELECT COUNT(*) $FROM_SPLITS WHERE ${part.sql}",
            part.args.toTypedArray(),
        )
    }

    /** The transactions with a split [hiddenCount] counts, newest first. */
    fun hidden(filter: TransactionFilter, window: EffectiveRange): SimpleSQLiteQuery {
        val part = splits(filter, window, hidden = true)
        return SimpleSQLiteQuery(
            "SELECT t.* FROM transactions t WHERE EXISTS (SELECT 1 FROM transaction_splits s " +
                "WHERE s.transactionId = t.id AND ${part.sql}) " +
                "ORDER BY t.dateTime DESC, t.id DESC",
            part.args.toTypedArray(),
        )
    }
}
