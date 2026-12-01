package com.pesobudget.app.domain.usecase

/** Rules for savings bucket names, shared by the repository and restore. */
object BucketRules {
    const val MAX_NAME_LENGTH = 40

    fun normalize(name: String): String = name.replace('\n', ' ').replace('\r', ' ').trim()

    /** Why an already normalised [name] cannot be used, or null. */
    fun nameError(name: String): String? = when {
        name.isEmpty() -> "Enter a bucket name."
        name.length > MAX_NAME_LENGTH ->
            "A bucket name can be at most $MAX_NAME_LENGTH characters."
        else -> null
    }

    /** Equal keys are the same name: capitals are ignored, in any alphabet. */
    fun nameKey(name: String): String =
        String(CharArray(name.length) { name[it].uppercaseChar().lowercaseChar() })

    /** Names are unique within a wallet regardless of capitals. */
    fun sameName(first: String, second: String): Boolean = nameKey(first) == nameKey(second)
}
