package com.pesobudget.app.widget

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.pesobudget.app.AppContainer
import com.pesobudget.app.MainActivity
import com.pesobudget.app.R
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.ui.nav.Routes

/** Builds what the widget shows, from [WidgetState]. */
object WidgetViews {
    /**
     * Figures are always shown as they are: hiding balances is a state of the open app only, and
     * is never kept for the widget.
     */
    fun build(context: Context, state: WidgetState): RemoteViews {
        val views = RemoteViews(context.packageName, R.layout.widget)
        when (state) {
            is WidgetState.Figures -> {
                views.setTextViewText(R.id.widget_available, Money.formatVisible(state.available))
                views.setTextViewText(R.id.widget_safe, Money.formatVisible(state.safeToSpend))
                views.setViewVisibility(R.id.widget_safe_row, View.VISIBLE)
                views.setViewVisibility(R.id.widget_available_label, View.VISIBLE)
                views.setViewVisibility(R.id.widget_refresh, View.GONE)
            }
            WidgetState.NoWallets -> {
                views.setTextViewText(R.id.widget_available, context.getString(R.string.widget_no_wallets))
                views.setViewVisibility(R.id.widget_safe_row, View.GONE)
                views.setViewVisibility(R.id.widget_available_label, View.GONE)
                views.setViewVisibility(R.id.widget_refresh, View.GONE)
            }
            WidgetState.Unavailable -> {
                views.setTextViewText(R.id.widget_available, context.getString(R.string.widget_unavailable))
                views.setViewVisibility(R.id.widget_safe_row, View.GONE)
                views.setViewVisibility(R.id.widget_available_label, View.GONE)
                views.setViewVisibility(R.id.widget_refresh, View.VISIBLE)
            }
        }
        views.setOnClickPendingIntent(R.id.widget_root, dashboardPendingIntent(context))
        return views
    }

    /** Reads the figures within [timeoutMillis] and builds the widget from them. */
    suspend fun render(
        context: Context,
        container: AppContainer,
        timeoutMillis: Long = LOAD_TIMEOUT_MILLIS,
    ): RemoteViews = build(
        context,
        WidgetFigures.loadWithin(container.wallets, container.budgets, timeoutMillis),
    )

    /** Opens the app on the dashboard, whatever it was showing. */
    fun dashboardIntent(context: Context): Intent =
        Intent(context, MainActivity::class.java)
            .putExtra(MainActivity.EXTRA_DESTINATION, Routes.DASHBOARD)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)

    fun dashboardPendingIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context,
            0,
            dashboardIntent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )

    /** Longer than this, the widget asks to open the app rather than hold up the update. */
    const val LOAD_TIMEOUT_MILLIS = 1_000L
}
