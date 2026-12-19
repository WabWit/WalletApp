package com.pesobudget.app.domain.usecase

import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.period.DateRange
import java.math.BigInteger
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

data class TimedAmount(val dateTime: Long, val type: TransactionType, val amount: Long)

enum class TrendGranularity { DAY, MONTH }

/** [start] is the day itself, or the first day of the month. */
data class TrendPoint(val start: LocalDate, val total: Long)

data class Trend(val granularity: TrendGranularity, val points: List<TrendPoint>) {
    val isEmpty: Boolean get() = points.all { it.total == 0L }
}

/**
 * The figures that sit beside an income or expense total. [perDay] is the total over the days of
 * the range, [largest] the biggest single split and [count] the number of splits. All of them
 * are over the splits that Statistics shows, so hidden splits are not in any of them.
 */
data class SplitSummary(val total: Long, val perDay: Long, val largest: Long, val count: Int) {
    companion object {
        val EMPTY = SplitSummary(0, 0, 0, 0)
    }
}

object StatsMath {
    /** Ranges up to this many days are charted daily, longer ones monthly. */
    const val MAX_DAILY_DAYS = 62L

    private fun localDate(millis: Long, zone: ZoneId): LocalDate =
        Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()

    /** Income minus expense per local day. Transfers move money and are left out. */
    fun dailyNet(amounts: Iterable<TimedAmount>, zone: ZoneId): Map<LocalDate, Long> {
        val totals = LinkedHashMap<LocalDate, Long>()
        for (a in amounts) {
            val signed = when (a.type) {
                TransactionType.INCOME -> a.amount
                TransactionType.EXPENSE -> -a.amount
                TransactionType.TRANSFER -> 0L
            }
            val day = localDate(a.dateTime, zone)
            totals[day] = (totals[day] ?: 0L) + signed
        }
        return totals
    }

    /** Days in [range], counting both its first and its last day. */
    fun daysIn(range: DateRange): Long = ChronoUnit.DAYS.between(range.start, range.endExclusive)

    /** Totals, the average per day, the largest split and the count of [amounts]. */
    fun summarize(amounts: Iterable<Long>, range: DateRange): SplitSummary {
        var total = 0L
        var largest = 0L
        var count = 0
        for (amount in amounts) {
            total += amount
            if (amount > largest) largest = amount
            count++
        }
        val days = daysIn(range)
        // Rounded to the nearest centavo; an empty range, or nothing in it, averages zero.
        val perDay = if (days <= 0 || total == 0L) {
            0L
        } else {
            total / days + if (total % days * 2 >= days) 1 else 0
        }
        return SplitSummary(total, perDay, largest, count)
    }

    /** Expense totals with a point for every day or month in [range], including empty ones. */
    fun spendingTrend(amounts: Iterable<TimedAmount>, range: DateRange, zone: ZoneId): Trend =
        trend(amounts, TransactionType.EXPENSE, range, zone)

    /** Income totals, bucketed exactly as [spendingTrend] buckets expenses. */
    fun incomeTrend(amounts: Iterable<TimedAmount>, range: DateRange, zone: ZoneId): Trend =
        trend(amounts, TransactionType.INCOME, range, zone)

    private fun trend(
        amounts: Iterable<TimedAmount>,
        type: TransactionType,
        range: DateRange,
        zone: ZoneId,
    ): Trend {
        val days = ChronoUnit.DAYS.between(range.start, range.endExclusive)
        val granularity = if (days <= MAX_DAILY_DAYS) TrendGranularity.DAY else TrendGranularity.MONTH

        fun bucket(date: LocalDate) =
            if (granularity == TrendGranularity.DAY) date else date.withDayOfMonth(1)

        val totals = LinkedHashMap<LocalDate, Long>()
        var cursor = bucket(range.start)
        while (cursor < range.endExclusive) {
            totals[cursor] = 0L
            cursor = if (granularity == TrendGranularity.DAY) cursor.plusDays(1) else cursor.plusMonths(1)
        }
        for (a in amounts) {
            if (a.type != type) continue
            val date = localDate(a.dateTime, zone)
            if (date !in range) continue
            val key = bucket(date)
            totals[key] = (totals[key] ?: 0L) + a.amount
        }
        return Trend(granularity, totals.map { TrendPoint(it.key, it.value) })
    }

    /**
     * Shares in tenths of a percent that always add up to 1000 (largest remainder), so a
     * legend never shows a total of 99.9% or 100.1%.
     */
    fun permilleShares(values: List<Long>): List<Int> {
        val total = values.fold(BigInteger.ZERO) { sum, v -> sum + BigInteger.valueOf(v) }
        if (total.signum() <= 0) return values.map { 0 }
        val parts = values.map {
            BigInteger.valueOf(it).multiply(BigInteger.valueOf(1000)).divideAndRemainder(total)
        }
        val shares = parts.map { it[0].toInt() }.toMutableList()
        val missing = 1000 - shares.sum()
        parts.indices.sortedByDescending { parts[it][1] }.take(missing).forEach { shares[it]++ }
        return shares
    }

    fun formatPermille(share: Int): String = "${share / 10}.${share % 10}%"
}
