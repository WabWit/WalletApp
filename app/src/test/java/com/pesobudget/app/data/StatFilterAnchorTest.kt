package com.pesobudget.app.data

import com.pesobudget.app.domain.model.statisticsFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.period.StatsWindow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** The anchor: a period that starts at a transaction and runs until now. */
@RunWith(RobolectricTestRunner::class)
class StatFilterAnchorTest {
    private lateinit var repo: TestRepositories
    private lateinit var f: StatFilterFixture

    @Before
    fun open() = runBlocking {
        repo = TestRepositories()
        f = StatFilterFixture(repo)
        f.seed()
    }

    @After
    fun close() = repo.db.close()

    private fun now() = repo.time.nowMillis()

    @Test
    fun anchorSetsRangeFromTransactionDateToNow() = runBlocking {
        // A late October expense, to be in the window before.
        f.add(TransactionType.EXPENSE, "2026-10-20T09:00", f.food, 700, f.cash, "Late October")
        val anchor = repo.at("2026-11-06T09:00") // the coffee beans
        val window = StatsWindow.anchored(anchor, now(), repo.zone)

        assertEquals(anchor, window.startMillis)
        assertEquals(now() + 1, window.endMillisExclusive)
        assertEquals(LocalDate.of(2026, 11, 6), window.range.start)
        assertEquals(LocalDate.of(2026, 11, 29), window.range.endExclusive)
        assertTrue(window.anchored)

        val result = f.statistics(window)
        // Coffee beans, landlord, movie night and concert; the sandwich and the payday are before.
        assertEquals(1_500 + 5_000 + 1_234 + 2_500, result.totals.expense)
        assertEquals(0, result.totals.income)
        assertEquals(4, result.expenseSummary.count)
        assertEquals(result.totals.expense, result.trend.points.sumOf { it.total })

        // The window before is as long, ends where this one starts, and reads the same filter.
        assertEquals(anchor, window.previousEndMillisExclusive)
        assertEquals(window.endMillisExclusive - anchor, anchor - window.previousStartMillis)
        // Late October (700) and the sandwich of the 5th (3,000), and the payday of the 3rd.
        assertEquals(700 + 3_000, result.previousTotals.expense)
        assertEquals(10_000, result.previousTotals.income)
    }

    @Test
    fun anchorIncludesTheAnchorTransaction() = runBlocking {
        val anchor = repo.at("2026-11-07T09:00") // the landlord
        f.add(TransactionType.EXPENSE, "2026-11-07T09:00", f.fun_, 111, f.cash, "Same moment")
        f.add(TransactionType.EXPENSE, "2026-11-07T08:59", f.fun_, 222, f.cash, "A minute before")

        val result = f.statistics(StatsWindow.anchored(anchor, now(), repo.zone))
        assertEquals(5_000 + 111 + 1_234 + 2_500, result.totals.expense)

        // The anchor alone is a window of its own moment, and still holds it.
        val onlyAnchor = f.statistics(StatsWindow.anchored(anchor, anchor, repo.zone))
        assertEquals(5_000 + 111, onlyAnchor.totals.expense)
        // Dated after now it still counts itself.
        val early = f.statistics(StatsWindow.anchored(anchor, anchor - 1_000_000, repo.zone))
        assertEquals(5_000 + 111, early.totals.expense)
    }

    @Test
    fun anchorRangeAdvancesWithNow() = runBlocking {
        val anchor = repo.at("2026-11-07T09:00")
        f.add(TransactionType.EXPENSE, "2026-11-29T10:00", f.fun_, 900, f.cash, "Tomorrow")

        val first = StatsWindow.anchored(anchor, now(), repo.zone)
        val later = StatsWindow.anchored(anchor, repo.at("2026-11-30T00:00"), repo.zone)
        assertTrue(later.endMillisExclusive > first.endMillisExclusive)
        assertEquals(first.startMillis, later.startMillis)

        assertEquals(5_000 + 1_234 + 2_500, f.statistics(first).totals.expense)
        assertEquals(5_000 + 1_234 + 2_500 + 900, f.statistics(later).totals.expense)
        // The day range grows with it, for the trends.
        assertEquals(LocalDate.of(2026, 11, 29), first.range.endExclusive)
        assertEquals(LocalDate.of(2026, 12, 1), later.range.endExclusive)
    }

    @Test
    fun editingAnchorTransactionDateUpdatesRangeStart() = runBlocking {
        val before = repo.transactions.observeDetails(f.landlord).first()!!.transaction.dateTime
        assertEquals(repo.at("2026-11-07T09:00"), before)
        val atSeventh = f.statistics(StatsWindow.anchored(before, now(), repo.zone))
        assertEquals(5_000 + 1_234 + 2_500, atSeventh.totals.expense)

        // The landlord's payment is moved to the 4th: the range derives from the transaction.
        repo.save(
            repo.draft(
                f.bank, f.rent, 5_000, date = "2026-11-04T09:00", note = "Landlord",
                tagIds = setOf(f.monthly),
            ),
            id = f.landlord,
        )
        val after = repo.transactions.observeDetails(f.landlord).first()!!.transaction.dateTime
        assertEquals(repo.at("2026-11-04T09:00"), after)
        val atFourth = f.statistics(StatsWindow.anchored(after, now(), repo.zone))
        assertEquals(3_000 + 1_500 + 5_000 + 1_234 + 2_500, atFourth.totals.expense)
        assertEquals(LocalDate.of(2026, 11, 4), StatsWindow.anchored(after, now(), repo.zone).range.start)
    }

    @Test
    fun anchorClearsSilentlyWhenTransactionDeleted() = runBlocking {
        assertNotNull(repo.transactions.observeDetails(f.landlord).first())
        repo.transactions.delete(f.landlord)
        // What the view model sees: no transaction any more, so no anchor.
        assertNull(repo.transactions.observeDetails(f.landlord).first())
        // The filter itself keeps the id until the view model forgets it; deciding on it is the
        // screen's job and is checked in StatFilterAnchorUiTest.
        assertEquals(f.landlord, statisticsFilter(dateAnchorTransactionId = f.landlord).dateAnchorTransactionId)
    }
}
