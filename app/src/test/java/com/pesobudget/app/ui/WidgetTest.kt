package com.pesobudget.app.ui

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.view.View
import android.widget.FrameLayout
import android.widget.RemoteViews
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.MainActivity
import com.pesobudget.app.PesoBudgetApp
import com.pesobudget.app.R
import com.pesobudget.app.ui.nav.Routes
import com.pesobudget.app.widget.BalanceWidgetProvider
import com.pesobudget.app.widget.WidgetViews
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

/** The home-screen widget, with its figures worked out and its views built as the system would. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = PHONE)
class WidgetTest {
    private val context: Context get() = ApplicationProvider.getApplicationContext<PesoBudgetApp>()

    private fun render(timeoutMillis: Long = WidgetViews.LOAD_TIMEOUT_MILLIS): View {
        val views = runBlocking { WidgetViews.render(context, container(), timeoutMillis) }
        return views.apply(context, FrameLayout(context))
    }

    private fun text(root: View, id: Int) = root.findViewById<TextView>(id).text.toString()

    private fun <T> awaitChange(table: String, change: () -> T): T {
        val result = change()
        runBlocking {
            withTimeout(20_000) { container().widgets.changedTables.first { table in it } }
        }
        return result
    }

    @Test
    fun providerComputesAvailableAndSafeToSpend() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        // ₱300 may be spent on food this month, and ₱100 has been.
        UiData.monthlyBudget(food, 30_000)
        UiData.expense(cash, food, 10_000)

        val root = render()

        // Available is ₱1,000 less ₱100; safe to spend is that less the ₱200 still reserved.
        assertEquals("Available", text(root, R.id.widget_available_label))
        assertEquals("₱900.00", text(root, R.id.widget_available))
        assertEquals("₱700.00", text(root, R.id.widget_safe))
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_safe_row).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_refresh).visibility)
    }

    @Test
    fun figuresAreNeverMasked() {
        UiData.wallet("Cash", 250_000)
        container().balances.toggle()

        val root = render()

        assertEquals("₱2,500.00", text(root, R.id.widget_available))
        assertEquals("₱2,500.00", text(root, R.id.widget_safe))
    }

    @Test
    fun emptyStateShownWhenNoWalletsExist() {
        val root = render()

        assertEquals("Add your first wallet", text(root, R.id.widget_available))
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_safe_row).visibility)
        // Tapping it still opens the app, which shows onboarding.
        assertTrue(root.hasOnClickListeners())
    }

    @Test
    fun asksToOpenAppWhenFiguresTakeTooLong() {
        UiData.wallet("Cash", 100_000)

        val root = render(timeoutMillis = 0)

        assertEquals("Open app to refresh", text(root, R.id.widget_available))
        assertEquals(View.VISIBLE, root.findViewById<View>(R.id.widget_refresh).visibility)
        assertEquals(View.GONE, root.findViewById<View>(R.id.widget_safe_row).visibility)
    }

    @Test
    fun tapActionTargetsDashboard() {
        val pending = WidgetViews.dashboardPendingIntent(context)
        val shadow = shadowOf(pending)

        assertTrue(shadow.isActivityIntent)
        val intent = shadow.savedIntents.single()
        assertEquals(MainActivity::class.java.name, intent.component?.className)
        assertEquals(Routes.DASHBOARD, intent.getStringExtra(MainActivity.EXTRA_DESTINATION))
        // The whole widget carries it.
        assertTrue(render().hasOnClickListeners())
    }

    @Test
    fun updateTriggeredOnTransactionSave() {
        val cash = awaitChange("wallets") { UiData.wallet("Cash", 100_000) }
        val food = UiData.category("Food")
        assertTrue("transactions" !in container().widgets.changedTables.value)

        awaitChange("transactions") { UiData.expense(cash, food, 2_500) }
        assertTrue(container().widgets.requests.value > 0)
    }

    @Test
    fun updateTriggeredOnBudgetChange() {
        UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        awaitChange("budgets") { UiData.monthlyBudget(food, 30_000) }
    }

    @Test
    fun manifestDeclaresProviderAndLabel() {
        val receiver = context.packageManager.getReceiverInfo(
            ComponentName(context, BalanceWidgetProvider::class.java),
            PackageManager.GET_META_DATA,
        )

        assertEquals("PesoBudget", receiver.loadLabel(context.packageManager).toString())
        assertTrue(receiver.exported)
        assertNotNull(receiver.metaData)
        assertEquals(R.xml.widget_info, receiver.metaData.getInt("android.appwidget.provider"))
    }
}
