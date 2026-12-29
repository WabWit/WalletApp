package com.pesobudget.app.data

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.repository.AttachmentStore
import com.pesobudget.app.data.repository.BackupRepository
import com.pesobudget.app.data.repository.BudgetRepository
import com.pesobudget.app.data.repository.CategoryInput
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.data.repository.CsvRepository
import com.pesobudget.app.data.repository.CustomTotalRepository
import com.pesobudget.app.data.repository.PresetRepository
import com.pesobudget.app.data.repository.ReconciliationRepository
import com.pesobudget.app.data.repository.SetupRepository
import com.pesobudget.app.data.repository.TimeSource
import com.pesobudget.app.data.repository.TransactionInput
import com.pesobudget.app.data.repository.TransactionRepository
import com.pesobudget.app.data.repository.WalletInput
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import java.time.LocalDateTime
import java.time.ZoneId

/** Real repositories over an in-memory database, with "now" fixed to 28 Nov 2026 in Manila. */
class TestRepositories(val db: AppDatabase = TestData.database()) {
    val context: Context = ApplicationProvider.getApplicationContext()
    val zone: ZoneId = ZoneId.of("Asia/Manila")
    val time = TimeSource({ at("2026-11-28T12:00").let(java.time.Instant::ofEpochMilli) }, { zone })
    val store = AttachmentStore(context)
    val wallets = WalletRepository(db, time)
    val categories = CategoryRepository(db)
    val transactions = TransactionRepository(db, store, time)
    val budgets = BudgetRepository(db, time)
    val setup = SetupRepository(db, wallets, categories)
    val csv = CsvRepository(db, store, time)
    val customTotals = CustomTotalRepository(db, time)
    val presets = PresetRepository(db, time)
    val reconciliation = ReconciliationRepository(db, wallets, categories, transactions, time)
    val backups = BackupRepository(db, store, time, context.cacheDir)

    fun at(dateTime: String): Long =
        LocalDateTime.parse(dateTime).atZone(zone).toInstant().toEpochMilli()

    suspend fun wallet(name: String, initial: Long = 0, type: WalletType = WalletType.CASH): Long =
        wallets.create(WalletInput(name, type, initial, 0xFF00AA00, "wallet")).value()

    suspend fun category(name: String, type: CategoryType = CategoryType.EXPENSE): Long =
        categories.create(CategoryInput(name, type, "category", 0xFFAA0000)).value()

    fun draft(
        walletId: Long,
        categoryId: Long,
        amount: Long,
        type: TransactionType = TransactionType.EXPENSE,
        date: String = "2026-11-28T09:00",
        note: String? = null,
        tagIds: Set<Long> = emptySet(),
        hidden: Boolean = false,
    ) = TransactionDraft(
        type = type, dateTime = at(date), walletId = walletId, amount = amount, note = note,
        splits = listOf(SplitDraft(categoryId, amount, tagIds = tagIds, excludedFromStatistics = hidden)),
    )

    fun transfer(
        from: Long,
        to: Long,
        amount: Long,
        fee: Long = 0,
        payer: FeePayer = FeePayer.SOURCE,
        date: String = "2026-11-28T09:00",
    ) = TransactionDraft(
        type = TransactionType.TRANSFER, dateTime = at(date), walletId = from, toWalletId = to,
        amount = amount, fee = fee, feePayer = payer,
    )

    suspend fun save(draft: TransactionDraft, id: Long? = null): Long =
        transactions.save(TransactionInput(id, draft)).value()

    suspend fun balance(walletId: Long): Long = wallets.get(walletId)!!.balance
}

fun <T> Outcome<T>.value(): T = when (this) {
    is Outcome.Success -> value
    is Outcome.Failure -> throw AssertionError("Expected success but was: ${error.message}")
}

fun Outcome<*>.error() = (this as? Outcome.Failure)?.error
    ?: throw AssertionError("Expected a failure")
