package com.pesobudget.app.ui

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performClick
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FilterDateRange
import com.pesobudget.app.domain.model.HistoryViewMode
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.ui.screens.history.calendarDayTag
import com.pesobudget.app.ui.screens.history.calendarNetTag
import com.pesobudget.app.ui.screens.history.leadingBlanks
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.time.LocalDate
import java.time.ZoneId

/** History's calendar view, through the real activity and database. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class CalendarUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val first = LocalDate.now().withDayOfMonth(1)

    private fun day(dayOfMonth: Int, monthsBack: Long = 0): LocalDate =
        first.minusMonths(monthsBack).withDayOfMonth(dayOfMonth)

    private fun at(date: LocalDate): Long =
        date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun cell(date: LocalDate) = hasTestTag(calendarDayTag(date))

    private fun openCalendar() {
        UiData.finishOnboarding()
        compose.tap("History")
        compose.tapDescribed("Calendar view")
        compose.await(hasTestTag("cal_month"))
    }

    private fun assertNoNet(date: LocalDate) =
        compose.onAllNodes(hasTestTag(calendarNetTag(date)), useUnmergedTree = true)
            .assertCountEquals(0)

    private fun viewMode() = runBlocking { container().preferences.historyViewMode.first() }

    @Test
    fun weeksStartOnMonday() {
        // 2026-11-01 is a Sunday, so six cells come before it; 2026-06-01 is a Monday.
        assertEquals(6, leadingBlanks(LocalDate.of(2026, 11, 1)))
        assertEquals(1, leadingBlanks(LocalDate.of(2026, 12, 1)))
        assertEquals(0, leadingBlanks(LocalDate.of(2026, 6, 1)))
    }

    @Test
    fun switchingToCalendarShowsMonthGrid() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.expense(cash, food, 2_500, note = "Siomai", dateTime = at(day(5)))
        UiData.finishOnboarding()
        compose.tap("History")
        compose.await(button("Siomai", substring = true))
        assertEquals(HistoryViewMode.GROUPED, viewMode())

        compose.tapDescribed("Calendar view")
        compose.await(hasTestTag("cal_month") and hasText(first.year.toString(), substring = true))
        compose.await(cell(first))
        compose.await(cell(first.withDayOfMonth(first.lengthOfMonth())))
        compose.onAllNodes(hasTestTag("history_list")).assertCountEquals(0)
        compose.onAllNodes(hasTestTag("history_expand_toggle")).assertCountEquals(0)
        assertEquals(HistoryViewMode.CALENDAR, viewMode())

        // Back to the list it came from.
        compose.tapDescribed("List view")
        compose.await(hasTestTag("history_list"))
        assertEquals(HistoryViewMode.GROUPED, viewMode())
    }

    @Test
    fun dayCellShowsNetOfTransactionsOnThatDay() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        val salary = UiData.category("Salary", CategoryType.INCOME)
        // Income less expense: +₱750 on the 5th.
        UiData.expense(cash, salary, 100_000, type = TransactionType.INCOME, dateTime = at(day(5)))
        UiData.expense(cash, food, 25_000, dateTime = at(day(5)))
        // A loss on the 7th, and a day that nets to zero on the 3rd.
        UiData.expense(cash, food, 12_345, dateTime = at(day(7)))
        UiData.expense(cash, salary, 5_000, type = TransactionType.INCOME, dateTime = at(day(3)))
        UiData.expense(cash, food, 5_000, dateTime = at(day(3)))
        openCalendar()

        compose.awaitAmount(calendarNetTag(day(5)), "₱750")
        compose.awaitAmount(calendarNetTag(day(7)), "-₱123")
        compose.awaitAmount(calendarNetTag(day(3)), "₱0")
        // A day without transactions has no number.
        assertNoNet(day(6))
    }

    @Test
    fun hiddenFromStatisticsSplitsCountInDayNet() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.expense(cash, food, 10_000, dateTime = at(day(5)))
        UiData.expense(cash, food, 20_000, hidden = true, dateTime = at(day(5)))
        openCalendar()

        compose.awaitAmount(calendarNetTag(day(5)), "-₱300")
    }

    @Test
    fun prevNextMonthArrowsChangeMonth() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.expense(cash, food, 4_000, dateTime = at(day(10, monthsBack = 1)))
        openCalendar()
        compose.await(cell(first))

        compose.tapDescribed("Previous month")
        compose.await(cell(first.minusMonths(1)))
        compose.awaitGone(cell(first))
        compose.awaitAmount(calendarNetTag(day(10, monthsBack = 1)), "-₱40")

        compose.tapDescribed("Next month")
        compose.await(cell(first))
        compose.tapDescribed("Next month")
        compose.await(cell(first.plusMonths(1)))
        compose.awaitGone(cell(first))
    }

    @Test
    fun todayButtonJumpsToCurrentMonth() {
        UiData.finishOnboarding()
        openCalendar()
        compose.tapDescribed("Previous month")
        compose.tapDescribed("Previous month")
        compose.await(cell(first.minusMonths(2)))

        compose.tap("Today")
        compose.await(cell(first))
        compose.awaitGone(cell(first.minusMonths(2)))
    }

    @Test
    fun tappingDayShowsTransactionsBelow() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        val lunch = UiData.expense(cash, food, 2_500, note = "Siomai", dateTime = at(day(5)))
        val dinner = UiData.expense(cash, food, 9_900, note = "Taho", dateTime = at(day(6)))
        openCalendar()
        compose.await(cell(day(5)))

        compose.onNode(cell(day(5))).performClick()
        compose.await(hasTestTag("row_t$lunch"))
        compose.onNode(cell(day(5))).assertIsSelected()
        // Only that day's rows.
        compose.onAllNodes(hasTestTag("row_t$dinner")).assertCountEquals(0)

        compose.onNode(cell(day(6))).performClick()
        compose.await(hasTestTag("row_t$dinner"))
        compose.awaitGone(hasTestTag("row_t$lunch"))
    }

    @Test
    fun tappingSameDayDeselects() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        val lunch = UiData.expense(cash, food, 2_500, note = "Siomai", dateTime = at(day(5)))
        openCalendar()
        compose.await(cell(day(5)))

        compose.onNode(cell(day(5))).performClick()
        compose.await(hasTestTag("row_t$lunch"))

        compose.onNode(cell(day(5))).performClick()
        compose.awaitGone(hasTestTag("row_t$lunch"))
        compose.awaitGone(hasTestTag("cal_day_empty"))
    }

    @Test
    fun historyFilterAppliesToDayNets() {
        val cash = UiData.wallet("Cash", 100_000)
        val bank = UiData.wallet("Bank", 100_000)
        val food = UiData.category("Food")
        UiData.expense(cash, food, 10_000, dateTime = at(day(5)))
        UiData.expense(bank, food, 40_000, dateTime = at(day(5)))
        UiData.expense(bank, food, 7_000, dateTime = at(day(8)))
        runBlocking {
            container().preferences.setHistoryFilter(TransactionFilter(walletIds = setOf(cash)))
        }
        openCalendar()

        // Only the Cash expense counts on the 5th; the day only Bank spent on has no number.
        compose.awaitAmount(calendarNetTag(day(5)), "-₱100")
        assertNoNet(day(8))
    }

    @Test
    fun dateRangeFilterGreysOutDaysOutsideRange() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.expense(cash, food, 10_000, dateTime = at(day(6)))
        runBlocking {
            container().preferences.setHistoryFilter(
                TransactionFilter(dateRange = FilterDateRange.Custom(day(5), day(7))),
            )
        }
        openCalendar()
        compose.awaitAmount(calendarNetTag(day(6)), "-₱100")

        compose.onNode(cell(day(5))).assertIsEnabled()
        compose.onNode(cell(day(7))).assertIsEnabled()
        compose.onNode(cell(day(4))).assertIsNotEnabled()
        compose.onNode(cell(day(8))).assertIsNotEnabled()
    }

    @Test
    fun emptyMonthShowsMutedMessage() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.expense(cash, food, 4_000, dateTime = at(day(10, monthsBack = 1)))
        openCalendar()

        // The grid is there, empty, with the message under it.
        compose.await(cell(first))
        compose.await(hasTestTag("cal_month_empty") and hasText("No transactions this month"))
        assertNoNet(day(10))

        compose.tapDescribed("Previous month")
        compose.awaitGone(hasTestTag("cal_month_empty"))
    }
}
