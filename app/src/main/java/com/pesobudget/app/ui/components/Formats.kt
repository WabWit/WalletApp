package com.pesobudget.app.ui.components

import android.text.format.DateFormat
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import com.pesobudget.app.domain.period.DateRange
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.temporal.WeekFields
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/** Dates and times in the device's locale, time zone and 12/24 hour preference. */
class Formats(
    private val locale: Locale,
    private val timeFormat: java.text.DateFormat,
    val is24Hour: Boolean,
) {
    private val medium = DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale)
    private val full = DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale)
    private val dayMonth = skeleton("MMMd")
    private val monthYear = skeleton("MMMyyyy")

    val firstDayOfWeek: DayOfWeek get() = WeekFields.of(locale).firstDayOfWeek

    fun date(date: LocalDate): String = medium.format(date)

    fun dayHeader(date: LocalDate): String = full.format(date)

    fun shortDay(date: LocalDate): String = dayMonth.format(date)

    fun month(date: LocalDate): String = monthYear.format(date)

    fun range(range: DateRange): String =
        if (range.start == range.endInclusive) date(range.start)
        else "${date(range.start)} – ${date(range.endInclusive)}"

    fun time(millis: Long): String {
        timeFormat.timeZone = TimeZone.getDefault()
        return timeFormat.format(Date(millis))
    }

    fun dateOf(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        date(Instant.ofEpochMilli(millis).atZone(zone).toLocalDate())

    /** "Nov 20, 2026, 2:30 PM": a date and time on one line. */
    fun dateTime(millis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        "${dateOf(millis, zone)}, ${time(millis)}"

    private fun skeleton(skeleton: String): DateTimeFormatter =
        DateTimeFormatter.ofPattern(DateFormat.getBestDateTimePattern(locale, skeleton), locale)
}

@Composable
fun rememberFormats(): Formats {
    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val is24Hour = DateFormat.is24HourFormat(context)
    return remember(locale, is24Hour) {
        Formats(locale, DateFormat.getTimeFormat(context), is24Hour)
    }
}
