package com.pesobudget.app.domain.money

import kotlin.math.abs

/** Philippine peso helpers. Every amount is a [Long] number of centavos. */
object Money {
    /** Largest amount a single input may hold: ₱999,999,999,999.99. */
    const val MAX_CENTAVOS: Long = 99_999_999_999_999L

    private val INPUT = Regex("""^(-)?\s*₱?\s*(\d{1,3}(?:,\d{3})+|\d*)(?:\.(\d{0,2}))?$""")

    /**
     * Formats as `₱1,234.56`, or `-₱1,234.56` when negative; `₱••••••` while amounts are hidden
     * (see [MoneyMask]). For anything shown to the person, which is nearly everything.
     */
    fun format(centavos: Long, showPlus: Boolean = false): String =
        if (MoneyMask.isHidden()) MoneyMask.MASKED else formatVisible(centavos, showPlus)

    /** [format] that is never masked: for what the person is typing, like an expression's total. */
    fun formatVisible(centavos: Long, showPlus: Boolean = false): String {
        val sign = when {
            centavos < 0 -> "-"
            showPlus && centavos > 0 -> "+"
            else -> ""
        }
        val whole = abs(centavos / 100).toString()
        val grouped = whole.reversed().chunked(3).joinToString(",").reversed()
        return "$sign₱$grouped.${fraction(centavos)}"
    }

    /** Short whole-peso form for chart axes, e.g. `₱850`, `₱1.2K`, `₱3M`. Truncates. */
    fun formatAxis(centavos: Long): String {
        if (MoneyMask.isHidden()) return MoneyMask.MASKED
        val pesos = abs(centavos / 100)
        val sign = if (centavos < 0 && pesos > 0) "-" else ""
        val (unit, suffix) = when {
            pesos >= 1_000_000_000 -> 1_000_000_000L to "B"
            pesos >= 1_000_000 -> 1_000_000L to "M"
            pesos >= 1_000 -> 1_000L to "K"
            else -> return "$sign₱$pesos"
        }
        val tenths = pesos * 10 / unit
        val decimal = if (tenths % 10 == 0L) "" else ".${tenths % 10}"
        return "$sign₱${tenths / 10}$decimal$suffix"
    }

    /** Plain decimal pesos without symbol or grouping, e.g. `-1234.56`. */
    fun toPlain(centavos: Long): String {
        val sign = if (centavos < 0) "-" else ""
        return "$sign${abs(centavos / 100)}.${fraction(centavos)}"
    }

    /**
     * Parses user or CSV input into centavos. Returns null for anything that is not a
     * number with at most two decimal places within [MAX_CENTAVOS].
     */
    fun parse(text: String): Long? {
        val match = INPUT.matchEntire(text.trim()) ?: return null
        val (minus, wholeText, fractionText) = match.destructured
        val wholeDigits = wholeText.replace(",", "")
        if (wholeDigits.isEmpty() && fractionText.isEmpty()) return null
        val whole = if (wholeDigits.isEmpty()) 0L else wholeDigits.toLongOrNull() ?: return null
        if (whole > MAX_CENTAVOS / 100) return null
        val centavos = whole * 100 + fractionText.padEnd(2, '0').toLong()
        return if (minus.isEmpty()) centavos else -centavos
    }

    private fun fraction(centavos: Long): String =
        abs(centavos % 100).toString().padStart(2, '0')
}
