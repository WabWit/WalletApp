package com.pesobudget.app.domain.usecase

/** Shared clean-up for wallet, category and tag names. */
object NameRules {
    const val MAX_LENGTH = 60

    /** Separates tags in CSV, so a tag name may not contain it. */
    const val TAG_SEPARATOR = '|'

    fun normalize(name: String): String =
        name.replace('\n', ' ').replace('\r', ' ').trim().take(MAX_LENGTH).trim()
}
