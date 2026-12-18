package com.pesobudget.app.domain.csv

import com.pesobudget.app.domain.model.CsvError
import com.pesobudget.app.domain.model.CsvParseResult
import com.pesobudget.app.domain.model.CsvSplit
import com.pesobudget.app.domain.model.CsvTransaction
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.walletOf
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.usecase.NameRules
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException

/**
 * Reads and writes the transaction CSV. One row per split; a transfer is a single row.
 * A split transaction is a run of consecutive rows with identical shared columns whose
 * split amounts add up to the transaction amount. The `wallet` column of an expense or income
 * row is the wallet of that row's split, so the rows of one transaction may differ in it; the
 * first row's wallet stands for the transaction. A transfer's is its source.
 */
object CsvCodec {
    private const val EXCLUDED_COLUMN = "excluded_from_stats"
    val HEADER = listOf(
        "date", "time", "type", "wallet", "to_wallet", "amount", "fee", "fee_payer",
        "category", "split_amount", "split_note", "tags", "note", EXCLUDED_COLUMN,
    )

    /** Files written before [EXCLUDED_COLUMN] existed are still read. */
    private val OLDER_HEADER = HEADER - EXCLUDED_COLUMN
    private const val TAG_SEPARATOR = "|"
    private val WALLET_INDEX = HEADER.indexOf("wallet")

    fun export(transactions: List<CsvTransaction>): String = buildString {
        appendRow(HEADER)
        for (t in transactions) {
            val transfer = t.type == TransactionType.TRANSFER
            val shared = listOf(
                t.dateTime.toLocalDate().format(DateTimeFormatter.ISO_LOCAL_DATE),
                t.dateTime.toLocalTime().format(DateTimeFormatter.ISO_LOCAL_TIME),
                t.type.name,
                t.wallet,
                if (transfer) t.toWallet.orEmpty() else "",
                Money.toPlain(t.amount),
                if (transfer) Money.toPlain(t.fee) else "",
                if (transfer) t.feePayer.name else "",
            )
            if (transfer) {
                // A transfer has no splits, so there is nothing to hide.
                appendRow(shared + listOf("", "", "", "", t.note.orEmpty(), "0"))
            } else {
                for (s in t.splits) {
                    // Each row of a split transaction names its own split's wallet.
                    appendRow(
                        shared.toMutableList().also { it[WALLET_INDEX] = t.walletOf(s) } + listOf(
                            s.category,
                            Money.toPlain(s.amount),
                            s.note.orEmpty(),
                            s.tags.joinToString(TAG_SEPARATOR),
                            t.note.orEmpty(),
                            if (s.excludedFromStatistics) "1" else "0",
                        ),
                    )
                }
            }
        }
    }

    fun parse(text: String): CsvParseResult {
        val errors = mutableListOf<CsvError>()
        val records = tokenize(text.removePrefix("\uFEFF"), errors)
        if (errors.isNotEmpty()) return CsvParseResult(emptyList(), errors)

        val header = records.firstOrNull()?.fields?.map { it.trim().lowercase() }
        if (header == null || (header != HEADER && header != OLDER_HEADER)) {
            val message = "Header must be exactly: ${HEADER.joinToString(",")} " +
                "(the last column may be left out)"
            return CsvParseResult(emptyList(), listOf(CsvError(1, message)))
        }

        val transactions = mutableListOf<CsvTransaction>()
        var pending: Pending? = null

        fun abandonPending() {
            pending?.let {
                errors += CsvError(
                    it.line,
                    "Split amounts total ${Money.toPlain(it.allocated)} " +
                        "but the amount is ${Money.toPlain(it.transaction.amount)}",
                )
            }
            pending = null
        }

        for (record in records.drop(1)) {
            if (record.fields.all { it.isBlank() }) continue
            val row = try {
                readRow(record.fields, header.size)
            } catch (e: RowException) {
                errors += CsvError(record.line, e.message.orEmpty())
                pending = null
                continue
            }
            if (row.type == TransactionType.TRANSFER) {
                abandonPending()
                transactions += row
                continue
            }
            val split = row.splits.single()
            var group = pending
            if (group != null && !group.transaction.sharesColumnsWith(row)) {
                abandonPending()
                group = null
            }
            val current = group ?: Pending(record.line, row.copy(splits = emptyList()))
            current.splits += split
            current.allocated += split.amount
            when {
                current.allocated == current.transaction.amount -> {
                    // A split in the transaction's own wallet leaves its wallet unsaid.
                    val own = CsvImportPlanner.nameKey(current.transaction.wallet)
                    val splits = current.splits.map {
                        if (it.wallet != null && CsvImportPlanner.nameKey(it.wallet) == own) {
                            it.copy(wallet = null)
                        } else {
                            it
                        }
                    }
                    transactions += current.transaction.copy(splits = splits)
                    pending = null
                }
                current.allocated > current.transaction.amount -> {
                    pending = current
                    abandonPending()
                }
                else -> pending = current
            }
        }
        abandonPending()
        return CsvParseResult(transactions, errors)
    }

    private class Pending(val line: Int, val transaction: CsvTransaction) {
        val splits = mutableListOf<CsvSplit>()
        var allocated = 0L
    }

    private class RowException(message: String) : Exception(message)

    private class Record(val line: Int, val fields: List<String>)

    private fun CsvTransaction.sharesColumnsWith(other: CsvTransaction): Boolean =
        dateTime == other.dateTime && type == other.type &&
            amount == other.amount && note == other.note

    private fun fail(message: String): Nothing = throw RowException(message)

    /** [columns] is the width of the file's own header; a column it lacks reads as blank. */
    private fun readRow(fields: List<String>, columns: Int): CsvTransaction {
        if (fields.size != columns) fail("Expected $columns columns, found ${fields.size}")
        fun column(name: String) = fields.getOrNull(HEADER.indexOf(name)).orEmpty()
        fun name(column: String) = column(column).trim()

        val date = try {
            LocalDate.parse(name("date"))
        } catch (_: DateTimeParseException) {
            fail("date must look like 2026-01-31")
        }
        val time = try {
            LocalTime.parse(name("time"))
        } catch (_: DateTimeParseException) {
            fail("time must look like 14:30 or 14:30:00")
        }
        val type = TransactionType.entries.find { it.name.equals(name("type"), ignoreCase = true) }
            ?: fail("type must be EXPENSE, INCOME or TRANSFER")
        /** Wallet, category and tag names must survive the app's own naming rules. */
        fun checked(value: String, column: String): String {
            if (value.length > NameRules.MAX_LENGTH) {
                fail("$column must be at most ${NameRules.MAX_LENGTH} characters")
            }
            if ('\n' in value || '\r' in value) fail("$column cannot contain a line break")
            return value
        }
        val wallet = checked(name("wallet"), "wallet").ifEmpty { fail("wallet is required") }
        val amount = Money.parse(name("amount"))?.takeIf { it > 0 }
            ?: fail("amount must be greater than zero with at most 2 decimals")
        val fee = name("fee").let { raw ->
            if (raw.isEmpty()) 0L
            else Money.parse(raw)?.takeIf { it >= 0 } ?: fail("fee must be zero or more")
        }
        val note = column("note").ifEmpty { null }
        val excluded = when (name(EXCLUDED_COLUMN).lowercase()) {
            "", "0", "false" -> false
            "1", "true" -> true
            else -> fail("$EXCLUDED_COLUMN must be 1, 0, true, false or blank")
        }
        val dateTime = LocalDateTime.of(date, time)

        if (type == TransactionType.TRANSFER) {
            val toWallet = checked(name("to_wallet"), "to_wallet")
                .ifEmpty { fail("to_wallet is required for a transfer") }
            if (CsvImportPlanner.nameKey(toWallet) == CsvImportPlanner.nameKey(wallet)) {
                fail("to_wallet must differ from wallet")
            }
            val payerText = name("fee_payer")
            val payer = if (payerText.isEmpty()) {
                FeePayer.SOURCE
            } else {
                FeePayer.entries.find { it.name.equals(payerText, ignoreCase = true) }
                    ?: fail("fee_payer must be SOURCE or DESTINATION")
            }
            if (listOf("category", "split_amount", "split_note", "tags").any { column(it).isNotBlank() }) {
                fail("a transfer must leave category and split columns empty")
            }
            return CsvTransaction(dateTime, type, wallet, toWallet, amount, fee, payer, note)
        }

        if (name("to_wallet").isNotEmpty()) fail("to_wallet is only allowed for a transfer")
        if (fee != 0L) fail("fee is only allowed for a transfer")
        val category = checked(name("category"), "category")
            .ifEmpty { fail("category is required") }
        val splitAmount = Money.parse(name("split_amount"))?.takeIf { it > 0 }
            ?: fail("split_amount must be greater than zero with at most 2 decimals")
        val tags = column("tags").split(TAG_SEPARATOR)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .map { checked(it, "tag") }
            .distinctBy(CsvImportPlanner::nameKey)
        val split = CsvSplit(
            category, splitAmount, column("split_note").ifEmpty { null }, tags, excluded, wallet,
        )
        return CsvTransaction(
            dateTime, type, wallet, amount = amount, note = note, splits = listOf(split),
        )
    }

    private fun StringBuilder.appendRow(fields: List<String>) {
        fields.joinTo(this, ",") { field ->
            if (field.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
                "\"" + field.replace("\"", "\"\"") + "\""
            } else {
                field
            }
        }
        append("\r\n")
    }

    /** RFC 4180 tokenizer; quoted fields may contain commas, quotes and line breaks. */
    private fun tokenize(text: String, errors: MutableList<CsvError>): List<Record> {
        val records = mutableListOf<Record>()
        var fields = mutableListOf<String>()
        val field = StringBuilder()
        var inQuotes = false
        var line = 1
        var recordLine = 1
        var i = 0

        fun endField() {
            fields += field.toString()
            field.clear()
        }

        fun endRecord() {
            endField()
            records += Record(recordLine, fields)
            fields = mutableListOf()
        }

        while (i < text.length) {
            val c = text[i]
            if (inQuotes) {
                if (c == '"') {
                    if (text.getOrNull(i + 1) == '"') {
                        field.append('"')
                        i++
                    } else {
                        inQuotes = false
                    }
                } else {
                    if (c == '\n') line++
                    field.append(c)
                }
            } else {
                when {
                    c == '"' && field.isEmpty() -> inQuotes = true
                    c == ',' -> endField()
                    c == '\r' || c == '\n' -> {
                        if (c == '\r' && text.getOrNull(i + 1) == '\n') i++
                        endRecord()
                        line++
                        recordLine = line
                    }
                    else -> field.append(c)
                }
            }
            i++
        }
        if (inQuotes) {
            errors += CsvError(recordLine, "A quoted value is never closed")
        } else if (field.isNotEmpty() || fields.isNotEmpty()) {
            endRecord()
        }
        return records
    }
}
