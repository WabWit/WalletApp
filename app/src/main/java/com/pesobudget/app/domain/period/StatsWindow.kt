package com.pesobudget.app.domain.period

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * The stretch of time Statistics adds up, and the one just before it that the comparison card
 * reads. The millisecond bounds are what the queries use (start inclusive, end exclusive); the
 * day ranges are what trends, averages and labels are made from.
 */
data class StatsWindow(
    val range: DateRange,
    val startMillis: Long,
    val endMillisExclusive: Long,
    val previousRange: DateRange,
    val previousStartMillis: Long,
    val previousEndMillisExclusive: Long,
    /** True when an anchor transaction, not the period picker, set [startMillis]. */
    val anchored: Boolean = false,
) {
    companion object {
        /** Whole days: [range] and [previous], each from local midnight to local midnight. */
        fun ofDays(range: DateRange, previous: DateRange, zone: ZoneId) = StatsWindow(
            range = range,
            startMillis = range.startMillis(zone),
            endMillisExclusive = range.endMillisExclusive(zone),
            previousRange = previous,
            previousStartMillis = previous.startMillis(zone),
            previousEndMillisExclusive = previous.endMillisExclusive(zone),
        )

        /**
         * From the anchor transaction's own moment until [nowMillis], both included, so the
         * anchor itself is always in. The window before it is as long and ends where this one
         * starts. An anchor dated after now makes a window of that one moment.
         */
        fun anchored(anchorMillis: Long, nowMillis: Long, zone: ZoneId): StatsWindow {
            val end = maxOf(nowMillis, anchorMillis) + 1
            val length = end - anchorMillis
            val previousStart = anchorMillis - length
            val startDay = day(anchorMillis, zone)
            val range = DateRange(startDay, day(end - 1, zone).plusDays(1))
            val previousStartDay = day(previousStart, zone)
            val previous = DateRange(
                previousStartDay,
                maxOf(startDay, previousStartDay.plusDays(1)),
            )
            return StatsWindow(
                range = range,
                startMillis = anchorMillis,
                endMillisExclusive = end,
                previousRange = previous,
                previousStartMillis = previousStart,
                previousEndMillisExclusive = anchorMillis,
                anchored = true,
            )
        }

        private fun day(millis: Long, zone: ZoneId): LocalDate =
            Instant.ofEpochMilli(millis).atZone(zone).toLocalDate()
    }
}
