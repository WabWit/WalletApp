package com.pesobudget.app.domain.money

import com.pesobudget.app.domain.money.MoneyExpressionResult.Empty
import com.pesobudget.app.domain.money.MoneyExpressionResult.Invalid
import com.pesobudget.app.domain.money.MoneyExpressionResult.Valid
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoneyExpressionTest {
    private fun centavos(text: String): Long {
        val result = MoneyExpression.evaluate(text)
        assertTrue("$text gave $result", result is Valid)
        return (result as Valid).centavos
    }

    private fun assertInvalid(text: String, reason: String? = null) {
        val result = MoneyExpression.evaluate(text)
        assertTrue("\"$text\" gave $result", result is Invalid)
        if (reason != null) assertEquals(reason, (result as Invalid).reason)
        assertNull(MoneyExpression.centavos(text))
    }

    @Test
    fun precedenceAndParentheses() {
        assertEquals(1_400L, centavos("2+3*4"))
        assertEquals(2_000L, centavos("(2+3)*4"))
        assertEquals(1_000L, centavos("20/2"))
        assertEquals(125_000L, centavos("1000+250"))
        assertEquals(125_000L, centavos(" 1000 + 250 "))
        assertEquals(2_400L, centavos("((2+3)*4)+4"))
        // The signs on the operator buttons mean the same as the keyboard's.
        assertEquals(4_900L, centavos("10×5−2÷2"))
    }

    @Test
    fun unaryMinusAndSubtraction() {
        assertEquals(500L, centavos("-5+10"))
        assertEquals(2_500L, centavos("100-50-25"))
        assertEquals(-600L, centavos("2*-3"))
        assertEquals(800L, centavos("5--3"))
        assertEquals(-500L, centavos("-(2+3)"))
        assertEquals(-500L, centavos("-5"))
    }

    @Test
    fun decimalsAndRoundingHalfUp() {
        assertEquals(10_050L, centavos("100.5"))
        assertEquals(3_333L, centavos("100/3"))
        assertEquals(6_667L, centavos("200/3"))
        // A half centavo rounds up, and away from zero for a negative amount.
        assertEquals(10_001L, centavos("100.005"))
        assertEquals(10_000L, centavos("100.004"))
        assertEquals(1L, centavos("0.005"))
        assertEquals(0L, centavos("0.004"))
        assertEquals(-10_001L, centavos("-100.005"))
        // Rounded once at the end, not at each step: a third plus a third plus a third is one.
        assertEquals(100L, centavos("1/3+1/3+1/3"))
        // Numbers as they are typed on the way to the full amount.
        assertEquals(1_200L, centavos("12."))
        assertEquals(50L, centavos(".5"))
    }

    @Test
    fun divisionByZeroIsInvalid() {
        assertInvalid("5/0", MoneyExpression.DIVISION_BY_ZERO)
        assertInvalid("5/(2-2)", MoneyExpression.DIVISION_BY_ZERO)
        assertInvalid("1/0.00")
        assertEquals(0L, centavos("0/5"))
    }

    @Test
    fun emptyInputIsEmpty() {
        assertEquals(Empty, MoneyExpression.evaluate(""))
        assertEquals(Empty, MoneyExpression.evaluate("   "))
        assertNull(MoneyExpression.centavos(""))
    }

    @Test
    fun garbageIsInvalid() {
        for (bad in listOf(
            "abc", "5++", "(", ")", "()", "5+", "*5", "2*", "5)", "(5", "1.2.3", ".", "5+*3",
            "2^3", "50%", "+5", "1e5", "5,5",
        )) {
            assertInvalid(bad, MoneyExpression.INVALID)
        }
        assertInvalid("1".repeat(MoneyExpression.MAX_LENGTH + 1))
    }

    @Test
    fun amountOverCapIsInvalid() {
        assertInvalid("1000000000000", MoneyExpression.TOO_LARGE)
        assertInvalid("-1000000000000", MoneyExpression.TOO_LARGE)
        assertInvalid("999999999999.99+0.01", MoneyExpression.TOO_LARGE)
        assertInvalid("999999999999.995", MoneyExpression.TOO_LARGE)
        assertInvalid("500000000000*2", MoneyExpression.TOO_LARGE)
    }

    @Test
    fun capsBoundaryIsAccepted() {
        assertEquals(99_999_999_999_999L, centavos("999999999999.99"))
        assertEquals(-99_999_999_999_999L, centavos("-999999999999.99"))
        assertEquals(99_999_999_999_999L, centavos("999999999999.99*1"))
        // Arithmetic is exact, so a huge step on the way to a small amount is fine.
        assertEquals(0L, centavos("99999999999999999999*0"))
        assertEquals(100L, centavos("99999999999999999999/99999999999999999999"))
    }

    @Test
    fun typedInputIsCleanedUp() {
        assertEquals("1234.567", MoneyExpression.sanitizeInput("1,234.567"))
        assertEquals("1000+250", MoneyExpression.sanitizeInput("1 000+250"))
        assertEquals("(2+3)*4/5-1", MoneyExpression.sanitizeInput("(2+3)×4÷5−1"))
        assertEquals("5", MoneyExpression.sanitizeInput("₱5abc"))
        assertEquals("", MoneyExpression.sanitizeInput("₱"))
        assertEquals(
            MoneyExpression.MAX_LENGTH,
            MoneyExpression.sanitizeInput("9".repeat(500)).length,
        )
    }
}
