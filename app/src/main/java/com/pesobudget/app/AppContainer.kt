package com.pesobudget.app

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.preferencesDataStoreFile
import com.pesobudget.app.data.database.AppDatabase
import com.pesobudget.app.data.repository.AttachmentStore
import com.pesobudget.app.data.repository.BackupRepository
import com.pesobudget.app.data.repository.BudgetRepository
import com.pesobudget.app.data.repository.CategoryRepository
import com.pesobudget.app.data.repository.CsvRepository
import com.pesobudget.app.data.repository.CustomTotalRepository
import com.pesobudget.app.data.repository.DeletionManager
import com.pesobudget.app.data.repository.Documents
import com.pesobudget.app.data.repository.PreferencesRepository
import com.pesobudget.app.data.repository.PresetRepository
import com.pesobudget.app.data.repository.ReconciliationRepository
import com.pesobudget.app.data.repository.SetupRepository
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.data.repository.TimeSource
import com.pesobudget.app.data.repository.TransactionRepository
import com.pesobudget.app.data.repository.WalletRepository
import com.pesobudget.app.domain.money.MoneyMask
import com.pesobudget.app.ui.components.BalanceVisibility
import com.pesobudget.app.widget.WidgetUpdater
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Manual dependency injection: one instance of everything, owned by the application. */
class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    val time = TimeSource()

    /** In memory only: a new container, which is a cold start, shows balances again. */
    val balances = BalanceVisibility().also { visibility ->
        MoneyMask.isHidden = { visibility.hidden }
    }
    private val database by lazy { AppDatabase.create(appContext) }

    val attachments = AttachmentStore(appContext)
    val preferences by lazy {
        // The application owns one container, so the file has exactly one store.
        PreferencesRepository(
            PreferenceDataStoreFactory.create {
                appContext.preferencesDataStoreFile("settings")
            },
        )
    }
    val wallets by lazy { WalletRepository(database, time) }
    val categories by lazy { CategoryRepository(database) }
    val transactions by lazy { TransactionRepository(database, attachments, time) }
    val budgets by lazy { BudgetRepository(database, time) }
    val customTotals by lazy { CustomTotalRepository(database, time) }
    val presets by lazy { PresetRepository(database, time) }
    val reconciliation by lazy {
        ReconciliationRepository(database, wallets, categories, transactions, time)
    }
    val stats by lazy { StatsRepository(database) }
    val setup by lazy { SetupRepository(database, wallets, categories) }
    val deletions by lazy { DeletionManager(transactions, scope) }
    val csv by lazy { CsvRepository(database, attachments, time) }
    val backups by lazy { BackupRepository(database, attachments, time, appContext.cacheDir) }
    val documents = Documents(appContext.contentResolver)

    /** Keeps the home-screen widget up to date with the data. */
    val widgets = WidgetUpdater(appContext)

    /** Starts watching the data for changes the widget has to show. */
    fun watchForWidgetUpdates() {
        widgets.watch(database.invalidationTracker)
    }

    /** Clears receipts left behind by abandoned entries or interrupted deletions. */
    fun cleanUpOrphanedFiles() {
        scope.launch(Dispatchers.IO) {
            runCatching {
                attachments.deleteUnreferenced(
                    referenced = database.attachmentDao().allPaths().toSet(),
                    modifiedBefore = time.nowMillis() - ORPHAN_AGE_MILLIS,
                )
            }
        }
    }

    private companion object {
        const val ORPHAN_AGE_MILLIS = 24L * 60 * 60 * 1000
    }
}
