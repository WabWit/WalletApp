package com.pesobudget.app.widget

import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.room.InvalidationTracker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

/**
 * Tells the widget when the figures it shows may have changed. Every save, edit and deletion of
 * transactions, wallets, categories and budgets goes through the database, so one observer on
 * those tables covers each way in: the add screen, undo, imports, restores, reconciliation and
 * the settings screens alike.
 */
class WidgetUpdater(context: Context) {
    private val appContext = context.applicationContext
    private val count = MutableStateFlow(0)

    /** How many updates have been asked for; it only grows. */
    val requests: StateFlow<Int> = count.asStateFlow()

    private val changed = MutableStateFlow<Set<String>>(emptySet())

    /** The names of the tables that have changed since the app started; it only grows. */
    val changedTables: StateFlow<Set<String>> = changed.asStateFlow()

    /**
     * Asks the widget, when one is on a home screen, to read the figures again. [tables] are
     * the ones that changed.
     */
    fun requestUpdate(tables: Set<String> = emptySet()) {
        changed.update { it + tables }
        count.update { it + 1 }
        val manager = AppWidgetManager.getInstance(appContext)
        if (manager.getAppWidgetIds(BalanceWidgetProvider.component(appContext)).isEmpty()) return
        appContext.sendBroadcast(
            Intent(ACTION_WIDGET_REFRESH).setComponent(BalanceWidgetProvider.component(appContext)),
        )
    }

    /** Asks for an update whenever one of the tables behind the figures changes. */
    fun watch(tracker: InvalidationTracker) {
        tracker.addObserver(
            object : InvalidationTracker.Observer(TABLES) {
                override fun onInvalidated(tables: Set<String>) = requestUpdate(tables)
            },
        )
    }

    private companion object {
        val TABLES = arrayOf("transactions", "transaction_splits", "wallets", "categories", "budgets")
    }
}
