package com.pesobudget.app.data.repository

import androidx.room.withTransaction
import com.pesobudget.app.data.dao.WalletWithTotals
import com.pesobudget.app.data.dao.derivedBalance
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.entity.CustomTotalEntity
import com.pesobudget.app.data.entity.CustomTotalTypeCrossRef
import com.pesobudget.app.data.entity.CustomTotalWalletCrossRef
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CustomTotalMode
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.CustomTotalRule
import com.pesobudget.app.domain.money.CustomTotals
import com.pesobudget.app.domain.money.TotalWallet
import com.pesobudget.app.domain.usecase.CustomTotalRules
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine

/** What the person chose for a custom total. Only the set for [mode] is kept. */
data class CustomTotalInput(
    val name: String,
    val mode: CustomTotalMode,
    val types: Set<WalletType> = emptySet(),
    val walletIds: Set<Long> = emptySet(),
    val isVisible: Boolean = true,
)

/** A custom total with its rule and what it comes to now. */
data class CustomTotal(
    val total: CustomTotalEntity,
    val rule: CustomTotalRule,
    /** Centavos; never stored. */
    val value: Long,
    val matchedWalletCount: Int,
)

/**
 * Custom totals. Values add up the balances that the wallet queries already derive, so there
 * is a single balance calculation in the app.
 */
class CustomTotalRepository(
    private val db: AppDatabase,
    private val time: TimeSource,
) {
    private val dao = db.customTotalDao()
    private val walletDao = db.walletDao()

    fun observeAll(): Flow<List<CustomTotal>> = combine(
        dao.observeAll(),
        dao.observeTypes(),
        dao.observeWalletRefs(),
        walletDao.observeWithTotals(),
    ) { totals, types, refs, wallets -> assemble(totals, types, refs, wallets) }

    suspend fun getAll(): List<CustomTotal> = db.withTransaction {
        assemble(dao.getAll(), dao.getTypes(), dao.getWalletRefs(), walletDao.getWithTotals())
    }

    suspend fun get(id: Long): CustomTotal? = getAll().firstOrNull { it.total.id == id }

    /** The total's value in centavos, or 0 for a total that does not exist. */
    suspend fun totalValue(id: Long): Long = get(id)?.value ?: 0

    /** How many wallets count towards the total, or 0 for a total that does not exist. */
    suspend fun matchedWalletCount(id: Long): Int = get(id)?.matchedWalletCount ?: 0

    suspend fun create(input: CustomTotalInput): Outcome<Long> = db.withTransaction {
        val checked = prepare(input, ownId = null)
        if (checked is Checked.Refused) return@withTransaction checked.failure
        checked as Checked.Ok
        val now = time.nowMillis()
        val id = dao.insert(
            CustomTotalEntity(
                name = checked.name,
                mode = input.mode,
                sortOrder = dao.nextSortOrder(),
                isVisible = input.isVisible,
                createdAt = now,
                updatedAt = now,
            ),
        )
        writeRules(id, checked)
        Outcome.Success(id)
    }

    suspend fun update(id: Long, input: CustomTotalInput): Outcome<Unit> = db.withTransaction {
        val existing = dao.getById(id)
            ?: return@withTransaction invalid("This total no longer exists.")
        val checked = prepare(input, ownId = id)
        if (checked is Checked.Refused) return@withTransaction checked.failure
        checked as Checked.Ok
        dao.update(
            existing.copy(
                name = checked.name,
                mode = input.mode,
                isVisible = input.isVisible,
                updatedAt = time.nowMillis(),
            ),
        )
        dao.deleteTypes(id)
        dao.deleteWalletRefs(id)
        writeRules(id, checked)
        Outcome.Success(Unit)
    }

    suspend fun setVisible(id: Long, visible: Boolean) =
        dao.setVisible(id, visible, time.nowMillis())

    suspend fun delete(id: Long) = dao.delete(id)

    suspend fun reorder(orderedIds: List<Long>) = db.withTransaction {
        orderedIds.forEachIndexed { index, id -> dao.setSortOrder(id, index) }
    }

    private sealed interface Checked {
        data class Ok(
            val name: String,
            val types: Set<WalletType>,
            val walletIds: Set<Long>,
        ) : Checked

        data class Refused(val failure: Outcome.Failure) : Checked
    }

    /** Checks the input and keeps only the rule set that belongs to its mode. */
    private suspend fun prepare(input: CustomTotalInput, ownId: Long?): Checked {
        val name = CustomTotalRules.normalize(input.name)
        CustomTotalRules.nameError(name)?.let { return Checked.Refused(invalid(it)) }
        val clash = dao.findByName(name)
        if (clash != null && clash.id != ownId) {
            return Checked.Refused(invalid("A total named “${clash.name}” already exists."))
        }
        return when (input.mode) {
            CustomTotalMode.BY_TYPE ->
                if (input.types.isEmpty()) {
                    Checked.Refused(invalid("Choose at least one wallet type."))
                } else {
                    Checked.Ok(name, input.types, emptySet())
                }
            CustomTotalMode.BY_WALLET -> {
                // Archived wallets are not stored, and neither are ids that do not exist.
                val open = walletDao.getAll().filter { !it.isArchived }.map { it.id }.toSet()
                val chosen = input.walletIds.filter { it in open }.toSet()
                if (chosen.isEmpty()) {
                    Checked.Refused(invalid("Choose at least one wallet that is not archived."))
                } else {
                    Checked.Ok(name, emptySet(), chosen)
                }
            }
        }
    }

    private suspend fun writeRules(id: Long, rules: Checked.Ok) {
        if (rules.types.isNotEmpty()) {
            dao.insertTypes(rules.types.sortedBy { it.name }.map { CustomTotalTypeCrossRef(id, it) })
        }
        if (rules.walletIds.isNotEmpty()) {
            dao.insertWalletRefs(rules.walletIds.sorted().map { CustomTotalWalletCrossRef(id, it) })
        }
    }

    private fun assemble(
        totals: List<CustomTotalEntity>,
        types: List<CustomTotalTypeCrossRef>,
        refs: List<CustomTotalWalletCrossRef>,
        wallets: List<WalletWithTotals>,
    ): List<CustomTotal> {
        val typesByTotal = types.groupBy({ it.totalId }, { it.walletType })
        val walletsByTotal = refs.groupBy({ it.totalId }, { it.walletId })
        // The balance comes from the same derivation the wallet list uses.
        val standings = wallets.map {
            TotalWallet(it.wallet.id, it.wallet.type, it.wallet.isArchived, it.derivedBalance())
        }
        return totals.map { total ->
            val rule = CustomTotalRule(
                mode = total.mode,
                types = typesByTotal[total.id].orEmpty().toSet(),
                walletIds = walletsByTotal[total.id].orEmpty().toSet(),
            )
            CustomTotal(
                total = total,
                rule = rule,
                value = CustomTotals.value(rule, standings),
                matchedWalletCount = CustomTotals.matchedWalletCount(rule, standings),
            )
        }
    }

    private fun invalid(message: String) = Outcome.Failure(AppError.Invalid(message))
}
