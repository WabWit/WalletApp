package com.pesobudget.app.domain.usecase

/** Rules for the name of a transaction preset: the same as for a custom total. */
object PresetRules {
    const val MAX_NAME_LENGTH = CustomTotalRules.MAX_NAME_LENGTH

    /** Trims, and turns line breaks into spaces. Never shortens: a long name is refused. */
    fun normalize(name: String): String = CustomTotalRules.normalize(name)

    /** What is wrong with a name that was normalized, or null. */
    fun nameError(name: String): String? = CustomTotalRules.nameError(name)

    /** Names that share a key clash. Folds ASCII letters only, like the database does. */
    fun nameKey(name: String): String = CustomTotalRules.nameKey(name)
}
