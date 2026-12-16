package com.pesobudget.app.domain.model

import java.time.LocalDateTime

data class CsvSplit(
    val category: String,
    val amount: Long,
    val note: String? = null,
    val tags: List<String> = emptyList(),
    /** `excluded_from_stats` of this split's own row. */
    val excludedFromStatistics: Boolean = false,
)

/** A transaction as it appears in CSV: referenced by names, with no database ids. */
data class CsvTransaction(
    val dateTime: LocalDateTime,
    val type: TransactionType,
    val wallet: String,
    val toWallet: String? = null,
    val amount: Long,
    val fee: Long = 0,
    val feePayer: FeePayer = FeePayer.SOURCE,
    val note: String? = null,
    val splits: List<CsvSplit> = emptyList(),
)

/** [line] is the 1-based line in the file where the offending row starts. */
data class CsvError(val line: Int, val message: String)

/** Import is allowed only when [errors] is empty. */
data class CsvParseResult(
    val transactions: List<CsvTransaction>,
    val errors: List<CsvError>,
) {
    val isValid: Boolean get() = errors.isEmpty()
}
