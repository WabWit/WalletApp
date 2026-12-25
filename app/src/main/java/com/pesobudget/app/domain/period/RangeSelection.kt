package com.pesobudget.app.domain.period

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

enum class RangePreset {
    TODAY, THIS_WEEK, THIS_MONTH, LAST_MONTH, LAST_3_MONTHS, THIS_YEAR, CUSTOM,
    YESTERDAY, LAST_WEEK, LAST_7_DAYS, LAST_30_DAYS, THIS_QUARTER, LAST_QUARTER, LAST_YEAR,
    MONTH_PICKER, YEAR_PICKER;

    /**
     * Fixed picks name their period and keep it; every other preset is relative and is worked
     * out afresh from today each time it is shown.
     */
    val isFixed: Boolean get() = this == CUSTOM || this == MONTH_PICKER || this == YEAR_PICKER
}

/**
 * A chosen period. [customStart] and [customEnd] hold what a fixed pick needs:
 * both dates (inclusive) for [RangePreset.CUSTOM], and for [RangePreset.MONTH_PICKER] and
 * [RangePreset.YEAR_PICKER] a day inside the picked month or year (a month's or year's first
 * day, when it is stored by the app).
 */
data class RangeSelection(
    val preset: RangePreset,
    val customStart: LocalDate? = null,
    val customEnd: LocalDate? = null,
) {
    /**
     * The days the selection covers, as of [today]. Weeks start on [firstDayOfWeek], and
     * quarters are the calendar quarters.
     */
    fun resolve(today: LocalDate, firstDayOfWeek: DayOfWeek): DateRange {
        val monthStart = today.withDayOfMonth(1)
        return when (preset) {
            RangePreset.TODAY -> DateRange(today, today.plusDays(1))
            RangePreset.YESTERDAY -> DateRange(today.minusDays(1), today)
            RangePreset.THIS_WEEK -> {
                val start = today.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
                DateRange(start, start.plusWeeks(1))
            }
            RangePreset.LAST_WEEK -> {
                val start = today.with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
                DateRange(start.minusWeeks(1), start)
            }
            RangePreset.LAST_7_DAYS -> DateRange(today.minusDays(6), today.plusDays(1))
            RangePreset.LAST_30_DAYS -> DateRange(today.minusDays(29), today.plusDays(1))
            RangePreset.THIS_MONTH -> DateRange(monthStart, monthStart.plusMonths(1))
            RangePreset.LAST_MONTH -> DateRange(monthStart.minusMonths(1), monthStart)
            RangePreset.LAST_3_MONTHS ->
                DateRange(monthStart.minusMonths(2), monthStart.plusMonths(1))
            RangePreset.THIS_QUARTER -> quarterOf(today)
            RangePreset.LAST_QUARTER -> {
                val current = quarterOf(today)
                DateRange(current.start.minusMonths(3), current.start)
            }
            RangePreset.THIS_YEAR -> yearOf(today)
            RangePreset.LAST_YEAR -> yearOf(today.minusYears(1))
            RangePreset.MONTH_PICKER -> {
                val start = (customStart ?: today).withDayOfMonth(1)
                DateRange(start, start.plusMonths(1))
            }
            RangePreset.YEAR_PICKER -> yearOf(customStart ?: today)
            RangePreset.CUSTOM -> {
                val a = customStart ?: today
                val b = customEnd ?: a
                DateRange(minOf(a, b), maxOf(a, b).plusDays(1))
            }
        }
    }

    /**
     * What this selection is compared with, as of [today]: a fixed pick that is a whole
     * calendar month, quarter or year is compared with the calendar period before it (December
     * with November, Q4 with Q3, 2026 with 2025); any other range is compared with the window
     * of the same length that ends the day before it starts (the 7 days before "Last 7 days").
     * Relative presets always use the length-matched window, as they always have.
     */
    fun previousRange(today: LocalDate, firstDayOfWeek: DayOfWeek): DateRange {
        val range = resolve(today, firstDayOfWeek)
        val calendar = if (preset.isFixed) range.priorCalendarPeriod() else null
        return calendar ?: range.priorWindowOfSameLength()
    }

    /** Stored text, read back by [decode]. */
    fun encode(): String = when (preset) {
        RangePreset.CUSTOM ->
            "${preset.name},${customStart?.toEpochDay() ?: ""},${customEnd?.toEpochDay() ?: ""}"
        RangePreset.MONTH_PICKER, RangePreset.YEAR_PICKER ->
            "${preset.name},${customStart?.toEpochDay() ?: ""}"
        else -> preset.name
    }

    companion object {
        val DEFAULT = RangeSelection(RangePreset.THIS_MONTH)

        private fun quarterOf(date: LocalDate): DateRange {
            val start = LocalDate.of(date.year, (date.monthValue - 1) / 3 * 3 + 1, 1)
            return DateRange(start, start.plusMonths(3))
        }

        private fun yearOf(date: LocalDate): DateRange {
            val start = date.withDayOfYear(1)
            return DateRange(start, start.plusYears(1))
        }

        /** The selection [text] stands for; anything unreadable is the default, This month. */
        fun decode(text: String?): RangeSelection {
            if (text.isNullOrBlank()) return DEFAULT
            val parts = text.split(',')
            val preset = RangePreset.entries.find { it.name == parts[0] } ?: return DEFAULT
            fun day(index: Int): LocalDate? =
                parts.getOrNull(index)?.toLongOrNull()?.let { runCatching { LocalDate.ofEpochDay(it) }.getOrNull() }
            return when (preset) {
                RangePreset.CUSTOM -> RangeSelection(preset, day(1), day(2))
                RangePreset.MONTH_PICKER, RangePreset.YEAR_PICKER -> {
                    val picked = day(1) ?: return DEFAULT
                    RangeSelection(preset, picked)
                }
                else -> RangeSelection(preset)
            }
        }
    }
}

/** The window of the same length that ends the day before this range starts. */
fun DateRange.priorWindowOfSameLength(): DateRange {
    val days = ChronoUnit.DAYS.between(start, endExclusive)
    return DateRange(start.minusDays(days), start)
}

/**
 * The calendar year, quarter or month before this range, if this range is exactly one whole
 * year, quarter or month; otherwise null.
 */
fun DateRange.priorCalendarPeriod(): DateRange? {
    val monthsLong = ChronoUnit.MONTHS.between(start, endExclusive)
    if (start.plusMonths(monthsLong) != endExclusive || start.dayOfMonth != 1) return null
    return when {
        monthsLong == 12L && start.monthValue == 1 -> DateRange(start.minusYears(1), start)
        monthsLong == 3L && (start.monthValue - 1) % 3 == 0 -> DateRange(start.minusMonths(3), start)
        monthsLong == 1L -> DateRange(start.minusMonths(1), start)
        else -> null
    }
}
