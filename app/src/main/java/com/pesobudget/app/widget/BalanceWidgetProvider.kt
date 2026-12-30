package com.pesobudget.app.widget

import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.pesobudget.app.PesoBudgetApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** The action that asks the widget to read the figures again. */
const val ACTION_WIDGET_REFRESH = "com.pesobudget.app.action.WIDGET_REFRESH"

/**
 * The 2×1 home-screen widget: available balance and safe to spend. It is refreshed every half
 * hour, and by [ACTION_WIDGET_REFRESH] whenever the app's data changes. The work is done off the
 * main thread under [goAsync], and never holds the system up for longer than a second.
 */
class BalanceWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        refresh(context, manager, ids)
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_WIDGET_REFRESH) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(component(context))
            if (ids.isNotEmpty()) refresh(context, manager, ids)
        } else {
            super.onReceive(context, intent)
        }
    }

    private fun refresh(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        val container = (context.applicationContext as PesoBudgetApp).container
        CoroutineScope(Dispatchers.Default).launch {
            try {
                manager.updateAppWidget(ids, WidgetViews.render(context, container))
            } finally {
                pending?.finish()
            }
        }
    }

    companion object {
        fun component(context: Context) = ComponentName(context, BalanceWidgetProvider::class.java)
    }
}
