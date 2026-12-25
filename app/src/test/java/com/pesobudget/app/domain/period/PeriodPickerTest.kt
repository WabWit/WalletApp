package com.pesobudget.app.domain.period

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import com.pesobudget.app.data.repository.PreferencesRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/** The Statistics period selector: what each option covers, says, and is compared with. */
class PeriodPickerTest {
    @get:Rule
    val folder = TemporaryFolder()

    private val monday = DayOfWeek.MONDAY

    // A Saturday, so a week that starts on Monday has five days behind it and one ahead.
    private val today = LocalDate.of(2026, 12, 19)

    private fun d(text: String) = LocalDate.parse(text)

    private fun range(start: String, endExclusive: String) = DateRange(d(start), d(endExclusive))

    private fun resolve(
        preset: RangePreset,
        on: LocalDate = today,
        start: String? = null,
        end: String? = null,
    ) = RangeSelection(preset, start?.let(::d), end?.let(::d)).resolve(on, monday)

    @Test
    fun everyPresetResolvesToExpectedRange() {
        val table = listOf(
            Triple(RangePreset.TODAY, null, range("2026-12-19", "2026-12-20")),
            Triple(RangePreset.YESTERDAY, null, range("2026-12-18", "2026-12-19")),
            Triple(RangePreset.THIS_WEEK, null, range("2026-12-14", "2026-12-21")),
            Triple(RangePreset.LAST_WEEK, null, range("2026-12-07", "2026-12-14")),
            Triple(RangePreset.LAST_7_DAYS, null, range("2026-12-13", "2026-12-20")),
            Triple(RangePreset.LAST_30_DAYS, null, range("2026-11-20", "2026-12-20")),
            Triple(RangePreset.THIS_MONTH, null, range("2026-12-01", "2027-01-01")),
            Triple(RangePreset.LAST_MONTH, null, range("2026-11-01", "2026-12-01")),
            Triple(RangePreset.LAST_3_MONTHS, null, range("2026-10-01", "2027-01-01")),
            Triple(RangePreset.THIS_QUARTER, null, range("2026-10-01", "2027-01-01")),
            Triple(RangePreset.LAST_QUARTER, null, range("2026-07-01", "2026-10-01")),
            Triple(RangePreset.THIS_YEAR, null, range("2026-01-01", "2027-01-01")),
            Triple(RangePreset.LAST_YEAR, null, range("2025-01-01", "2026-01-01")),
            Triple(RangePreset.MONTH_PICKER, "2026-03-15", range("2026-03-01", "2026-04-01")),
            Triple(RangePreset.YEAR_PICKER, "2024-06-10", range("2024-01-01", "2025-01-01")),
            Triple(RangePreset.CUSTOM, "2026-03-01", range("2026-03-01", "2026-03-06")),
        )
        // Nothing was left out of the table.
        assertEquals(RangePreset.entries.toSet(), table.map { it.first }.toSet())
        for ((preset, picked, expected) in table) {
            val end = if (preset == RangePreset.CUSTOM) "2026-03-05" else null
            assertEquals(preset.name, expected, resolve(preset, start = picked, end = end))
        }
        // The millis the queries use are local midnights, in the device's zone.
        val manila = ZoneId.of("Asia/Manila")
        val december = resolve(RangePreset.THIS_MONTH)
        assertEquals(
            d("2026-12-01").atStartOfDay(manila).toInstant().toEpochMilli(),
            december.startMillis(manila),
        )
        assertEquals(
            d("2027-01-01").atStartOfDay(manila).toInstant().toEpochMilli(),
            december.endMillisExclusive(manila),
        )
    }

    @Test
    fun relativePresetsRecomputeOnNewDay() {
        val relative = RangePreset.entries.filterNot { it.isFixed }
        val later = d("2027-02-10")
        for (preset in relative) {
            assertNotEquals(
                preset.name,
                resolve(preset, on = today),
                resolve(preset, on = later),
            )
        }
        // The case from the brief: "This month" opened a month later is the new month.
        assertEquals(range("2026-12-01", "2027-01-01"), resolve(RangePreset.THIS_MONTH, on = today))
        assertEquals(range("2027-01-01", "2027-02-01"), resolve(RangePreset.THIS_MONTH, on = d("2027-01-02")))
        // A fixed pick does not follow the date.
        for ((preset, start) in listOf(
            RangePreset.MONTH_PICKER to "2026-03-01",
            RangePreset.YEAR_PICKER to "2026-01-01",
            RangePreset.CUSTOM to "2026-03-01",
        )) {
            assertEquals(
                preset.name,
                resolve(preset, on = today, start = start, end = "2026-03-09"),
                resolve(preset, on = later, start = start, end = "2026-03-09"),
            )
        }
    }

    @Test
    fun monthPickerResolvesFullMonth() {
        assertEquals(range("2026-02-01", "2026-03-01"), resolve(RangePreset.MONTH_PICKER, start = "2026-02-10"))
        // Leap February, a 31-day month and a December that ends the year.
        assertEquals(range("2028-02-01", "2028-03-01"), resolve(RangePreset.MONTH_PICKER, start = "2028-02-29"))
        assertEquals(range("2026-07-01", "2026-08-01"), resolve(RangePreset.MONTH_PICKER, start = "2026-07-01"))
        val december = resolve(RangePreset.MONTH_PICKER, start = "2026-12-01")
        assertEquals(range("2026-12-01", "2027-01-01"), december)
        assertEquals(d("2026-12-31"), december.endInclusive)
    }

    @Test
    fun yearPickerResolvesFullYear() {
        assertEquals(range("2025-01-01", "2026-01-01"), resolve(RangePreset.YEAR_PICKER, start = "2025-07-04"))
        val leap = resolve(RangePreset.YEAR_PICKER, start = "2028-01-01")
        assertEquals(range("2028-01-01", "2029-01-01"), leap)
        assertEquals(366L, java.time.temporal.ChronoUnit.DAYS.between(leap.start, leap.endExclusive))
        assertEquals(d("2028-12-31"), leap.endInclusive)
    }

    @Test
    fun customRangeAcceptsAnyStartEnd() {
        assertEquals(range("2026-03-01", "2026-03-06"), resolve(RangePreset.CUSTOM, start = "2026-03-01", end = "2026-03-05"))
        // Either way round, and in the past, the future or across years.
        assertEquals(range("2026-03-01", "2026-03-06"), resolve(RangePreset.CUSTOM, start = "2026-03-05", end = "2026-03-01"))
        assertEquals(range("2031-05-01", "2031-05-02"), resolve(RangePreset.CUSTOM, start = "2031-05-01", end = "2031-05-01"))
        assertEquals(range("2026-12-30", "2027-01-03"), resolve(RangePreset.CUSTOM, start = "2026-12-30", end = "2027-01-02"))
        assertEquals(range("1999-01-01", "2026-12-20"), resolve(RangePreset.CUSTOM, start = "1999-01-01", end = "2026-12-19"))
        // With no dates it is the day it was opened on.
        assertEquals(range("2026-12-19", "2026-12-20"), resolve(RangePreset.CUSTOM))
    }

    @Test
    fun weekStartsOnMonday() {
        // Monday the 14th to Sunday the 20th is one week, whichever day of it you are on.
        for (offset in 0..6) {
            val day = d("2026-12-14").plusDays(offset.toLong())
            assertEquals(day.toString(), range("2026-12-14", "2026-12-21"), resolve(RangePreset.THIS_WEEK, on = day))
            assertEquals(day.toString(), range("2026-12-07", "2026-12-14"), resolve(RangePreset.LAST_WEEK, on = day))
        }
        // Sunday still belongs to the week that began on Monday; the next Monday starts a new one.
        assertEquals(DayOfWeek.MONDAY, resolve(RangePreset.THIS_WEEK, on = d("2026-12-20")).start.dayOfWeek)
        assertEquals(d("2026-12-21"), resolve(RangePreset.THIS_WEEK, on = d("2026-12-21")).start)
        // A week can straddle a month and a year.
        assertEquals(range("2026-12-28", "2027-01-04"), resolve(RangePreset.THIS_WEEK, on = d("2027-01-01")))
        assertEquals(range("2026-12-21", "2026-12-28"), resolve(RangePreset.LAST_WEEK, on = d("2027-01-01")))
    }

    @Test
    fun quarterBoundariesAreCalendarQuarters() {
        val quarters = listOf(
            "2026-01-01" to range("2026-01-01", "2026-04-01"),
            "2026-03-31" to range("2026-01-01", "2026-04-01"),
            "2026-04-01" to range("2026-04-01", "2026-07-01"),
            "2026-06-30" to range("2026-04-01", "2026-07-01"),
            "2026-07-01" to range("2026-07-01", "2026-10-01"),
            "2026-09-30" to range("2026-07-01", "2026-10-01"),
            "2026-10-01" to range("2026-10-01", "2027-01-01"),
            "2026-12-31" to range("2026-10-01", "2027-01-01"),
        )
        for ((day, expected) in quarters) {
            assertEquals(day, expected, resolve(RangePreset.THIS_QUARTER, on = d(day)))
        }
        // The quarter before, including across the turn of the year.
        assertEquals(range("2026-10-01", "2027-01-01"), resolve(RangePreset.LAST_QUARTER, on = d("2027-02-14")))
        assertEquals(range("2026-01-01", "2026-04-01"), resolve(RangePreset.LAST_QUARTER, on = d("2026-04-01")))
        assertEquals(range("2026-07-01", "2026-10-01"), resolve(RangePreset.LAST_QUARTER, on = d("2026-12-31")))
    }

    @Test
    fun last7DaysIsRollingWindowInclusiveOfToday() {
        val week = resolve(RangePreset.LAST_7_DAYS)
        assertEquals(d("2026-12-13"), week.start)
        assertEquals(today, week.endInclusive)
        assertEquals(7L, java.time.temporal.ChronoUnit.DAYS.between(week.start, week.endExclusive))
        assertTrue(today in week)
        assertTrue(d("2026-12-13") in week)
        assertFalse(d("2026-12-12") in week)
        assertFalse(d("2026-12-20") in week)
        // Rolling: the next day it has moved on by one, across a month end too.
        assertEquals(range("2026-12-14", "2026-12-21"), resolve(RangePreset.LAST_7_DAYS, on = d("2026-12-20")))
        assertEquals(range("2026-11-27", "2026-12-04"), resolve(RangePreset.LAST_7_DAYS, on = d("2026-12-03")))
        val month = resolve(RangePreset.LAST_30_DAYS)
        assertEquals(30L, java.time.temporal.ChronoUnit.DAYS.between(month.start, month.endExclusive))
        assertEquals(today, month.endInclusive)
    }

    @Test
    fun selectionPersistsAcrossRestart() {
        val file = folder.newFile("stats-range.preferences_pb").also { it.delete() }

        // Each call is a fresh store over the same file, closed again afterwards: an app restart.
        fun <T> session(use: suspend (PreferencesRepository) -> T): T = runBlocking {
            val job = Job()
            val store = PreferenceDataStoreFactory.create(
                scope = CoroutineScope(Dispatchers.IO + job),
            ) { file }
            try {
                use(PreferencesRepository(store))
            } finally {
                job.cancelAndJoin()
            }
        }

        // Nothing chosen yet: This month.
        assertEquals(RangeSelection(RangePreset.THIS_MONTH), session { it.statsRange.first() })

        val choices = listOf(
            RangeSelection(RangePreset.LAST_7_DAYS),
            RangeSelection(RangePreset.LAST_QUARTER),
            RangeSelection(RangePreset.MONTH_PICKER, d("2026-03-01")),
            RangeSelection(RangePreset.YEAR_PICKER, d("2024-01-01")),
            RangeSelection(RangePreset.CUSTOM, d("2026-03-01"), d("2026-03-05")),
            RangeSelection(RangePreset.THIS_MONTH),
        )
        for (choice in choices) {
            session { it.setStatsRange(choice) }
            assertTrue(file.exists())
            assertEquals(choice, session { it.statsRange.first() })
        }

        // A stored value this version cannot read falls back to the default.
        for (garbage in listOf("", "NOT_A_PRESET", "MONTH_PICKER", "MONTH_PICKER,abc", null)) {
            assertEquals(RangeSelection.DEFAULT, RangeSelection.decode(garbage))
        }
    }

    @Test
    fun resolvedPeriodLabelIsReadableForEachPreset() {
        fun label(preset: RangePreset, start: String? = null, end: String? = null, on: LocalDate = today) =
            PeriodLabels.resolved(
                RangeSelection(preset, start?.let(::d), end?.let(::d)),
                on, monday, Locale.US,
            )

        assertEquals("Today, Dec 19", label(RangePreset.TODAY))
        assertEquals("Yesterday, Dec 18", label(RangePreset.YESTERDAY))
        assertEquals("This week (Dec 14 – Dec 20, 2026)", label(RangePreset.THIS_WEEK))
        assertEquals("Last week (Dec 7 – Dec 13, 2026)", label(RangePreset.LAST_WEEK))
        assertEquals("Last 7 days (Dec 13 – Dec 19, 2026)", label(RangePreset.LAST_7_DAYS))
        assertEquals("Last 30 days (Nov 20 – Dec 19, 2026)", label(RangePreset.LAST_30_DAYS))
        assertEquals("This month (December 2026)", label(RangePreset.THIS_MONTH))
        assertEquals("Last month (November 2026)", label(RangePreset.LAST_MONTH))
        assertEquals("Last 3 months (Oct 1 – Dec 31, 2026)", label(RangePreset.LAST_3_MONTHS))
        assertEquals("This quarter (Q4 2026)", label(RangePreset.THIS_QUARTER))
        assertEquals("Last quarter (Q3 2026)", label(RangePreset.LAST_QUARTER))
        assertEquals("This year (2026)", label(RangePreset.THIS_YEAR))
        assertEquals("Last year (2025)", label(RangePreset.LAST_YEAR))
        assertEquals("December 2026", label(RangePreset.MONTH_PICKER, "2026-12-01"))
        assertEquals("2024", label(RangePreset.YEAR_PICKER, "2024-01-01"))
        assertEquals("Mar 3 – Mar 9, 2026", label(RangePreset.CUSTOM, "2026-03-03", "2026-03-09"))
        assertEquals("Mar 3, 2026", label(RangePreset.CUSTOM, "2026-03-03", "2026-03-03"))
        assertEquals("Dec 30, 2026 – Jan 2, 2027", label(RangePreset.CUSTOM, "2026-12-30", "2027-01-02"))

        // Every option has a label, and none shows a stray null or an empty bracket.
        for (preset in RangePreset.entries) {
            val text = label(preset, "2026-03-01", "2026-03-09")
            assertTrue("$preset: \"$text\"", text.isNotBlank() && "null" !in text && "()" !in text)
            assertTrue(PeriodLabels.optionName(preset).isNotBlank())
        }
        // The chip names the picked month or year, and the plain options by name.
        val march = RangeSelection(RangePreset.MONTH_PICKER, d("2026-03-01"))
        assertEquals("March 2026", PeriodLabels.short(march, today, Locale.US))
        assertEquals("Last 7 days", PeriodLabels.short(RangeSelection(RangePreset.LAST_7_DAYS), today, Locale.US))
    }
}
