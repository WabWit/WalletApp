package com.pesobudget.app.data.repository

import androidx.room.withTransaction
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType

/** What reconciling a wallet did. */
sealed interface Reconciled {
    /** The wallet already held the amount; nothing was written. */
    data object AlreadyMatches : Reconciled

    /** [delta] is actual minus derived: positive was recorded as income, negative as expense. */
    data class Adjusted(val delta: Long, val transactionId: Long) : Reconciled
}

/**
 * Brings a wallet's derived balance to the amount the person actually has, by recording the
 * difference as an ordinary transaction. Balances are still never stored: the adjustment is
 * one more income or expense, so every balance calculation stays the existing one. It is left
 * out of Statistics, as it is neither earning nor spending.
 */
class ReconciliationRepository(
    private val db: AppDatabase,
    private val wallets: WalletRepository,
    private val categories: CategoryRepository,
    private val transactions: TransactionRepository,
    private val time: TimeSource,
) {
    suspend fun reconcile(walletId: Long, actual: Long): Outcome<Reconciled> = db.withTransaction {
        val wallet = wallets.get(walletId)
            ?: return@withTransaction Outcome.Failure(AppError.Invalid("This wallet no longer exists."))
        val delta = actual - wallet.balance
        if (delta == 0L) return@withTransaction Outcome.Success(Reconciled.AlreadyMatches)

        val type = if (delta > 0) TransactionType.INCOME else TransactionType.EXPENSE
        val categoryId = adjustmentCategory(
            if (delta > 0) CategoryType.INCOME else CategoryType.EXPENSE,
        ) ?: return@withTransaction Outcome.Failure(
            AppError.Invalid("The Adjustment category could not be created."),
        )
        val amount = kotlin.math.abs(delta)
        val result = transactions.save(
            TransactionInput(
                draft = TransactionDraft(
                    type = type,
                    // Always today, at the moment of reconciling.
                    dateTime = time.nowMillis(),
                    walletId = walletId,
                    amount = amount,
                    note = "Reconciliation: ${wallet.wallet.name}",
                    splits = listOf(
                        SplitDraft(
                            categoryId = categoryId,
                            amount = amount,
                            excludedFromStatistics = true,
                            walletId = walletId,
                        ),
                    ),
                ),
            ),
        )
        when (result) {
            is Outcome.Success -> Outcome.Success(Reconciled.Adjusted(delta, result.value))
            is Outcome.Failure -> result
        }
    }

    /** The "Adjustment" category of [type], made the first time it is needed and never archived. */
    private suspend fun adjustmentCategory(type: CategoryType): Long? {
        val existing = db.categoryDao().findByName(type, NAME)
        if (existing != null) {
            if (existing.isArchived) categories.setArchived(existing.id, false)
            return existing.id
        }
        return when (val created = categories.create(CategoryInput(NAME, type, icon = "other", color = GREY))) {
            is Outcome.Success -> created.value
            is Outcome.Failure -> null
        }
    }

    companion object {
        const val NAME = "Adjustment"
        private const val GREY = 0xFF90A4AEL
    }
}
