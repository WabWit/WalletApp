package com.pesobudget.app.data.repository

import androidx.room.withTransaction
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.Outcome

/** Creates what the user confirmed during onboarding, all or nothing. */
class SetupRepository(
    private val db: AppDatabase,
    private val wallets: WalletRepository,
    private val categories: CategoryRepository,
) {
    private class Abort(val error: AppError) : Exception()

    suspend fun create(wallet: WalletInput?, chosen: List<CategoryInput>): Outcome<Unit> = try {
        db.withTransaction {
            wallet?.let { orAbort(wallets.create(it)) }
            for (category in chosen) {
                // Categories that already exist are left as they are.
                if (db.categoryDao().findByName(category.type, category.name.trim()) == null) {
                    orAbort(categories.create(category))
                }
            }
        }
        Outcome.Success(Unit)
    } catch (e: Abort) {
        Outcome.Failure(e.error)
    }

    private fun orAbort(outcome: Outcome<*>) {
        if (outcome is Outcome.Failure) throw Abort(outcome.error)
    }
}
