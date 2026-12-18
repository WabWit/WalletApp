package com.pesobudget.app.data.repository

import androidx.room.withTransaction
import com.pesobudget.app.data.dao.derivedBalance
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.CategoryEntity
import com.pesobudget.app.data.entity.SplitEntity
import com.pesobudget.app.data.entity.SplitTagCrossRef
import com.pesobudget.app.data.entity.TagEntity
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.data.entity.primaryWallet
import com.pesobudget.app.domain.csv.CsvCategoryRef
import com.pesobudget.app.domain.csv.CsvCodec
import com.pesobudget.app.domain.csv.CsvImportPlanner
import com.pesobudget.app.domain.csv.CsvImportPlanner.nameKey
import com.pesobudget.app.domain.csv.MissingReferences
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.CsvError
import com.pesobudget.app.domain.model.CsvParseResult
import com.pesobudget.app.domain.model.CsvSplit
import com.pesobudget.app.domain.model.CsvTransaction
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.model.walletOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.time.Instant
import java.time.ZoneId

/** Merge adds what is not already there; Replace swaps all transactions for the file's. */
enum class ImportMode { MERGE, REPLACE }

/** What a file would do, shown before anything is written. */
data class CsvPreview(
    val parsed: CsvParseResult,
    /** Transactions currently on the device; Replace removes them all. */
    val existingCount: Int,
    /** How many of the file's transactions Merge would add. */
    val newCount: Int,
    val missing: MissingReferences,
) {
    val canImport: Boolean get() = parsed.isValid && parsed.transactions.isNotEmpty()
    val duplicateCount: Int get() = parsed.transactions.size - newCount
}

data class ImportResult(
    val imported: Int,
    val skipped: Int,
    val removed: Int,
    /** Archived wallets that had to be restored because they no longer balance to zero. */
    val unarchivedWallets: List<String>,
)

class CsvRepository(
    private val db: AppDatabase,
    private val store: AttachmentStore,
    private val time: TimeSource,
) {

    /** Writes every transaction and returns how many there were. */
    suspend fun export(output: OutputStream): Int = withContext(Dispatchers.IO) {
        val transactions = snapshot()
        output.write(CsvCodec.export(transactions).toByteArray(Charsets.UTF_8))
        output.flush()
        transactions.size
    }

    /** Reads and checks a file without changing anything. */
    suspend fun preview(input: InputStream): CsvPreview = withContext(Dispatchers.IO) {
        val raw = parse(input)
        val parsed = raw.copy(transactions = raw.transactions.map { it.withTrimmedNotes() })
        val existing = snapshot()
        if (!parsed.isValid) {
            return@withContext CsvPreview(
                parsed, existing.size, 0, MissingReferences(emptyList(), emptyList()),
            )
        }
        CsvPreview(
            parsed = parsed,
            existingCount = existing.size,
            newCount = CsvImportPlanner.newForMerge(existing, parsed.transactions).size,
            missing = CsvImportPlanner.missingReferences(
                parsed.transactions,
                db.walletDao().getAll().map { it.name },
                db.categoryDao().getAll().map { CsvCategoryRef(it.type, it.name) },
            ),
        )
    }

    /**
     * Imports rows that passed [preview] in one database transaction: either everything is
     * written or nothing changes.
     */
    suspend fun import(transactions: List<CsvTransaction>, mode: ImportMode): ImportResult {
        val removedFiles = mutableListOf<String>()
        val result = db.withTransaction {
            val existing = snapshot()
            val toAdd = when (mode) {
                ImportMode.MERGE -> CsvImportPlanner.newForMerge(existing, transactions)
                ImportMode.REPLACE -> {
                    removedFiles += db.attachmentDao().allPaths()
                    db.transactionDao().deleteAll()
                    transactions
                }
            }
            val writer = Writer(time.zone(), time.nowMillis())
            writer.load()
            toAdd.forEach { writer.write(it) }
            ImportResult(
                imported = toAdd.size,
                skipped = transactions.size - toAdd.size,
                removed = if (mode == ImportMode.REPLACE) existing.size else 0,
                unarchivedWallets = unarchiveNonZero(),
            )
        }
        store.delete(removedFiles)
        return result
    }

    /** Notes are stored trimmed, so they must be compared that way too. */
    private fun CsvTransaction.withTrimmedNotes() = copy(
        note = note?.trim()?.ifEmpty { null },
        splits = splits.map { it.copy(note = it.note?.trim()?.ifEmpty { null }) },
    )

    private suspend fun snapshot(): List<CsvTransaction> {
        val zone = time.zone()
        return db.transactionDao().getAllDetails().map { it.toCsv(zone) }
    }

    private suspend fun unarchiveNonZero(): List<String> =
        db.walletDao().getWithTotals()
            .filter { it.wallet.isArchived && it.derivedBalance() != 0L }
            .map {
                db.walletDao().setArchived(it.wallet.id, false)
                it.wallet.name
            }

    /** Inserts rows, creating any wallet, category or tag they name that does not exist. */
    private inner class Writer(private val zone: ZoneId, private val now: Long) {
        private val wallets = mutableMapOf<String, Long>()
        private val categories = mutableMapOf<Pair<CategoryType, String>, Long>()
        private val tags = mutableMapOf<Pair<Long, String>, Long>()

        suspend fun load() {
            db.walletDao().getAll().forEach { wallets[nameKey(it.name)] = it.id }
            db.categoryDao().getAll().forEach {
                categories[it.type to nameKey(it.name)] = it.id
            }
            db.backupDao().tags().forEach { tags[it.categoryId to nameKey(it.name)] = it.id }
        }

        suspend fun write(row: CsvTransaction) {
            val transfer = row.type == TransactionType.TRANSFER
            val id = db.transactionDao().insert(
                TransactionEntity(
                    type = row.type,
                    dateTime = row.dateTime.atZone(zone).toInstant().toEpochMilli(),
                    // An expense or income has the wallets of its splits.
                    walletId = if (transfer) wallet(row.wallet) else null,
                    toWalletId = if (transfer) wallet(requireNotNull(row.toWallet)) else null,
                    amount = row.amount,
                    feeAmount = if (transfer) row.fee else 0,
                    feePayer = row.feePayer,
                    note = row.note,
                    createdAt = now,
                    updatedAt = now,
                ),
            )
            val type = if (row.type == TransactionType.INCOME) {
                CategoryType.INCOME
            } else {
                CategoryType.EXPENSE
            }
            row.splits.forEachIndexed { index, split ->
                val categoryId = category(type, split.category)
                val splitId = db.transactionDao().insertSplit(
                    SplitEntity(
                        transactionId = id,
                        categoryId = categoryId,
                        walletId = wallet(row.walletOf(split)),
                        amount = split.amount,
                        note = split.note,
                        sortOrder = index,
                        excludedFromStatistics = split.excludedFromStatistics,
                    ),
                )
                val ids = split.tags.map { tag(categoryId, it) }.distinct()
                db.transactionDao().insertSplitTags(ids.map { SplitTagCrossRef(splitId, it) })
            }
        }

        private suspend fun wallet(name: String): Long = wallets.getOrPut(nameKey(name)) {
            db.walletDao().insert(
                WalletEntity(
                    name = name,
                    type = WalletType.OTHER,
                    initialBalance = 0,
                    color = NEW_WALLET_COLOR,
                    icon = "wallet",
                    sortOrder = db.walletDao().nextSortOrder(),
                    createdAt = now,
                ),
            )
        }

        private suspend fun category(type: CategoryType, name: String): Long =
            categories.getOrPut(type to nameKey(name)) {
                db.categoryDao().insert(
                    CategoryEntity(
                        name = name,
                        type = type,
                        icon = "category",
                        color = NEW_CATEGORY_COLOR,
                        sortOrder = db.categoryDao().nextSortOrder(type),
                    ),
                )
            }

        private suspend fun tag(categoryId: Long, name: String): Long =
            tags.getOrPut(categoryId to nameKey(name)) {
                db.tagDao().insert(TagEntity(categoryId = categoryId, name = name))
            }
    }

    private fun parse(input: InputStream): CsvParseResult {
        fun failure(message: String) = CsvParseResult(emptyList(), listOf(CsvError(1, message)))

        val bytes = input.readAtMost(MAX_BYTES) ?: return failure("The file is larger than 50 MB.")
        val text = try {
            Charsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            return failure("The file is not UTF-8 text. Save it as a UTF-8 CSV and try again.")
        }
        return CsvCodec.parse(text)
    }

    private fun TransactionWithDetails.toCsv(zone: ZoneId) = CsvTransaction(
        dateTime = Instant.ofEpochMilli(transaction.dateTime).atZone(zone).toLocalDateTime(),
        type = transaction.type,
        wallet = primaryWallet.name,
        toWallet = toWallet?.name,
        amount = transaction.amount,
        fee = transaction.feeAmount,
        feePayer = transaction.feePayer,
        note = transaction.note,
        splits = orderedSplits().map { item ->
            CsvSplit(
                category = item.category.name,
                amount = item.split.amount,
                note = item.split.note,
                tags = item.tags.map { it.name }.sortedBy { it.lowercase() },
                excludedFromStatistics = item.split.excludedFromStatistics,
                // Only a split outside the first one's wallet says which wallet it is.
                wallet = item.wallet.name.takeIf { it != primaryWallet.name },
            )
        },
    )

    private companion object {
        const val MAX_BYTES = 50 * 1024 * 1024
        const val NEW_WALLET_COLOR = 0xFF607D8BL
        const val NEW_CATEGORY_COLOR = 0xFF90A4AEL
    }
}
