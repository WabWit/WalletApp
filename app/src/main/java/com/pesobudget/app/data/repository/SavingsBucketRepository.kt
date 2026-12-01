package com.pesobudget.app.data.repository

import androidx.room.withTransaction
import com.pesobudget.app.data.dao.derivedBalance
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.SavingsBucketEntity
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.money.Earmark
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.usecase.BucketRules
import kotlinx.coroutines.flow.Flow

/**
 * Savings buckets only reserve money: nothing here writes a transaction or changes a
 * balance.
 */
class SavingsBucketRepository(private val db: AppDatabase, private val time: TimeSource) {
    private val dao = db.savingsBucketDao()

    fun observeForWallet(walletId: Long): Flow<List<SavingsBucketEntity>> =
        dao.observeForWallet(walletId)

    suspend fun getForWallet(walletId: Long): List<SavingsBucketEntity> =
        dao.getForWallet(walletId)

    suspend fun create(walletId: Long, name: String, amount: Long): Outcome<Long> =
        db.withTransaction { save(walletId, existing = null, name, amount) }

    suspend fun update(id: Long, name: String, amount: Long): Outcome<Long> =
        db.withTransaction {
            val existing = dao.getById(id)
                ?: return@withTransaction invalid("This bucket no longer exists.")
            save(existing.walletId, existing, name, amount)
        }

    /** Releases the reservation. */
    suspend fun delete(id: Long) = dao.delete(id)

    /** Runs inside a transaction, so the balance cannot change between check and write. */
    private suspend fun save(
        walletId: Long,
        existing: SavingsBucketEntity?,
        rawName: String,
        amount: Long,
    ): Outcome<Long> {
        val row = db.walletDao().getWithTotals().find { it.wallet.id == walletId }
            ?: return invalid("This wallet no longer exists.")
        if (!Earmark.mayHold(row.wallet.type)) {
            return invalid("Savings and debt wallets cannot have savings buckets.")
        }
        if (row.wallet.isArchived) {
            return invalid("Unarchive this wallet before changing its savings buckets.")
        }
        val name = BucketRules.normalize(rawName)
        BucketRules.nameError(name)?.let { return invalid(it) }
        if (amount <= 0) return invalid("Enter an amount above zero.")
        if (amount > Money.MAX_CENTAVOS) return invalid("That amount is too large.")

        val others = dao.getForWallet(walletId).filter { it.id != existing?.id }
        others.find { BucketRules.sameName(it.name, name) }?.let {
            return invalid("This wallet already has a bucket named “${it.name}”.")
        }
        // Checked on every save, so an overspent wallet's buckets cannot be edited unless the
        // result fits the balance again. Deleting one is always possible.
        val ceiling = Earmark.ceiling(row.derivedBalance())
        if (amount > ceiling - others.sumOf { it.amount }) {
            return Outcome.Failure(AppError.EarmarkTooHigh(ceiling))
        }

        val now = time.nowMillis()
        return if (existing == null) {
            Outcome.Success(
                dao.insert(
                    SavingsBucketEntity(
                        walletId = walletId,
                        name = name,
                        amount = amount,
                        createdAt = now,
                        updatedAt = now,
                    ),
                ),
            )
        } else {
            dao.update(existing.copy(name = name, amount = amount, updatedAt = now))
            Outcome.Success(existing.id)
        }
    }

    private fun invalid(message: String) = Outcome.Failure(AppError.Invalid(message))
}
