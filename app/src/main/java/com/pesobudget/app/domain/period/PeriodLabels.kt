package com.pesobudget.app.domain.period

import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** Words for a period picked in Statistics. Pure, so every option can be checked in a test. */
object PeriodLabels {
    /** The name of an option in the chooser. */
    fun optionName(preset: RangePreset): String = when (preset) {
        RangePreset.TODAY -> "Today"
        RangePreset.YESTERDAY -> "Yesterday"
        RangePreset.THIS_WEEK -> "This week"
        RangePreset.LAST_WEEK -> "Last week"
        RangePreset.LAST_7_DAYS -> "Last 7 days"
        RangePreset.LAST_30_DAYS -> "Last 30 days"
        RangePreset.THIS_MONTH -> "This month"
        RangePreset.LAST_MONTH -> "Last month"
        RangePreset.LAST_3_MONTHS -> "Last 3 months"
        RangePreset.THIS_QUARTER -> "This quarter"
        RangePreset.LAST_QUARTER -> "Last quarter"
        RangePreset.THIS_YEAR -> "This year"
        RangePreset.LAST_YEAR -> "Last year"
        RangePreset.MONTH_PICKER -> "Choose month"
        RangePreset.YEAR_PICKER -> "Choose year"
        RangePreset.CUSTOM -> "Custom range"
    }

    /**
     * What the selection stands for today, in a line: "Today, Dec 19", "Last 7 days (Dec 13 –
     * Dec 19)", "December 2026", "2026", "Dec 1 – Dec 31, 2026".
     */
    fun resolved(
        selection: RangeSelection,
        today: LocalDate,
        firstDayOfWeek: DayOfWeek,
        locale: Locale,
    ): String {
        val range = selection.resolve(today, firstDayOfWeek)
        val text = Text(locale)
        return when (selection.preset) {
            RangePreset.TODAY -> "Today, ${text.dayMonth(today)}"
            RangePreset.YESTERDAY -> "Yesterday, ${text.dayMonth(range.start)}"
            RangePreset.MONTH_PICKER, RangePreset.YEAR_PICKER, RangePreset.CUSTOM -> text.period(range)
            // Rolling windows and weeks are always given as dates, even when they happen to
            // line up with a month or a quarter.
            RangePreset.THIS_WEEK, RangePreset.LAST_WEEK, RangePreset.LAST_7_DAYS,
            RangePreset.LAST_30_DAYS, RangePreset.LAST_3_MONTHS ->
                "${optionName(selection.preset)} (${text.dates(range)})"
            else -> "${optionName(selection.preset)} (${text.period(range)})"
        }
    }

    /** What the chip for a selection says: its name, or for a picked month or year, which one. */
    fun short(selection: RangeSelection, today: LocalDate, locale: Locale): String =
        when (selection.preset) {
            RangePreset.MONTH_PICKER, RangePreset.YEAR_PICKER ->
                Text(locale).period(selection.resolve(today, DayOfWeek.MONDAY))
            else -> optionName(selection.preset)
        }

    private class Text(locale: Locale) {
        private val day = DateTimeFormatter.ofPattern("MMM d", locale)
        private val dayYear = DateTimeFormatter.ofPattern("MMM d, yyyy", locale)
        private val month = DateTimeFormatter.ofPattern("MMMM yyyy", locale)

        fun dayMonth(date: LocalDate): String = day.format(date)

        /** The first and last day: "Dec 13 – Dec 19, 2026". */
        fun dates(range: DateRange): String {
            val first = range.start
            val last = range.endInclusive
            return when {
                first == last -> dayYear.format(first)
                first.year != last.year -> "${dayYear.format(first)} – ${dayYear.format(last)}"
                else -> "${day.format(first)} – ${dayYear.format(last)}"
            }
        }

        /** A whole year as "2026", a whole month as "December 2026", a whole quarter as "Q4 2026". */
        fun period(range: DateRange): String {
            val first = range.start
            val last = range.endInclusive
            val months = ChronoUnit.MONTHS.between(first, range.endExclusive)
            val wholeMonths = first.dayOfMonth == 1 && first.plusMonths(months) == range.endExclusive
            return when {
                wholeMonths && months == 12L && first.monthValue == 1 -> "${first.year}"
                wholeMonths && months == 3L && (first.monthValue - 1) % 3 == 0 ->
                    "Q${(first.monthValue - 1) / 3 + 1} ${first.year}"
                wholeMonths && months == 1L -> month.format(first)
                else -> dates(range)
            }
        }
    }
}
