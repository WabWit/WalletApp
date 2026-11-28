package com.pesobudget.app.domain.period

import com.pesobudget.app.domain.model.PeriodType
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

/** Half-open date range: [start] is included, [endExclusive] is not. */
data class DateRange(val start: LocalDate, val endExclusive: LocalDate) {
    val endInclusive: LocalDate get() = endExclusive.minusDays(1)

    operator fun contains(date: LocalDate): Boolean = date >= start && date < endExclusive

    /** Epoch millis of local midnight at the start of the range. */
    fun startMillis(zone: ZoneId): Long = start.atStartOfDay(zone).toInstant().toEpochMilli()

    /** Epoch millis of local midnight just after the range; compare with `<`. */
    fun endMillisExclusive(zone: ZoneId): Long =
        endExclusive.atStartOfDay(zone).toInstant().toEpochMilli()
}

object BudgetPeriods {

    /**
     * The period of the grid anchored on [anchor] that contains [date]. Dates before the
     * anchor fall into periods of the same grid extended backwards.
     */
    fun containing(
        type: PeriodType,
        anchor: LocalDate,
        date: LocalDate,
        customLengthDays: Int? = null,
    ): DateRange = when (type) {
        PeriodType.WEEKLY -> block(anchor, date, 7)
        PeriodType.BIWEEKLY -> block(anchor, date, 14)
        PeriodType.CUSTOM -> {
            require(customLengthDays != null && customLengthDays >= 1) {
                "A custom period needs a length of at least one day"
            }
            block(anchor, date, customLengthDays)
        }
        PeriodType.MONTHLY -> month(anchor, date)
    }

    private fun block(anchor: LocalDate, date: LocalDate, length: Int): DateRange {
        val index = Math.floorDiv(ChronoUnit.DAYS.between(anchor, date), length.toLong())
        val start = anchor.plusDays(index * length)
        return DateRange(start, start.plusDays(length.toLong()))
    }

    private fun month(anchor: LocalDate, date: LocalDate): DateRange {
        // Offsets are always applied to the original anchor, so an anchor on the 31st
        // clamps in short months and returns to the 31st in long ones.
        var index = (date.year - anchor.year) * 12L + (date.monthValue - anchor.monthValue)
        if (anchor.plusMonths(index) > date) index--
        return DateRange(anchor.plusMonths(index), anchor.plusMonths(index + 1))
    }
}
