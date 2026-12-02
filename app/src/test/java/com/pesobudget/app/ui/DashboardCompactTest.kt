package com.pesobudget.app.ui

import android.content.Context
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isOff
import androidx.compose.ui.test.isOn
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.MainActivity
import com.pesobudget.app.data.repository.PreferencesRepository
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The compact dashboard through the real activity, database and screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class DashboardCompactTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val hide = hasContentDescription("Hide dashboard details")
    private val show = hasContentDescription("Show dashboard details")
    private val banner = hasTestTag("overspent_banner")
    private val switch = hasTestTag("compact_dashboard")

    /** What compact mode leaves out, each found by something only it shows. */
    private val secondary = listOf(
        hasText("Net worth"),
        hasText("Total debt"),
        hasText("Safe to spend"),
        hasText("Budgets"),
        hasText("Spent ₱", substring = true),
    )

    /** What it keeps. */
    private val essential = listOf(
        hasText("Available balance"),
        hasTestTag("wallet_strip"),
        hasText("Recent transactions"),
        hasText("Siomai", substring = true),
        // The wallet strip has a "See all" of its own.
        button("See all") and !hasContentDescription("See all wallets"),
    )

    /** Wallets of each kind, a budget and a transaction, so every section has content. */
    private fun everySection() {
        val bank = UiData.wallet("Bank", 500_000, WalletType.BANK)
        UiData.wallet("Ipon", 70_000, WalletType.SAVINGS)
        UiData.wallet("Utang", -300_000, WalletType.DEBT)
        val food = UiData.category("Food")
        UiData.monthlyBudget(food, 100_000)
        UiData.expense(bank, food, 25_000, note = "Siomai")
        UiData.finishOnboarding()
        compose.await(hasTestTag("available"), unmerged = true)
    }

    /** Scrolls the whole dashboard looking for [matcher]; the list only builds what shows. */
    private fun onDashboard(matcher: SemanticsMatcher): Boolean =
        runCatching {
            compose.onNodeWithTag("dashboard").performScrollToNode(matcher)
        }.isSuccess

    private fun assertShown(matchers: List<SemanticsMatcher>) {
        for (matcher in matchers) assertTrue(matcher.description, onDashboard(matcher))
    }

    private fun assertCompact() {
        compose.await(show)
        compose.waitForIdle()
        for (matcher in secondary) assertFalse(matcher.description, onDashboard(matcher))
        assertShown(essential)
        assertTrue(onDashboard(hasText("Available balance")))
        compose.onNode(hasTestTag("savings"), useUnmergedTree = true).assertDoesNotExist()
    }

    private fun assertFull() {
        compose.await(hide)
        compose.waitForIdle()
        assertShown(secondary)
        assertShown(essential)
        assertTrue(onDashboard(hasText("Available balance")))
        compose.awaitAmount("savings", "₱700.00")
    }

    private fun openAppearance() {
        compose.tap("Settings")
        compose.scrollAndTap("Appearance")
        compose.await(switch)
    }

    private fun backToDashboard() {
        compose.tapDescribed("Back")
        compose.await(button("Appearance"))
        compose.tap("Dashboard")
    }

    @Test
    fun defaultShowsAllSections() {
        everySection()
        compose.awaitAmount("net_worth", "₱2,450.00")
        compose.awaitAmount("total_debt", "₱3,000.00")
        assertFull()
        compose.onNode(show).assertDoesNotExist()

        openAppearance()
        compose.onNode(switch).assertIsOff()
    }

    @Test
    fun toggleHidesSecondarySectionsAndCards() {
        everySection()
        compose.onNode(hide).performClick()
        assertCompact()
        compose.awaitAmount("available", "₱4,750.00")

        compose.onNode(show).performClick()
        assertFull()
    }

    @Test
    fun warningBannerStillShownInCompactMode() {
        val cash = UiData.wallet("Cash", 100_000)
        val bank = UiData.wallet("Bank", 100_000, WalletType.BANK)
        val food = UiData.category("Food")
        val salary = UiData.category("Salary", CategoryType.INCOME)
        UiData.bucket(cash, "Emergency", 80_000)
        // Still covered, so no warning for this one.
        UiData.bucket(bank, "Travel", 50_000)
        UiData.expense(cash, food, 50_000)
        UiData.finishOnboarding()

        // The warning about savings that have been spent, which opens the wallet.
        val oneWallet = hasText("You have spent ₱300.00 of the money earmarked in Cash.")
        compose.await(banner)
        compose.await(oneWallet)
        compose.onNode(hasText("Savings spent in Bank", substring = true)).assertDoesNotExist()
        assertTrue(onDashboard(hasText("Net worth")))

        compose.onNode(hide).performClick()
        compose.await(show)
        compose.waitForIdle()
        assertFalse(onDashboard(hasText("Net worth")))
        assertTrue(onDashboard(banner))
        compose.await(oneWallet)
        compose.onNode(banner).performClick()
        compose.awaitText("Edit wallet")
        compose.tapDescribed("Back")
        compose.await(show)

        // Several wallets: still one warning, still in compact mode, and it opens the list.
        UiData.expense(bank, food, 80_000)
        compose.await(
            hasText("You have spent money earmarked in Cash and 1 other wallet."),
        )
        assertEquals(1, compose.onAllNodes(banner).fetchSemanticsNodes().size)
        compose.onNode(banner).performClick()
        compose.await(hasContentDescription("Options for Cash"))
        compose.tapDescribed("Back")
        compose.await(banner)

        // Putting the money back clears the warning.
        UiData.expense(cash, salary, 30_000, type = TransactionType.INCOME)
        UiData.expense(bank, salary, 30_000, type = TransactionType.INCOME)
        compose.awaitGone(banner)
    }

    @Test
    fun preferencePersistsAcrossRestart() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "restart.preferences_pb")

        // Each call is a fresh store over the same file, closed again afterwards.
        suspend fun <T> session(use: suspend (PreferencesRepository) -> T): T {
            val job = Job()
            val store = PreferenceDataStoreFactory.create(
                scope = CoroutineScope(Dispatchers.IO + job),
            ) { file }
            return try {
                use(PreferencesRepository(store))
            } finally {
                job.cancelAndJoin()
            }
        }

        assertFalse(session { it.dashboardCompact.first() })
        session { it.setDashboardCompact(true) }
        assertTrue(file.exists())
        assertTrue(session { it.dashboardCompact.first() })
        session { it.setDashboardCompact(false) }
        assertFalse(session { it.dashboardCompact.first() })
    }

    @Test
    fun settingsSwitchAndDashboardIconStayInSync() {
        everySection()

        // The icon sets the switch.
        compose.onNode(hide).performClick()
        compose.await(show)
        openAppearance()
        compose.await(switch and isOn())
        compose.awaitText("Compact dashboard")
        compose.awaitText("Show only your available balance, wallets, and recent transactions.")

        // The switch sets the icon and the layout.
        compose.onNode(switch).performClick()
        compose.await(switch and isOff())
        backToDashboard()
        assertFull()

        openAppearance()
        compose.onNode(switch).performClick()
        compose.await(switch and isOn())
        compose.onNode(switch).assertIsOn()
        backToDashboard()
        assertCompact()

        // A new activity reads the stored setting.
        compose.activityRule.scenario.recreate()
        compose.await(show)
    }
}
