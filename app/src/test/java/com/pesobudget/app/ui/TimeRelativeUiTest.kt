package com.pesobudget.app.ui

import android.app.Application
import android.text.format.DateFormat
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextReplacement
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.usecase.RelativeTime
import com.pesobudget.app.ui.components.Formats
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.LocalDateTime

/**
 * Setting a new transaction's time from other transactions, through the real activity and
 * database. (The spec's "timeRelativeUi:" prefix is this class; a method name cannot hold a
 * colon.)
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class TimeRelativeUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val icon = hasContentDescription("Set time relative to another transaction")
    private val picker = hasTestTag("relative_time_picker")
    private val newTime = hasTestTag("relative_new_time")

    private var cash = 0L
    private var food = 0L

    /** Newest first: Coffee Nov 20 14:00, Lunch Nov 20 12:00, Taxi Nov 19 09:30. */
    private var coffee = 0L
    private var lunch = 0L
    private var taxi = 0L

    private val zone get() = container().time.zone()

    private fun at(day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(2026, 11, day, hour, minute).atZone(zone).toInstant().toEpochMilli()

    private fun formats(): Formats {
        val app = ApplicationProvider.getApplicationContext<Application>()
        return Formats(
            app.resources.configuration.locales[0],
            DateFormat.getTimeFormat(app),
            DateFormat.is24HourFormat(app),
        )
    }

    private fun newTimeText(millis: Long) = "New time: ${formats().dateTime(millis, zone)}"

    @Before
    fun seed() {
        cash = UiData.wallet("Cash", 100_000)
        food = UiData.category("Food")
        coffee = UiData.expense(cash, food, 15_000, "Coffee", dateTime = at(20, 14, 0))
        lunch = UiData.expense(cash, food, 25_000, "Lunch", dateTime = at(20, 12, 0))
        taxi = UiData.expense(cash, food, 30_000, "Taxi", dateTime = at(19, 9, 30))
        UiData.finishOnboarding()
    }

    private fun openAddScreen() {
        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
    }

    private fun openPicker() {
        openAddScreen()
        openPickerFromAddScreen()
    }

    private fun openPickerFromAddScreen() {
        compose.tapDescribed("Set time relative to another transaction")
        compose.await(picker)
        compose.await(hasTestTag("relative_pick_list"))
    }

    private fun row(id: Long) = hasTestTag("pick_t$id")

    private fun pick(id: Long) {
        compose.await(row(id))
        compose.onNode(row(id)).performClick()
    }

    private fun typeIn(tag: String, text: String) {
        val field = compose.onNodeWithTag(tag)
        field.performSemanticsAction(SemanticsActions.RequestFocus)
        field.performTextReplacement(text)
    }

    private fun useThisTime() = compose.onNodeWithTag("relative_use").performClick()

    private fun expectNewTime(millis: Long) =
        compose.await(newTime and hasText(newTimeText(millis)))

    private fun selectMode(mode: String) = compose.tap(mode)

    private fun pickAnchor(id: Long) {
        openPicker()
        pick(id)
        compose.await(hasTestTag("relative_anchor"))
    }

    @Test
    fun iconButtonOpensRelativeTimePicker() {
        openAddScreen()
        compose.await(icon)
        compose.onAllNodes(picker).assertCountEquals(0)

        compose.onNode(icon).performClick()
        compose.await(picker)
        compose.onNodeWithTag("relative_mode_0").assertIsSelected()
        compose.await(hasText("Between two transactions"))
        // Minutes before is the mode it opens in, and asks for the transaction first.
        compose.await(hasText("Choose the transaction to count back from"))
    }

    @Test
    fun minutesBeforePresetsComputeExpectedTime() {
        pickAnchor(coffee)
        for (minutes in listOf(10, 30, 60)) {
            compose.tap("$minutes minutes before")
            expectNewTime(RelativeTime.minutesBefore(at(20, 14, 0), minutes.toLong()))
        }
        // The exact times, worked out by hand: 13:50, 13:30, 13:00.
        assertEquals(at(20, 13, 0), RelativeTime.minutesBefore(at(20, 14, 0), 60))
    }

    @Test
    fun minutesBeforeCustomComputesExpectedTime() {
        pickAnchor(lunch)
        compose.tap("Custom…")
        compose.await(hasTestTag("relative_minutes"))
        typeIn("relative_minutes", "90")
        expectNewTime(at(20, 10, 30))
        // Zero is allowed: the anchor's own time. A day and a bit crosses midnight.
        typeIn("relative_minutes", "0")
        expectNewTime(at(20, 12, 0))
        typeIn("relative_minutes", "1500")
        expectNewTime(at(19, 11, 0))
    }

    @Test
    fun minutesBeforeShowsLivePreviewAsMinutesChange() {
        pickAnchor(coffee)
        compose.tap("Custom…")
        compose.await(hasTestTag("relative_minutes"))
        // Nothing to show until a number is typed.
        compose.onAllNodes(newTime).assertCountEquals(0)
        typeIn("relative_minutes", "15")
        expectNewTime(at(20, 13, 45))
        typeIn("relative_minutes", "45")
        expectNewTime(at(20, 13, 15))
        compose.awaitGone(newTime and hasText(newTimeText(at(20, 13, 45))))
        // Back on a preset it follows that instead.
        compose.tap("10 minutes before")
        expectNewTime(at(20, 13, 50))
    }

    @Test
    fun useThisTimeSetsAddScreenDateTime() {
        pickAnchor(coffee)
        compose.tap("30 minutes before")
        expectNewTime(at(20, 13, 30))
        useThisTime()

        compose.awaitGone(picker)
        val expected = at(20, 13, 30)
        compose.awaitText(formats().time(expected))
        compose.awaitText(formats().date(LocalDate.of(2026, 11, 20)))
        // The usual time button still opens the usual picker.
        compose.onNode(hasContentDescription("Change time")).assertExists()
    }

    @Test
    fun betweenTwoTransactionsAverageIsCorrect() {
        openPicker()
        selectMode("Between two transactions")
        compose.await(hasText("Choose the first transaction"))
        pick(coffee)
        compose.await(hasText("Choose the second transaction"))
        pick(lunch)

        compose.await(hasTestTag("relative_first"))
        compose.await(hasTestTag("relative_second"))
        expectNewTime(at(20, 13, 0))
        // Different days: Nov 20 14:00 and Nov 19 09:30 are 28.5 hours apart.
        compose.onNodeWithTag("relative_second").performClick()
        compose.await(hasText("Choose the second transaction"))
        pick(taxi)
        expectNewTime(at(19, 23, 45))
        useThisTime()
        compose.awaitGone(picker)
        compose.awaitText(formats().time(at(19, 23, 45)))
    }

    @Test
    fun betweenTwoSameTransactionReturnsThatTime() {
        openPicker()
        selectMode("Between two transactions")
        pick(coffee)
        compose.await(hasText("Choose the second transaction"))
        pick(coffee)
        expectNewTime(at(20, 14, 0))
    }

    @Test
    fun betweenShowsLiveResultAsPicksChange() {
        openPicker()
        selectMode("Between two transactions")
        pick(coffee)
        compose.await(hasText("Choose the second transaction"))
        pick(lunch)
        expectNewTime(at(20, 13, 0))

        compose.onNodeWithTag("relative_first").performClick()
        compose.await(hasText("Choose the first transaction"))
        pick(taxi)
        // Taxi (Nov 19 09:30) and Lunch (Nov 20 12:00).
        expectNewTime(RelativeTime.between(at(19, 9, 30), at(20, 12, 0)))
        compose.awaitGone(newTime and hasText(newTimeText(at(20, 13, 0))))
    }

    @Test
    fun pickerUsesHistoryListAndChips() {
        openPicker()
        val formats = formats()
        // The shared chips, without the anchor that only Statistics has.
        compose.await(hasTestTag("filter_bar"))
        compose.await(hasTestTag("stat_search"))
        compose.await(hasTestTag("filter_chip_wallet"))
        compose.await(hasTestTag("filter_chip_category"))
        compose.await(hasTestTag("filter_chip_amount"))
        compose.onAllNodes(hasTestTag("filter_chip_anchor")).assertCountEquals(0)
        // History's list: days with headers, newest first, a row for each transaction.
        compose.await(hasText(formats.dayHeader(LocalDate.of(2026, 11, 20))))
        compose.await(hasText(formats.dayHeader(LocalDate.of(2026, 11, 19))))
        compose.await(row(coffee))
        compose.await(row(lunch))
        compose.await(row(taxi))

        // The search narrows that list as it does in History.
        typeIn("stat_search", "Taxi")
        compose.awaitGone(row(coffee))
        compose.await(row(taxi))
        compose.awaitGone(hasText(formats.dayHeader(LocalDate.of(2026, 11, 20))))
    }

    @Test
    fun pickerFilterStateIsThrowaway() {
        openPicker()
        typeIn("stat_search", "Taxi")
        compose.awaitGone(row(coffee))
        compose.await(hasTestTag("clear_filters"))

        compose.tapDescribed("Close relative time picker")
        compose.awaitGone(picker)
        openPickerFromAddScreen()

        compose.await(row(coffee))
        compose.await(row(lunch))
        compose.await(row(taxi))
        compose.onAllNodes(hasTestTag("clear_filters")).assertCountEquals(0)
        compose.onAllNodes(hasTestTag("stat_search_clear")).assertCountEquals(0)
        // Nothing of it reached History's saved filter.
        assertFalse(runBlocking { container().preferences.historyFilter.first() }.isActive)
    }

    @Test
    fun pickerRowTapSelectsWithoutEditOrDelete() {
        openPicker()
        compose.await(row(coffee))
        // History's rows carry a Delete action, a menu and swipe-to-delete; these carry none.
        val actions = compose.onNode(row(coffee)).fetchSemanticsNode().config
            .getOrNull(SemanticsActions.CustomActions)
        assertNull(actions)
        compose.onAllNodes(hasTestTag("history_list")).assertCountEquals(0)
        compose.onAllNodes(hasTestTag("row_t$coffee")).assertCountEquals(0)
        compose.onAllNodes(hasContentDescription("Show in statistics")).assertCountEquals(0)

        compose.onNode(row(coffee)).performClick()
        compose.await(hasTestTag("relative_anchor"))
        // Still the Add screen under the picker, and nothing was changed or removed.
        compose.onAllNodes(hasText("Edit transaction")).assertCountEquals(0)
        assertEquals(3, UiData.transactionCount())
        compose.onAllNodes(hasText("Choose the transaction to count back from"))
            .assertCountEquals(0)
    }

    @Test
    fun anchorDeletedBeforeUseClearsSelectionWithError() {
        pickAnchor(coffee)
        compose.tap("10 minutes before")
        expectNewTime(at(20, 13, 50))
        compose.onNodeWithTag("relative_use").assertIsEnabled()

        runBlocking { container().transactions.delete(coffee) }

        compose.await(hasText("That transaction was deleted. Pick another."))
        compose.await(hasText("Choose the transaction to count back from"))
        compose.awaitGone(hasTestTag("relative_use"))
        compose.onAllNodes(newTime).assertCountEquals(0)
        compose.onAllNodes(hasTestTag("relative_anchor")).assertCountEquals(0)

        // Picking another clears the message and carries on.
        pick(lunch)
        compose.await(hasTestTag("relative_anchor"))
        compose.onAllNodes(hasText("That transaction was deleted. Pick another."))
            .assertCountEquals(0)
        expectNewTime(at(20, 11, 50))
    }

    @Test
    fun iconButtonHiddenInEditMode() {
        compose.tap("History")
        compose.await(hasTestTag("row_t$coffee"))
        compose.onNode(hasTestTag("row_t$coffee")).performClick()
        compose.await(hasText("Edit transaction"))
        // Its time is on screen, so the form has loaded and the date and time row is there.
        compose.awaitText(formats().time(at(20, 14, 0)))
        compose.onAllNodes(icon).assertCountEquals(0)
    }

    @Test
    fun negativeCustomMinutesBlocksUseThisTime() {
        pickAnchor(coffee)
        compose.tap("Custom…")
        compose.await(hasTestTag("relative_minutes"))
        typeIn("relative_minutes", "-5")
        compose.await(hasText("Minutes can't be negative."))
        compose.onNodeWithTag("relative_use").assertIsNotEnabled()
        compose.onAllNodes(newTime).assertCountEquals(0)

        typeIn("relative_minutes", "5")
        compose.awaitGone(hasText("Minutes can't be negative."))
        compose.onNodeWithTag("relative_use").assertIsEnabled()
        expectNewTime(at(20, 13, 55))

        typeIn("relative_minutes", "100001")
        compose.await(hasText("Use at most 100000 minutes."))
        compose.onNodeWithTag("relative_use").assertIsNotEnabled()
    }

    @Test
    fun savedTransactionStoresPlainDateTime() {
        val before = setOf(coffee, lunch, taxi)
        openAddScreen()
        compose.onNodeWithTag("amount").performTextReplacement("240")
        compose.choose("Category", "Food")
        openPickerFromAddScreen()
        pick(coffee)
        compose.tap("30 minutes before")
        expectNewTime(at(20, 13, 30))
        useThisTime()
        compose.awaitGone(picker)
        compose.onNodeWithTag("save").performClick()
        compose.awaitGone(hasTestTag("amount"))

        fun saved() = runBlocking {
            val today = container().time.today()
            container().transactions
                .findForPicker("", today, formats().firstDayOfWeek)
                .single { it.transaction.id !in before }
        }
        val stored = saved()
        assertEquals(at(20, 13, 30), stored.transaction.dateTime)

        // Not linked: the anchor can go, or change, and the saved time stays what it was.
        runBlocking { container().transactions.delete(coffee) }
        assertEquals(at(20, 13, 30), saved().transaction.dateTime)

        // Reopened, it shows that time and the picker is not offered.
        compose.tap("History")
        compose.await(hasTestTag("row_t${stored.transaction.id}"))
        compose.onNode(hasTestTag("row_t${stored.transaction.id}")).performClick()
        compose.await(hasText("Edit transaction"))
        compose.awaitText(formats().time(at(20, 13, 30)))
    }
}
