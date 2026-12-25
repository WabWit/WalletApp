package com.pesobudget.app.domain.money

import java.math.BigInteger

/** What a typed amount comes to. */
sealed interface MoneyExpressionResult {
    /** The expression's value in centavos, rounded half-up. */
    data class Valid(val centavos: Long) : MoneyExpressionResult

    /** Not an amount; [reason] says why, in words fit to show. */
    data class Invalid(val reason: String) : MoneyExpressionResult

    /** Nothing was typed. */
    data object Empty : MoneyExpressionResult
}

/**
 * Quick arithmetic for amount fields: numbers, `+ - * /`, parentheses and unary minus, with the
 * usual precedence. `1000+250`, `(2+3)*4` and `100/3` all work; percentages, exponents,
 * functions and variables do not.
 *
 * The expression is evaluated exactly, as a fraction, and rounded once at the end to the nearest
 * centavo (a half centavo rounds away from zero), so `100/3` is ₱33.33 and `100.005` is ₱100.01.
 * Nothing here is floating point.
 */
object MoneyExpression {
    const val TOO_LARGE = "Amount too large"
    const val INVALID = "Enter a valid amount"
    const val DIVISION_BY_ZERO = "Division by zero"

    /** The longest expression a field takes, whitespace aside. */
    const val MAX_LENGTH = 120

    private val LIMIT = BigInteger.valueOf(Money.MAX_CENTAVOS)

    /** Evaluates [text]. Blank text is [MoneyExpressionResult.Empty]. */
    fun evaluate(text: String): MoneyExpressionResult {
        val source = normalize(text).filterNot { it.isWhitespace() }
        if (source.isEmpty()) return MoneyExpressionResult.Empty
        if (source.length > MAX_LENGTH) return MoneyExpressionResult.Invalid(INVALID)
        return try {
            val value = Parser(source).parse()
            val centavos = roundToCentavos(value)
            if (centavos.abs() > LIMIT) {
                MoneyExpressionResult.Invalid(TOO_LARGE)
            } else {
                MoneyExpressionResult.Valid(centavos.toLong())
            }
        } catch (e: ParseFailure) {
            MoneyExpressionResult.Invalid(e.reason)
        }
    }

    /** The centavos [text] comes to, or null when it is blank or not an amount. */
    fun centavos(text: String): Long? = (evaluate(text) as? MoneyExpressionResult.Valid)?.centavos

    /**
     * Cleans up text typed into an amount field: digits, `.`, `+ - * /` and parentheses.
     * The signs `−`, `×` and `÷` become `- * /`; anything else, spaces included, is dropped.
     */
    fun sanitizeInput(text: String): String {
        val kept = StringBuilder()
        for (c in normalize(text)) {
            if (c in '0'..'9' || c in ".+-*/()") kept.append(c)
        }
        return kept.take(MAX_LENGTH).toString()
    }

    private fun normalize(text: String): String =
        text.replace('−', '-').replace('×', '*').replace('÷', '/')

    private fun roundToCentavos(value: Ratio): BigInteger {
        val scaled = value.numerator.abs() * HUNDRED
        val (quotient, remainder) = scaled.divideAndRemainder(value.denominator)
        val rounded = if (remainder * TWO >= value.denominator) quotient + BigInteger.ONE else quotient
        return if (value.numerator.signum() < 0) rounded.negate() else rounded
    }

    private val HUNDRED = BigInteger.valueOf(100)
    private val TWO = BigInteger.valueOf(2)

    private class ParseFailure(val reason: String) : Exception(reason, null, false, false)

    /** An exact fraction with a positive denominator, in lowest terms. */
    private class Ratio(numerator: BigInteger, denominator: BigInteger) {
        val numerator: BigInteger
        val denominator: BigInteger

        init {
            val divisor = numerator.gcd(denominator).takeIf { it.signum() != 0 } ?: BigInteger.ONE
            val sign = if (denominator.signum() < 0) BigInteger.ONE.negate() else BigInteger.ONE
            this.numerator = numerator / divisor * sign
            this.denominator = denominator / divisor * sign
        }

        operator fun plus(o: Ratio) =
            Ratio(numerator * o.denominator + o.numerator * denominator, denominator * o.denominator)

        operator fun minus(o: Ratio) =
            Ratio(numerator * o.denominator - o.numerator * denominator, denominator * o.denominator)

        operator fun times(o: Ratio) =
            Ratio(numerator * o.numerator, denominator * o.denominator)

        operator fun div(o: Ratio): Ratio {
            if (o.numerator.signum() == 0) throw ParseFailure(DIVISION_BY_ZERO)
            return Ratio(numerator * o.denominator, denominator * o.numerator)
        }

        operator fun unaryMinus() = Ratio(numerator.negate(), denominator)
    }

    /** Recursive descent over `expr := term (('+'|'-') term)*`, `term := factor (('*'|'/') factor)*`. */
    private class Parser(private val text: String) {
        private var pos = 0

        fun parse(): Ratio {
            val value = expression()
            if (pos != text.length) throw ParseFailure(INVALID)
            return value
        }

        private fun peek(): Char? = text.getOrNull(pos)

        private fun expression(): Ratio {
            var value = term()
            while (true) {
                when (peek()) {
                    '+' -> { pos++; value += term() }
                    '-' -> { pos++; value -= term() }
                    else -> return value
                }
            }
        }

        private fun term(): Ratio {
            var value = factor()
            while (true) {
                when (peek()) {
                    '*' -> { pos++; value *= factor() }
                    '/' -> { pos++; value /= factor() }
                    else -> return value
                }
            }
        }

        private fun factor(): Ratio = when (peek()) {
            '-' -> { pos++; -factor() }
            '(' -> {
                pos++
                val inner = expression()
                if (peek() != ')') throw ParseFailure(INVALID)
                pos++
                inner
            }
            else -> number()
        }

        /** Digits with an optional single `.`; `12.` and `.5` are accepted as typed mid-way. */
        private fun number(): Ratio {
            val start = pos
            while (peek()?.let { it in '0'..'9' } == true) pos++
            val whole = text.substring(start, pos)
            var fraction = ""
            if (peek() == '.') {
                pos++
                val fractionStart = pos
                while (peek()?.let { it in '0'..'9' } == true) pos++
                fraction = text.substring(fractionStart, pos)
            }
            if (whole.isEmpty() && fraction.isEmpty()) throw ParseFailure(INVALID)
            return Ratio(
                BigInteger(whole + fraction),
                BigInteger.TEN.pow(fraction.length),
            )
        }
    }
}
