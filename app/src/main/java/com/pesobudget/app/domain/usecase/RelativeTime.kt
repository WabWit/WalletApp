package com.pesobudget.app.domain.usecase

/**
 * The times the relative-time picker works out. Plain epoch milliseconds in, one out: the result
 * is an ordinary date and time, with nothing remembered about the transactions it came from.
 */
object RelativeTime {
    /** The most minutes the picker accepts. */
    const val MAX_MINUTES = 100_000L

    private const val MILLIS_PER_MINUTE = 60_000L

    /** [minutes] before [anchor]. A result in the future is as good as any other. */
    fun minutesBefore(anchor: Long, minutes: Long): Long = anchor - minutes * MILLIS_PER_MINUTE

    /** Halfway between [first] and [second], in either order; a half millisecond rounds up. */
    fun between(first: Long, second: Long): Long = Math.floorDiv(first + second + 1, 2L)

    /** What was typed into the custom minutes field. */
    sealed interface Minutes {
        data class Valid(val value: Long) : Minutes
        data object Empty : Minutes
        data object Negative : Minutes
        data object TooLarge : Minutes
        data object NotANumber : Minutes

        /** Why it cannot be used, for the field; null for a usable number or an empty field. */
        val error: String?
            get() = when (this) {
                is Valid, Empty -> null
                Negative -> "Minutes can't be negative."
                TooLarge -> "Use at most $MAX_MINUTES minutes."
                NotANumber -> "Enter a whole number of minutes."
            }
    }

    /** Zero up to [MAX_MINUTES] is usable; zero gives the anchor's own time. */
    fun parseMinutes(text: String): Minutes {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return Minutes.Empty
        val negative = trimmed.startsWith("-")
        val digits = trimmed.removePrefix("-")
        if (digits.isEmpty() || !digits.all { it in '0'..'9' }) return Minutes.NotANumber
        if (negative) return if (digits.all { it == '0' }) Minutes.Valid(0) else Minutes.Negative
        // Leading zeros and very long numbers must not overflow.
        val value = digits.trimStart('0').ifEmpty { "0" }
        if (value.length > MAX_MINUTES.toString().length) return Minutes.TooLarge
        val number = value.toLong()
        return if (number > MAX_MINUTES) Minutes.TooLarge else Minutes.Valid(number)
    }
}
