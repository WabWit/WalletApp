package com.pesobudget.app.domain.period

import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate

class RangeSelectionTest {
    // A Saturday.
    private val today = LocalDate.parse("2026-11-28")

    private fun resolve(
        preset: RangePreset,
        start: String? = null,
        end: String? = null,
        first: DayOfWeek = DayOfWeek.SUNDAY,
    ) = RangeSelection(preset, start?.let(LocalDate::parse), end?.let(LocalDate::parse))
        .resolve(today, first)

    private fun range(start: String, endExclusive: String) =
        DateRange(LocalDate.parse(start), LocalDate.parse(endExclusive))

    @Test
    fun presets() {
        assertEquals(range("2026-11-28", "2026-11-29"), resolve(RangePreset.TODAY))
        assertEquals(range("2026-11-22", "2026-11-29"), resolve(RangePreset.THIS_WEEK))
        assertEquals(
            range("2026-11-23", "2026-11-30"),
            resolve(RangePreset.THIS_WEEK, first = DayOfWeek.MONDAY),
        )
        assertEquals(range("2026-11-01", "2026-12-01"), resolve(RangePreset.THIS_MONTH))
        assertEquals(range("2026-10-01", "2026-11-01"), resolve(RangePreset.LAST_MONTH))
        assertEquals(range("2026-09-01", "2026-12-01"), resolve(RangePreset.LAST_3_MONTHS))
        assertEquals(range("2026-01-01", "2027-01-01"), resolve(RangePreset.THIS_YEAR))
    }

    @Test
    fun customEndIsInclusiveAndOrderDoesNotMatter() {
        val expected = range("2026-03-01", "2026-03-06")
        assertEquals(expected, resolve(RangePreset.CUSTOM, "2026-03-01", "2026-03-05"))
        assertEquals(expected, resolve(RangePreset.CUSTOM, "2026-03-05", "2026-03-01"))
        assertEquals(range("2026-03-01", "2026-03-02"), resolve(RangePreset.CUSTOM, "2026-03-01"))
    }
}
