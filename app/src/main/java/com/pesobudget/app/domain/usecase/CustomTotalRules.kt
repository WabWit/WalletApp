package com.pesobudget.app.domain.usecase

import com.pesobudget.app.domain.csv.CsvImportPlanner

/** Rules for the name of a custom total. */
object CustomTotalRules {
    const val MAX_NAME_LENGTH = 40

    /** Trims, and turns line breaks into spaces. Never shortens: a long name is refused. */
    fun normalize(name: String): String = name.replace('\n', ' ').replace('\r', ' ').trim()

    /** What is wrong with a name that was normalized, or null. */
    fun nameError(name: String): String? = when {
        name.isEmpty() -> "Enter a name."
        name.length > MAX_NAME_LENGTH -> "Use $MAX_NAME_LENGTH characters or fewer."
        else -> null
    }

    /** Names that share a key clash. Folds ASCII letters only, like the database does. */
    fun nameKey(name: String): String = CsvImportPlanner.nameKey(name)
}
