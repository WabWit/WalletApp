package com.pesobudget.app.domain.usecase

import com.pesobudget.app.domain.money.BalanceTotals
import com.pesobudget.app.domain.money.DatedLedgerEntry
import com.pesobudget.app.domain.money.WalletBalance
import com.pesobudget.app.domain.money.WalletOpening
import com.pesobudget.app.domain.money.plus
import com.pesobudget.app.domain.period.DateRange
import java.time.LocalDate
import java.time.ZoneId

/**
 * Net worth at the end of every day or month of a range. A point's total is the net worth at
 * the end of that bucket, or at the end of the range if that comes first; [activityCount] is how
 * many transactions are dated inside the range.
 */
data class NetWorthTrend(val trend: Trend, val activityCount: Int) {
    /** Nothing to chart: no point, or every point zero and no transaction in the range. */
    val isEmpty: Boolean get() = trend.points.isEmpty() || (trend.isEmpty && activityCount == 0)

    /** The last point: today's net worth when the range reaches today. */
    val last: Long? get() = trend.points.lastOrNull()?.total

    companion object {
        val EMPTY = NetWorthTrend(Trend(TrendGranularity.DAY, emptyList()), 0)
    }
}

/**
 * Net worth is every wallet's balance added up, archived wallets included (an archived wallet
 * was at zero when it was archived and cannot change after). Balances come from
 * [WalletBalance]; this only chooses the moments to ask at.
 */
object NetWorth {
    /** Net worth just before [cutoffMillis]. */
    fun at(
        wallets: Iterable<WalletOpening>,
        entries: Iterable<DatedLedgerEntry>,
        cutoffMillis: Long,
    ): Long = wallets.sumOf {
        WalletBalance.deriveAt(it.walletId, it.initialBalance, entries, cutoffMillis)
    }

    /**
     * One point per bucket of [range], bucketed as the spending trend is. Buckets that start
     * after now are left out. A bucket that reaches now is read with no cutoff at all, so the
     * last point of a range that includes today is today's net worth exactly, whatever dates
     * its transactions carry.
     */
    fun trend(
        wallets: List<WalletOpening>,
        entries: List<DatedLedgerEntry>,
        range: DateRange,
        zone: ZoneId,
        nowMillis: Long,
    ): NetWorthTrend {
        val granularity = StatsMath.granularityFor(range)
        val daily = granularity == TrendGranularity.DAY
        fun first(date: LocalDate) = if (daily) date else date.withDayOfMonth(1)
        fun after(date: LocalDate) = if (daily) date.plusDays(1) else date.plusMonths(1)
        fun millis(date: LocalDate) = date.atStartOfDay(zone).toInstant().toEpochMilli()

        val sorted = entries.sortedBy { it.dateTime }
        val running = HashMap<Long, BalanceTotals>()
        var next = 0
        val points = mutableListOf<TrendPoint>()
        var cursor = first(range.start)
        while (cursor < range.endExclusive && millis(cursor) <= nowMillis) {
            val end = minOf(after(cursor), range.endExclusive)
            val cutoff = if (millis(end) > nowMillis) Long.MAX_VALUE else millis(end)
            // Only what happened since the previous point is added; derive still does the sum.
            val from = next
            while (next < sorted.size && sorted[next].dateTime < cutoff) next++
            val segment = sorted.subList(from, next).map { it.entry }
            var total = 0L
            for (w in wallets) {
                val totals = (running[w.walletId] ?: BalanceTotals()) +
                    WalletBalance.totalsFor(w.walletId, segment)
                running[w.walletId] = totals
                total += WalletBalance.derive(w.initialBalance, totals)
            }
            points += TrendPoint(cursor, total)
            cursor = after(cursor)
        }
        val start = millis(range.start)
        val endMillis = millis(range.endExclusive)
        val activity = entries.count { it.dateTime in start until endMillis }
        return NetWorthTrend(Trend(granularity, points), activity)
    }
}
