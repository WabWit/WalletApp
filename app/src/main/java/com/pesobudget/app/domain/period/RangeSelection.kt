package com.pesobudget.app.domain.period

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.TemporalAdjusters

enum class RangePreset {
    TODAY, THIS_WEEK, THIS_MONTH, LAST_MONTH, LAST_3_MONTHS, THIS_YEAR, CUSTOM
}

data class RangeSelection(
    val preset: RangePreset,
    /** Both dates are inclusive and used by [RangePreset.CUSTOM] only. */
    val customStart: LocalDate? = null,
    val customEnd: LocalDate? = null,
) {
    fun resolve(today: LocalDate, firstDayOfWeek: DayOfWeek): DateRange {
        val monthStart = today.withDayOfMonth(1)
        return when (preset) {
            RangePreset.TODAY -> DateRange(today, today.plusDays(1))
            RangePreset.THIS_WEEK -> {
                val start = today.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
                DateRange(start, start.plusWeeks(1))
            }
            RangePreset.THIS_MONTH -> DateRange(monthStart, monthStart.plusMonths(1))
            RangePreset.LAST_MONTH -> DateRange(monthStart.minusMonths(1), monthStart)
            RangePreset.LAST_3_MONTHS ->
                DateRange(monthStart.minusMonths(2), monthStart.plusMonths(1))
            RangePreset.THIS_YEAR -> {
                val start = today.withDayOfYear(1)
                DateRange(start, start.plusYears(1))
            }
            RangePreset.CUSTOM -> {
                val a = customStart ?: today
                val b = customEnd ?: a
                DateRange(minOf(a, b), maxOf(a, b).plusDays(1))
            }
        }
    }
}
