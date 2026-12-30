package com.pesobudget.app.domain.model

/** How History shows its transactions. */
enum class HistoryViewMode {
    /** One row per transaction under day headers. */
    GROUPED,

    /** One row per split under day headers. */
    EXPANDED,

    /** A month grid of daily nets, with the chosen day's transactions below it. */
    CALENDAR,
}
