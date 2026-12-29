package com.pesobudget.app.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.flatMap
import androidx.room.withTransaction
import com.pesobudget.app.data.dao.ExpandedQuery
import com.pesobudget.app.data.dao.TransactionQuery
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.AttachmentEntity
import com.pesobudget.app.data.entity.SplitEntity
import com.pesobudget.app.data.entity.SplitTagCrossRef
import com.pesobudget.app.data.entity.TransactionEntity
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.data.entity.toLedgerEntry
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.walletOf
import com.pesobudget.app.domain.money.LedgerEntry
import com.pesobudget.app.domain.money.WalletAmount
import com.pesobudget.app.domain.usecase.LedgerRules
import com.pesobudget.app.domain.usecase.StatsMath
import com.pesobudget.app.domain.usecase.TimedAmount
import com.pesobudget.app.domain.usecase.TransactionValidation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import java.time.DayOfWeek
import java.time.LocalDate

/** A receipt on a transaction being saved; [id] is 0 until it has been stored. */
data class AttachmentRef(val id: Long = 0, val localPath: String, val mimeType: String)

data class TransactionInput(
    val id: Long? = null,
    val draft: TransactionDraft,
    val attachments: List<AttachmentRef> = emptyList(),
    /** The preset this new transaction was started from, if any; its use is remembered. */
    val presetId: Long? = null,
)

/** Everything needed to undo a deletion. */
data class DeletedTransaction(val details: TransactionWithDetails)

/** One row of History with splits shown separately: a split of [details], or a transfer. */
data class ExpandedRow(val details: TransactionWithDetails, val splitId: Long?)

class TransactionRepository(
    private val db: AppDatabase,
    private val store: AttachmentStore,
    private val time: TimeSource,
) {
    private val dao = db.transactionDao()

    suspend fun get(id: Long): TransactionWithDetails? = dao.getDetails(id)

    /** The transaction as it is now, and null once it is deleted. */
    fun observeDetails(id: Long): Flow<TransactionWithDetails?> = dao.observeDetails(id)

    /**
     * The newest transactions matching [text] by History's search, for choosing one. An empty
     * text gives the newest of all.
     */
    suspend fun findForPicker(
        text: String,
        today: Today,
        firstDayOfWeek: DayOfWeek,
        limit: Int = PICKER_LIMIT,
    ): List<TransactionWithDetails> = dao.listRows(
        TransactionQuery.rows(
            TransactionFilter(searchQuery = text), today.date, today.zone, firstDayOfWeek, limit,
        ),
    )

    fun observeRecent(limit: Int): Flow<List<TransactionWithDetails>> = dao.observeRecent(limit)

    fun observeCount(): Flow<Int> = dao.observeCount()

    fun paged(
        filter: TransactionFilter,
        today: Today,
        firstDayOfWeek: DayOfWeek,
    ): Flow<PagingData<TransactionWithDetails>> {
        val query = TransactionQuery.rows(filter, today.date, today.zone, firstDayOfWeek)
        return Pager(PagingConfig(pageSize = PAGE_SIZE, enablePlaceholders = false)) {
            dao.pagingSource(query)
        }.flow
    }

    /**
     * The rows of History when splits are shown separately: one per matching split of an
     * expense or income, one per matching transfer. Pages are of transactions, as in [paged];
     * the splits of each are looked up as the page is read, never for the whole history.
     */
    fun pagedExpanded(
        filter: TransactionFilter,
        today: Today,
        firstDayOfWeek: DayOfWeek,
    ): Flow<PagingData<ExpandedRow>> {
        val query = ExpandedQuery.rows(filter, today.date, today.zone, firstDayOfWeek)
        return Pager(PagingConfig(pageSize = PAGE_SIZE, enablePlaceholders = false)) {
            dao.pagingSource(query)
        }.flow.map { page ->
            page.flatMap { details ->
                if (details.transaction.type == TransactionType.TRANSFER) {
                    listOf(ExpandedRow(details, splitId = null))
                } else {
                    val matching = dao.matchingSplitIds(
                        ExpandedQuery.matchingSplitIds(
                            filter, details.transaction.id, today.date, today.zone, firstDayOfWeek,
                        ),
                    ).toSet()
                    details.orderedSplits()
                        .filter { it.split.id in matching }
                        .map { ExpandedRow(details, it.split.id) }
                }
            }
        }
    }

    /** [observeDailyNet] for the rows of [pagedExpanded]: each matching split counts once. */
    fun observeExpandedDailyNet(
        filter: TransactionFilter,
        today: Today,
        firstDayOfWeek: DayOfWeek,
    ): Flow<Map<LocalDate, Long>> {
        val query = ExpandedQuery.amounts(filter, today.date, today.zone, firstDayOfWeek)
        return dao.observeAmounts(query).map { rows ->
            StatsMath.dailyNet(
                rows.map { TimedAmount(it.dateTime, it.type, it.amount) },
                today.zone,
            )
        }.flowOn(Dispatchers.Default)
    }

    /** Net total per local day over everything the filter matches, not just loaded pages. */
    fun observeDailyNet(
        filter: TransactionFilter,
        today: Today,
        firstDayOfWeek: DayOfWeek,
    ): Flow<Map<LocalDate, Long>> {
        val query = TransactionQuery.amounts(filter, today.date, today.zone, firstDayOfWeek)
        return dao.observeAmounts(query).map { rows ->
            StatsMath.dailyNet(
                rows.map { TimedAmount(it.dateTime, it.type, it.amount) },
                today.zone,
            )
        }.flowOn(Dispatchers.Default)
    }

    /** Validates and writes a transaction with its splits, tags and receipts atomically. */
    suspend fun save(input: TransactionInput): Outcome<Long> {
        val errors = TransactionValidation.validate(input.draft)
        if (errors.isNotEmpty()) return Outcome.Failure(AppError.Validation(errors))

        val removedFiles = mutableListOf<String>()
        val result = db.withTransaction { write(input, removedFiles) }
        if (result is Outcome.Success) store.delete(removedFiles)
        return result
    }

    private suspend fun write(
        input: TransactionInput,
        removedFiles: MutableList<String>,
    ): Outcome<Long> {
        val draft: TransactionDraft = input.draft
        val transfer = draft.type == TransactionType.TRANSFER
        val existing = input.id?.let {
            dao.getDetails(it) ?: return invalid("This transaction no longer exists.")
        }
        // A transfer has a source and a destination. Anything else has the wallet of each split.
        val splits = if (transfer) emptyList() else draft.splits
        val walletId = if (transfer) requireNotNull(draft.walletId) else null
        val toWalletId = if (transfer) requireNotNull(draft.toWalletId) else null
        val splitWalletIds = splits.map { requireNotNull(draft.walletOf(it)) }
        val originalEntry = existing?.toLedgerEntry()
        for (id in (listOfNotNull(walletId, toWalletId) + splitWalletIds).distinct()) {
            val wallet = db.walletDao().getById(id)
                ?: return invalid("The selected wallet no longer exists.")
            if (draft.type == TransactionType.INCOME &&
                !LedgerRules.mayReceiveIncome(id, wallet.type, originalEntry)
            ) {
                return invalid(
                    "Income can’t go into a debt wallet. Record money paid into it as a transfer.",
                )
            }
        }

        val now = time.nowMillis()
        val entity = TransactionEntity(
            id = existing?.transaction?.id ?: 0,
            type = draft.type,
            dateTime = draft.dateTime,
            walletId = walletId,
            toWalletId = toWalletId,
            amount = requireNotNull(draft.amount),
            feeAmount = if (transfer) requireNotNull(draft.fee) else 0,
            feePayer = if (transfer) draft.feePayer else FeePayer.SOURCE,
            note = draft.note?.trim()?.ifEmpty { null },
            createdAt = existing?.transaction?.createdAt ?: now,
            updatedAt = now,
        )
        // An archived wallet stays at zero, so no split may change what one holds.
        val after = LedgerEntry(
            type = draft.type,
            walletId = walletId,
            toWalletId = toWalletId,
            amount = entity.amount,
            fee = entity.feeAmount,
            feePayer = entity.feePayer,
            legs = splits.mapIndexed { index, split ->
                WalletAmount(splitWalletIds[index], requireNotNull(split.amount))
            },
        )
        archivedGuard(originalEntry, after)?.let { return Outcome.Failure(it) }

        val expected =
            if (draft.type == TransactionType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
        val alreadyUsed = existing?.splits.orEmpty().map { it.split.categoryId }.toSet()
        for (split in splits) {
            val category = db.categoryDao().getById(requireNotNull(split.categoryId))
                ?: return invalid("A selected category no longer exists.")
            if (category.type != expected) {
                return invalid("“${category.name}” cannot be used for this kind of transaction.")
            }
            if (category.isArchived && category.id !in alreadyUsed) {
                return invalid("“${category.name}” is archived.")
            }
            val allowed = db.tagDao().getByCategory(category.id).map { it.id }.toSet()
            if (!allowed.containsAll(split.tagIds)) {
                return invalid("A split can only use tags from its own category.")
            }
        }

        // Every check has passed; only now is anything written.
        val id = if (existing == null) {
            dao.insert(entity)
        } else {
            dao.update(entity)
            dao.deleteSplits(entity.id)
            entity.id
        }
        splits.forEachIndexed { index, split ->
            val splitId = dao.insertSplit(
                SplitEntity(
                    transactionId = id,
                    categoryId = requireNotNull(split.categoryId),
                    walletId = splitWalletIds[index],
                    amount = requireNotNull(split.amount),
                    note = split.note?.trim()?.ifEmpty { null },
                    sortOrder = index,
                    excludedFromStatistics = split.excludedFromStatistics,
                ),
            )
            dao.insertSplitTags(split.tagIds.map { SplitTagCrossRef(splitId, it) })
        }

        markUsed(existing, walletId, toWalletId, splitWalletIds, splits, input.presetId, now)

        val kept = input.attachments.map { it.id }.toSet()
        for (old in existing?.attachments.orEmpty()) {
            if (old.id !in kept) {
                db.attachmentDao().delete(old.id)
                removedFiles += old.localPath
            }
        }
        for (new in input.attachments.filter { it.id == 0L }) {
            db.attachmentDao().insert(
                AttachmentEntity(
                    transactionId = id,
                    localPath = new.localPath,
                    mimeType = new.mimeType,
                    createdAt = now,
                ),
            )
        }
        return Outcome.Success(id)
    }

    /**
     * Remembers that the wallets, categories and tags of a saved transaction were just used, so
     * pickers can put them first. Editing counts only what the edit newly brings in: changing a
     * note does not make the wallet recent again. Never called by merely opening a picker.
     */
    private suspend fun markUsed(
        existing: TransactionWithDetails?,
        walletId: Long?,
        toWalletId: Long?,
        splitWalletIds: List<Long>,
        splits: List<SplitDraft>,
        presetId: Long?,
        now: Long,
    ) {
        val wallets = (listOfNotNull(walletId, toWalletId) + splitWalletIds).toSet() -
            existing?.let { e ->
                (listOfNotNull(e.transaction.walletId, e.transaction.toWalletId) +
                    e.splits.map { it.split.walletId }).toSet()
            }.orEmpty()
        val categories = splits.mapNotNull { it.categoryId }.toSet() -
            existing?.splits.orEmpty().map { it.split.categoryId }.toSet()
        val tags = splits.flatMap { it.tagIds }.toSet() -
            existing?.splits.orEmpty().flatMap { s -> s.tags.map { it.id } }.toSet()
        if (wallets.isNotEmpty()) db.walletDao().markUsed(wallets, now)
        if (categories.isNotEmpty()) db.categoryDao().markUsed(categories, now)
        if (tags.isNotEmpty()) db.tagDao().markUsed(tags, now)
        if (existing == null && presetId != null) db.presetDao().markUsed(presetId, now)
    }

    /**
     * Hides every split of a transaction from Statistics or shows them all again. No money
     * moves, so this is also allowed in an archived wallet. A transfer has no splits and
     * nothing to hide, so it is left as it is.
     */
    suspend fun setExcludedFromStatistics(id: Long, excluded: Boolean): Outcome<Unit> =
        db.withTransaction {
            val existing = dao.getDetails(id)?.transaction
                ?: return@withTransaction invalid("This transaction no longer exists.")
            if (dao.setSplitsExcluded(id, excluded) > 0) {
                dao.update(existing.copy(updatedAt = time.nowMillis()))
            }
            Outcome.Success(Unit)
        }

    /**
     * Hides one split from Statistics or shows it again, leaving the transaction's other
     * splits as they are. Like [setExcludedFromStatistics], no money moves.
     */
    suspend fun setSplitExcludedFromStatistics(splitId: Long, excluded: Boolean): Outcome<Unit> =
        db.withTransaction {
            val transactionId = dao.transactionIdOfSplit(splitId)
                ?: return@withTransaction invalid("This split no longer exists.")
            if (dao.setSplitExcluded(splitId, excluded) > 0) {
                dao.getDetails(transactionId)?.transaction?.let {
                    dao.update(it.copy(updatedAt = time.nowMillis()))
                }
            }
            Outcome.Success(Unit)
        }

    /** Receipt files are left in place until [purgeFiles], so the deletion can be undone. */
    suspend fun delete(id: Long): Outcome<DeletedTransaction> = db.withTransaction {
        val details = dao.getDetails(id)
            ?: return@withTransaction invalid("This transaction no longer exists.")
        archivedGuard(details.toLedgerEntry(), null)
            ?.let { return@withTransaction Outcome.Failure(it) }
        dao.delete(id)
        Outcome.Success(DeletedTransaction(details))
    }

    suspend fun restore(deleted: DeletedTransaction): Outcome<Unit> = db.withTransaction {
        val details = deleted.details
        val transaction = details.transaction
        if (dao.getDetails(transaction.id) != null) return@withTransaction Outcome.Success(Unit)
        archivedGuard(null, details.toLedgerEntry())
            ?.let { return@withTransaction Outcome.Failure(it) }
        val walletIds = listOfNotNull(transaction.walletId, transaction.toWalletId) +
            details.splits.map { it.split.walletId }
        if (walletIds.any { db.walletDao().getById(it) == null }) {
            return@withTransaction invalid("Cannot undo: a wallet no longer exists.")
        }
        if (details.splits.any { db.categoryDao().getById(it.split.categoryId) == null }) {
            return@withTransaction invalid("Cannot undo: a category was deleted.")
        }
        dao.insert(transaction)
        for (split in details.splits) {
            dao.insertSplit(split.split)
            val tags = split.tags.filter { db.tagDao().getById(it.id) != null }
            dao.insertSplitTags(tags.map { SplitTagCrossRef(split.split.id, it.id) })
        }
        details.attachments.forEach { db.attachmentDao().insert(it) }
        Outcome.Success(Unit)
    }

    /** Deletes the receipt files of a deletion that was not undone. */
    suspend fun purgeFiles(deleted: DeletedTransaction) {
        val referenced = db.attachmentDao().allPaths().toSet()
        store.delete(deleted.details.attachments.map { it.localPath }.filter { it !in referenced })
    }

    private suspend fun archivedGuard(before: LedgerEntry?, after: LedgerEntry?): AppError? {
        val archived = db.walletDao().getAll().filter { it.isArchived }.associateBy { it.id }
        val affected = LedgerRules.archivedWalletsAffected(before, after, archived.keys)
        return affected.firstOrNull()?.let { AppError.ArchivedWallet(archived.getValue(it).name) }
    }

    private fun invalid(message: String) = Outcome.Failure(AppError.Invalid(message))

    private companion object {
        const val PAGE_SIZE = 40
        const val PICKER_LIMIT = 100
    }
}
