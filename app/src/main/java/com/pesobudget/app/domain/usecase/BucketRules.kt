package com.pesobudget.app.domain.usecase

/** Rules for savings bucket names, shared by the editor, the repository and restore. */
object BucketRules {
    const val MAX_NAME_LENGTH = 40

    /** Suggested for the first bucket during onboarding. */
    const val DEFAULT_NAME = "Savings"

    fun normalize(name: String): String = name.replace('\n', ' ').replace('\r', ' ').trim()

    /** Why an already normalised [name] cannot be used, or null. */
    fun nameError(name: String): String? = when {
        name.isEmpty() -> "Enter a bucket name."
        name.length > MAX_NAME_LENGTH ->
            "A bucket name can be at most $MAX_NAME_LENGTH characters."
        else -> null
    }

    /** Names are unique within a wallet regardless of capitals. */
    fun sameName(first: String, second: String): Boolean =
        first.equals(second, ignoreCase = true)
}
