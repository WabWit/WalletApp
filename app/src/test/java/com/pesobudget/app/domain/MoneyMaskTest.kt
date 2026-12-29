package com.pesobudget.app.domain

import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.MoneyMask
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class MoneyMaskTest {
    @After
    fun showAgain() {
        MoneyMask.isHidden = { false }
    }

    @Test
    fun nothingIsHiddenByDefault() {
        assertEquals("₱1,234.56", Money.format(123_456))
        assertEquals("-₱5.00", Money.format(-500))
        assertEquals("₱1.2K", Money.formatAxis(123_456))
    }

    @Test
    fun hiddenAmountsAreAllTheSameMask() {
        MoneyMask.isHidden = { true }
        assertEquals("₱••••••", Money.format(123_456))
        assertEquals("₱••••••", Money.format(-500))
        assertEquals("₱••••••", Money.format(0, showPlus = true))
        assertEquals("₱••••••", Money.formatAxis(5_000_000))
    }

    @Test
    fun typedTextAndFilesAreNeverMasked() {
        MoneyMask.isHidden = { true }
        assertEquals("₱750.00", Money.formatVisible(75_000))
        assertEquals("1234.56", Money.toPlain(123_456))
        assertEquals(123_456L, Money.parse("1,234.56"))
    }

    @Test
    fun theAnswerIsReadEachTime() {
        var hidden = false
        MoneyMask.isHidden = { hidden }
        assertEquals("₱1.00", Money.format(100))
        hidden = true
        assertEquals("₱••••••", Money.format(100))
        hidden = false
        assertEquals("₱1.00", Money.format(100))
    }
}
