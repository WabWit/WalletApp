package com.pesobudget.app.data.repository

import androidx.room.withTransaction
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.PresetEntity
import com.pesobudget.app.data.entity.PresetSplitEntity
import com.pesobudget.app.data.entity.PresetSplitTagCrossRef
import com.pesobudget.app.data.entity.PresetWithSplits
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.usecase.PresetRules
import com.pesobudget.app.domain.usecase.TransactionValidation
import kotlinx.coroutines.flow.Flow

/**
 * What a preset is made of. It has the shape of a [TransactionDraft] without a date, and its
 * splits are [SplitDraft]s. [walletId] is a transfer's source, and the wallet of every split
 * that names none of its own. Fields that do not belong to [type] are ignored and stored empty:
 * a transfer keeps no splits, and anything else keeps no destination and no fee.
 */
data class PresetInput(
    val name: String,
    val type: TransactionType,
    val walletId: Long?,
    val toWalletId: Long? = null,
    val amount: Long?,
    val feeAmount: Long? = 0,
    val feePayer: FeePayer = FeePayer.SOURCE,
    val note: String? = null,
    val splits: List<SplitDraft> = emptyList(),
)

/**
 * Transaction presets. A preset is only a template: turning one into a transaction is done by
 * whoever shows it, which builds a draft and saves it like any other transaction.
 */
class PresetRepository(
    private val db: AppDatabase,
    private val time: TimeSource,
) {
    private val dao = db.presetDao()

    fun observePresets(): Flow<List<PresetWithSplits>> = dao.observeAll()

    /** All presets in the order the person arranged them. */
    suspend fun listPresets(): List<PresetWithSplits> = dao.getAll()

    suspend fun get(id: Long): PresetWithSplits? = dao.getById(id)

    suspend fun createPreset(input: PresetInput): Outcome<Long> = db.withTransaction {
        write(input, existing = null)
    }

    suspend fun updatePreset(id: Long, input: PresetInput): Outcome<Unit> = db.withTransaction {
        val existing = dao.getById(id)?.preset
            ?: return@withTransaction invalid("This preset no longer exists.")
        when (val result = write(input, existing)) {
            is Outcome.Success -> Outcome.Success(Unit)
            is Outcome.Failure -> result
        }
    }

    /** Transactions made from the preset earlier are not touched; they never refer to it. */
    suspend fun deletePreset(id: Long) = dao.delete(id)

    /**
     * Copies a transaction into a new preset: its type, wallets, amount, fee and note, and each
     * split with its category, wallet, amount, note, tags and whether it is hidden from
     * Statistics.
     * The date is not copied.
     */
    suspend fun saveTransactionAsPreset(transactionId: Long, name: String): Outcome<Long> =
        db.withTransaction {
            val details = db.transactionDao().getDetails(transactionId)
                ?: return@withTransaction invalid("This transaction no longer exists.")
            val transaction = details.transaction
            val splits = details.splits
                .sortedWith(compareBy({ it.split.sortOrder }, { it.split.id }))
                .map {
                    SplitDraft(
                        categoryId = it.split.categoryId,
                        amount = it.split.amount,
                        note = it.split.note,
                        tagIds = it.tags.map { tag -> tag.id }.toSet(),
                        excludedFromStatistics = it.split.excludedFromStatistics,
                        walletId = it.split.walletId,
                    )
                }
            write(
                PresetInput(
                    name = name,
                    type = transaction.type,
                    // An expense or income keeps its wallets on its splits.
                    walletId = transaction.walletId ?: splits.firstOrNull()?.walletId,
                    toWalletId = transaction.toWalletId,
                    amount = transaction.amount,
                    feeAmount = transaction.feeAmount,
                    feePayer = transaction.feePayer,
                    note = transaction.note,
                    splits = splits,
                ),
                existing = null,
            )
        }

    /** Position in [orderedIds] becomes the sort order; presets not listed keep theirs. */
    suspend fun reorderPresets(orderedIds: List<Long>) = db.withTransaction {
        orderedIds.forEachIndexed { index, id -> dao.setSortOrder(id, index) }
    }

    /** Checks everything first, then writes; a refused preset changes nothing. */
    private suspend fun write(input: PresetInput, existing: PresetEntity?): Outcome<Long> {
        val name = PresetRules.normalize(input.name)
        PresetRules.nameError(name)?.let { return invalid(it) }
        val clash = dao.findByName(name)
        if (clash != null && clash.id != existing?.id) {
            return invalid("A preset named “${clash.name}” already exists.")
        }

        val transfer = input.type == TransactionType.TRANSFER
        // The rules for amounts, wallets and splits are the ones transactions follow.
        val errors = TransactionValidation.validate(
            TransactionDraft(
                type = input.type,
                dateTime = 0,
                walletId = input.walletId,
                toWalletId = input.toWalletId,
                amount = input.amount,
                fee = input.feeAmount,
                feePayer = input.feePayer,
                splits = input.splits,
            ),
        )
        if (errors.isNotEmpty()) return Outcome.Failure(AppError.Validation(errors))

        val splits = if (transfer) emptyList() else input.splits
        val splitWalletIds = splits.map { requireNotNull(it.walletId ?: input.walletId) }
        // The preset's own wallet: a transfer's source, otherwise its first split's wallet.
        val walletId = if (transfer) requireNotNull(input.walletId) else splitWalletIds.first()
        val toWalletId = if (transfer) requireNotNull(input.toWalletId) else null
        for (id in (listOfNotNull(walletId, toWalletId) + splitWalletIds).distinct()) {
            if (db.walletDao().getById(id) == null) {
                return invalid("The selected wallet no longer exists.")
            }
        }

        val expected =
            if (input.type == TransactionType.INCOME) CategoryType.INCOME else CategoryType.EXPENSE
        for (split in splits) {
            val category = db.categoryDao().getById(requireNotNull(split.categoryId))
                ?: return invalid("A selected category no longer exists.")
            if (category.type != expected) {
                return invalid("“${category.name}” cannot be used for this kind of transaction.")
            }
            val allowed = db.tagDao().getByCategory(category.id).map { it.id }.toSet()
            if (!allowed.containsAll(split.tagIds)) {
                return invalid("A split can only use tags from its own category.")
            }
        }

        // Every check has passed; only now is anything written.
        val now = time.nowMillis()
        val entity = PresetEntity(
            id = existing?.id ?: 0,
            name = name,
            type = input.type,
            walletId = walletId,
            toWalletId = toWalletId,
            amount = requireNotNull(input.amount),
            feeAmount = if (transfer) requireNotNull(input.feeAmount) else 0,
            feePayer = if (transfer) input.feePayer else FeePayer.SOURCE,
            note = input.note?.trim()?.ifEmpty { null },
            sortOrder = existing?.sortOrder ?: dao.nextSortOrder(),
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
        )
        val id = if (existing == null) {
            dao.insert(entity)
        } else {
            dao.update(entity)
            dao.deleteSplits(entity.id)
            entity.id
        }
        splits.forEachIndexed { index, split ->
            val splitId = dao.insertSplit(
                PresetSplitEntity(
                    presetId = id,
                    categoryId = requireNotNull(split.categoryId),
                    walletId = splitWalletIds[index],
                    amount = requireNotNull(split.amount),
                    note = split.note?.trim()?.ifEmpty { null },
                    excludedFromStatistics = split.excludedFromStatistics,
                    sortOrder = index,
                ),
            )
            dao.insertSplitTags(split.tagIds.sorted().map { PresetSplitTagCrossRef(splitId, it) })
        }
        return Outcome.Success(id)
    }

    private fun invalid(message: String) = Outcome.Failure(AppError.Invalid(message))
}
