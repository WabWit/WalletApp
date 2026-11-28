package com.pesobudget.app.domain.money

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTest {
    @Test
    fun formatsPesos() {
        assertEquals("₱0.00", Money.format(0))
        assertEquals("₱0.05", Money.format(5))
        assertEquals("₱1,234.56", Money.format(123_456))
        assertEquals("₱1,000,000.00", Money.format(100_000_000))
        assertEquals("-₱0.50", Money.format(-50))
        assertEquals("-₱1,234.56", Money.format(-123_456))
        assertEquals("+₱1.00", Money.format(100, showPlus = true))
    }

    @Test
    fun parsesValidInput() {
        assertEquals(123_456L, Money.parse("1234.56"))
        assertEquals(123_456L, Money.parse("₱1,234.56"))
        assertEquals(123_450L, Money.parse("1234.5"))
        assertEquals(1_200L, Money.parse("12."))
        assertEquals(50L, Money.parse(".5"))
        assertEquals(-123_456L, Money.parse("-₱1,234.56"))
        assertEquals(Money.MAX_CENTAVOS, Money.parse("999999999999.99"))
    }

    @Test
    fun rejectsInvalidInput() {
        for (bad in listOf("", ".", "abc", "1.234", "1,00", "1.2.3", "--1", "1000000000000", "1e5")) {
            assertNull(bad, Money.parse(bad))
        }
    }

    @Test
    fun typedInputIsCleanedUp() {
        assertEquals("1234.56", Money.sanitizeInput("1,234.567"))
        assertEquals("1.23", Money.sanitizeInput("1.2.3"))
        assertEquals(".5", Money.sanitizeInput("-.5abc"))
        assertEquals("999999999999", Money.sanitizeInput("9999999999999"))
        assertEquals("", Money.sanitizeInput("₱"))
    }

    @Test
    fun plainFormRoundTrips() {
        for (value in listOf(0L, 1L, 99L, 100L, -5L, 123_456_789L, Money.MAX_CENTAVOS)) {
            assertEquals(value, Money.parse(Money.toPlain(value)))
        }
    }

    @Test
    fun axisLabelsAreShort() {
        assertEquals("₱0", Money.formatAxis(0))
        assertEquals("₱0", Money.formatAxis(-50))
        assertEquals("₱850", Money.formatAxis(85_099))
        assertEquals("₱1K", Money.formatAxis(100_000))
        assertEquals("-₱1.2K", Money.formatAxis(-125_000))
        assertEquals("₱3M", Money.formatAxis(300_000_000))
        assertEquals("₱2.5B", Money.formatAxis(250_000_000_000))
    }
}
