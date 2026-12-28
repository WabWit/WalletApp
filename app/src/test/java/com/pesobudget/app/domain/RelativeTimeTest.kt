package com.pesobudget.app.domain

import com.pesobudget.app.domain.usecase.RelativeTime
import com.pesobudget.app.domain.usecase.RelativeTime.Minutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RelativeTimeTest {
    private val anchor = 1_800_000_000_000L

    @Test
    fun minutesBeforeSubtractsWholeMinutes() {
        assertEquals(anchor - 600_000, RelativeTime.minutesBefore(anchor, 10))
        assertEquals(anchor - 1_800_000, RelativeTime.minutesBefore(anchor, 30))
        assertEquals(anchor - 3_600_000, RelativeTime.minutesBefore(anchor, 60))
    }

    @Test
    fun zeroMinutesIsTheAnchorItself() {
        assertEquals(anchor, RelativeTime.minutesBefore(anchor, 0))
    }

    @Test
    fun largestAllowedNumberOfMinutesDoesNotOverflow() {
        assertEquals(
            anchor - 100_000L * 60_000L,
            RelativeTime.minutesBefore(anchor, RelativeTime.MAX_MINUTES),
        )
    }

    @Test
    fun betweenIsTheMiddleInEitherOrder() {
        assertEquals(1_000L + 500, RelativeTime.between(1_000, 2_000))
        assertEquals(RelativeTime.between(1_000, 2_000), RelativeTime.between(2_000, 1_000))
    }

    @Test
    fun betweenRoundsAHalfMillisecondUp() {
        assertEquals(1_501L, RelativeTime.between(1_000, 2_001))
        assertEquals(1_001L, RelativeTime.between(1_000, 1_001))
    }

    @Test
    fun betweenTheSameTimeIsThatTime() {
        assertEquals(anchor, RelativeTime.between(anchor, anchor))
    }

    @Test
    fun minutesAreParsedWithinTheirBounds() {
        assertEquals(Minutes.Valid(1), RelativeTime.parseMinutes("1"))
        assertEquals(Minutes.Valid(0), RelativeTime.parseMinutes("0"))
        assertEquals(Minutes.Valid(0), RelativeTime.parseMinutes("-0"))
        assertEquals(Minutes.Valid(45), RelativeTime.parseMinutes(" 045 "))
        assertEquals(Minutes.Valid(100_000), RelativeTime.parseMinutes("100000"))
    }

    @Test
    fun badMinutesAreToldApart() {
        assertEquals(Minutes.Empty, RelativeTime.parseMinutes(""))
        assertEquals(Minutes.Empty, RelativeTime.parseMinutes("   "))
        assertEquals(Minutes.Negative, RelativeTime.parseMinutes("-5"))
        assertEquals(Minutes.TooLarge, RelativeTime.parseMinutes("100001"))
        assertEquals(Minutes.TooLarge, RelativeTime.parseMinutes("99999999999999999999999"))
        assertEquals(Minutes.NotANumber, RelativeTime.parseMinutes("abc"))
        assertEquals(Minutes.NotANumber, RelativeTime.parseMinutes("-"))
        assertEquals(Minutes.NotANumber, RelativeTime.parseMinutes("1.5"))
        assertEquals(Minutes.NotANumber, RelativeTime.parseMinutes("1e3"))
    }

    @Test
    fun onlyBadInputHasAnError() {
        assertNull(RelativeTime.parseMinutes("").error)
        assertNull(RelativeTime.parseMinutes("30").error)
        assertEquals("Minutes can't be negative.", RelativeTime.parseMinutes("-1").error)
    }
}
