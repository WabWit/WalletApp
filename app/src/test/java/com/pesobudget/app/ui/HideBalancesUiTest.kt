package com.pesobudget.app.ui

import android.app.Application
import android.text.format.DateFormat
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.datastore.preferences.preferencesDataStoreFile
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.MainActivity
import com.pesobudget.app.data.repository.BudgetInput
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.money.MoneyMask
import com.pesobudget.app.ui.components.BalanceVisibility
import com.pesobudget.app.ui.components.Formats
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate

/** Hiding balances, through the real activity, database and screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class HideBalancesUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val hide = hasContentDescription("Hide balances")
    private val show = hasContentDescription("Show balances")

    /** Text or a description that spells out a peso amount: ₱ and a digit. */
    private val showsAmount = SemanticsMatcher("shows a peso amount") { node ->
        val amount = Regex("₱\\s?\\d")
        val texts = node.config.getOrNull(SemanticsProperties.Text).orEmpty().map { it.text }
        val described = node.config.getOrNull(SemanticsProperties.ContentDescription).orEmpty()
        (texts + described).any { amount.containsMatchIn(it) }
    }

    private val showsMask = hasText("₱••••••", substring = true)

    private var cash = 0L
    private var food = 0L

    @Before
    fun seed() {
        cash = UiData.wallet("Cash", 100_000)
        food = UiData.category("Food")
        UiData.expense(cash, food, 15_000, "Coffee")
        UiData.customTotalByType("Pocket money", WalletType.CASH)
        runBlocking {
            container().budgets.save(
                BudgetInput(
                    categoryId = food,
                    amount = 50_000,
                    periodType = PeriodType.MONTHLY,
                    startDate = LocalDate.now().withDayOfMonth(1),
                ),
            )
        }
        UiData.finishOnboarding()
    }

    /** The masked state is shared by the whole process; leave it as a cold start finds it. */
    private fun formats(): Formats {
        val app = ApplicationProvider.getApplicationContext<Application>()
        return Formats(
            app.resources.configuration.locales[0],
            DateFormat.getTimeFormat(app),
            DateFormat.is24HourFormat(app),
        )
    }

    @After
    fun showAgain() {
        if (container().balances.hidden) container().balances.toggle()
    }

    private fun hideBalances() {
        compose.await(hide)
        compose.onNode(hide).performClick()
        compose.await(show)
    }

    private fun assertMasked() {
        compose.await(showsMask)
        compose.onAllNodes(showsAmount, useUnmergedTree = true).assertCountEquals(0)
    }

    private fun focusAndType(tag: String, text: String) {
        val field = compose.onNodeWithTag(tag)
        field.performScrollTo()
        field.performSemanticsAction(SemanticsActions.RequestFocus)
        field.performTextReplacement(text)
    }

    @Test
    fun toggleIsInMemoryOnly() {
        // A new state, which is what a cold start builds, shows balances.
        assertFalse(BalanceVisibility().hidden)
        assertFalse(container().balances.hidden)
        val settings = ApplicationProvider.getApplicationContext<Application>()
            .preferencesDataStoreFile("settings")
        fun stored() = if (settings.exists()) settings.readBytes().toList() else null
        val before = stored()

        hideBalances()
        assertTrue(container().balances.hidden)
        assertEquals("₱••••••", MoneyMask.MASKED)

        // Nothing was saved: the stored settings are exactly what they were.
        assertEquals(before, stored())

        // Turning the screen over keeps it, as the process is the same...
        compose.activityRule.scenario.recreate()
        compose.await(show)
        // ...and showing again is one tap, so no saved copy can disagree.
        compose.onNode(show).performClick()
        compose.await(hide)
        assertFalse(container().balances.hidden)
    }

    @Test
    fun masksEveryMoneyDisplay() {
        // The figures are really there first, so the checks below are not vacuous.
        compose.await(hasText("My totals"))
        compose.await(showsAmount)
        compose.await(hasText("Pocket money"))
        compose.onNodeWithTag("dashboard").performScrollToNode(hasText("Spent", substring = true))
        compose.await(hasText("Spent ₱150.00 of ₱500.00"))

        hideBalances()
        // Dashboard: available, wallet strip, custom total, budget card, recent transaction.
        compose.await(hasText("Pocket money"))
        assertMasked()
        compose.onNodeWithTag("dashboard").performScrollToNode(hasText("30%"))
        compose.await(hasText("30%"))
        assertMasked()

        // Wallets list.
        compose.tap("Settings")
        compose.scrollAndTap("Wallets")
        compose.await(hasText("Cash"))
        assertMasked()
        compose.tapDescribed("Back")

        // History row and day total.
        compose.tap("History")
        compose.await(hasText("Coffee", substring = true))
        assertMasked()

        // Statistics totals, averages and charts' text.
        compose.tap("Statistics")
        compose.await(hasTestTag("statistics"))
        compose.onNodeWithTag("statistics").performScrollToNode(hasText("1 transaction"))
        compose.await(hasText("1 transaction"))
        assertMasked()

        // Showing again brings every figure back.
        compose.tap("Dashboard")
        compose.onNode(show).performClick()
        compose.await(showsAmount)
        compose.onAllNodes(showsMask, useUnmergedTree = true).assertCountEquals(0)
    }

    @Test
    fun doesNotMaskActiveInputField() {
        hideBalances()
        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
        focusAndType("amount", "250+500")
        val shown = compose.onNodeWithTag("amount").fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.EditableText)?.text
        assertEquals("250+500", shown)
        // What the typed expression comes to is part of the input, so it is shown too.
        compose.awaitText("= ₱750.00")
    }

    /** The wallet form holds the balance as typed text; the wallet's balance line is masked. */
    @Test
    fun walletFormShowsItsInputWhileBalanceIsHidden() {
        hideBalances()
        compose.tap("Settings")
        compose.scrollAndTap("Wallets")
        compose.tap("Cash")
        compose.awaitText("Initial balance")
        compose.await(hasText("Current balance: ₱••••••"))
        val balance = compose.field("Initial balance").fetchSemanticsNode().config
            .getOrNull(SemanticsProperties.EditableText)?.text
        assertEquals("1000.00", balance)
    }

    @Test
    fun doesNotMaskCountsDatesPercentages() {
        compose.await(hasText("My totals"))
        hideBalances()
        // A percentage on the budget card.
        compose.onNodeWithTag("dashboard").performScrollToNode(hasText("30%"))
        compose.await(hasText("30%"))
        // The date on a History day header, and the count on Statistics.
        compose.tap("History")
        val today = container().time.today().date
        compose.await(hasText(formats().dayHeader(today), substring = true))
        compose.tap("Statistics")
        compose.await(hasTestTag("statistics"))
        compose.onNodeWithTag("statistics").performScrollToNode(hasText("1 transaction"))
        compose.await(hasText("1 transaction"))
    }

    @Test
    fun toggleIconReflectsStateAndContentDescription() {
        compose.await(hide)
        compose.onAllNodes(show).assertCountEquals(0)
        compose.onNode(hide).performClick()
        compose.await(show)
        compose.onAllNodes(hide).assertCountEquals(0)
        compose.onNode(show).performClick()
        compose.await(hide)
        compose.onAllNodes(show).assertCountEquals(0)
    }
}
