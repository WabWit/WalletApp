package com.pesobudget.app.data.repository

import androidx.room.withTransaction
import com.pesobudget.app.data.dao.WalletWithTotals
import com.pesobudget.app.data.dao.derivedBalance
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.WalletEntity
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.BalanceSummary
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.WalletBalance
import com.pesobudget.app.domain.money.WalletStanding
import com.pesobudget.app.domain.usecase.NameRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlin.math.abs

data class WalletInput(
    val name: String,
    val type: WalletType,
    val initialBalance: Long,
    val color: Long,
    val icon: String,
)

data class WalletWithBalance(
    val wallet: WalletEntity,
    val balance: Long,
)

fun List<WalletWithBalance>.summary(): BalanceSummary = BalanceSummary.of(
    map { WalletStanding(it.wallet.type, it.wallet.isArchived, it.balance) },
)

class WalletRepository(private val db: AppDatabase, private val time: TimeSource) {
    private val dao = db.walletDao()

    /** All wallets, archived included, with balances derived from the transactions. */
    fun observeAll(): Flow<List<WalletWithBalance>> =
        dao.observeWithTotals().map { rows -> rows.map { it.withBalance() } }

    suspend fun getAll(): List<WalletWithBalance> = dao.getWithTotals().map { it.withBalance() }

    suspend fun get(id: Long): WalletWithBalance? = getAll().find { it.wallet.id == id }

    suspend fun create(input: WalletInput): Outcome<Long> = db.withTransaction {
        val name = NameRules.normalize(input.name)
        validate(name, input.initialBalance, ownId = null)?.let { return@withTransaction it }
        Outcome.Success(
            dao.insert(
                WalletEntity(
                    name = name,
                    type = input.type,
                    initialBalance = input.initialBalance,
                    color = input.color,
                    icon = input.icon,
                    sortOrder = dao.nextSortOrder(),
                    createdAt = time.nowMillis(),
                ),
            ),
        )
    }

    suspend fun update(id: Long, input: WalletInput): Outcome<Long> = db.withTransaction {
        val existing = dao.getById(id)
            ?: return@withTransaction invalid("This wallet no longer exists.")
        val name = NameRules.normalize(input.name)
        validate(name, input.initialBalance, ownId = id)?.let { return@withTransaction it }
        if (existing.isArchived && existing.initialBalance != input.initialBalance) {
            return@withTransaction Outcome.Failure(AppError.ArchivedWallet(existing.name))
        }
        dao.update(
            existing.copy(
                name = name,
                type = input.type,
                initialBalance = input.initialBalance,
                color = input.color,
                icon = input.icon,
            ),
        )
        Outcome.Success(id)
    }

    /** Refused unless the derived balance is exactly zero. */
    suspend fun archive(id: Long): Outcome<Unit> = db.withTransaction {
        val wallet = get(id) ?: return@withTransaction invalid("This wallet no longer exists.")
        if (!WalletBalance.canArchive(wallet.balance)) {
            Outcome.Failure(AppError.BalanceNotZero(wallet.balance))
        } else {
            dao.setArchived(id, true)
            Outcome.Success(Unit)
        }
    }

    suspend fun unarchive(id: Long) = dao.setArchived(id, false)

    /**
     * Only a wallet that nothing refers to can be removed; archiving is the way to retire any
     * other. A preset that uses the wallet blocks it, and the message names that preset.
     */
    suspend fun delete(id: Long): Outcome<Unit> = db.withTransaction {
        if (dao.getById(id) == null) return@withTransaction invalid("This wallet no longer exists.")
        if (dao.transactionCount(id) > 0) {
            return@withTransaction invalid(
                "This wallet has transactions, so it cannot be deleted. Archive it instead.",
            )
        }
        db.presetDao().firstNameUsingWallet(id)?.let {
            return@withTransaction Outcome.Failure(AppError.UsedByPreset(it))
        }
        dao.delete(id)
        Outcome.Success(Unit)
    }

    suspend fun reorder(orderedIds: List<Long>) = db.withTransaction {
        orderedIds.forEachIndexed { index, id -> dao.setSortOrder(id, index) }
    }

    private suspend fun validate(name: String, initialBalance: Long, ownId: Long?): Outcome.Failure? {
        if (name.isEmpty()) return invalid("Enter a wallet name.")
        if (abs(initialBalance) > Money.MAX_CENTAVOS) return invalid("That balance is too large.")
        val clash = dao.findByName(name)
        return if (clash != null && clash.id != ownId) {
            invalid("A wallet named “${clash.name}” already exists.")
        } else {
            null
        }
    }

    private fun invalid(message: String) = Outcome.Failure(AppError.Invalid(message))

    private fun WalletWithTotals.withBalance() =
        WalletWithBalance(wallet, derivedBalance())
}
