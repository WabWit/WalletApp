package com.pesobudget.app.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.data.dao.ExpandedQuery
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.data.repository.PreferencesRepository
import com.pesobudget.app.data.repository.Today
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.HiddenFilter
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate

/**
 * The SQL behind History with splits shown separately: every filter and the search apply to one
 * split at a time, and a transfer is one row.
 */
@RunWith(RobolectricTestRunner::class)
class HistoryExpandedQueryTest {
    private lateinit var repo: TestRepositories

    private val today = LocalDate.of(2026, 11, 28)
    private val monday = DayOfWeek.MONDAY

    private var cash = 0L
    private var bank = 0L
    private var rent = 0L
    private var food = 0L
    private var fun_ = 0L
    private var salary = 0L
    private var bulk = 0L

    // A month's bills in three splits, one lunch, a pay day and a transfer.
    private var month = 0L
    private var rentSplit = 0L
    private var foodSplit = 0L
    private var funSplit = 0L
    private var lunch = 0L
    private var lunchSplit = 0L
    private var pay = 0L
    private var paySplit = 0L
    private var move = 0L

    @Before
    fun open() = runBlocking {
        repo = TestRepositories()
        cash = repo.wallet("Cash", 1_000_000)
        bank = repo.wallet("Bank", 1_000_000, WalletType.BANK)
        rent = repo.category("Rent")
        food = repo.category("Food")
        fun_ = repo.category("Fun")
        salary = repo.category("Salary", CategoryType.INCOME)
        bulk = repo.categories.addTag(food, "bulk").value()

        month = repo.save(
            TransactionDraft(
                type = TransactionType.EXPENSE,
                dateTime = repo.at("2026-11-10T09:00"),
                walletId = cash,
                amount = 55_000,
                note = "Month",
                splits = listOf(
                    SplitDraft(rent, 40_000),
                    SplitDraft(food, 10_000, note = "receipts", tagIds = setOf(bulk), walletId = bank),
                    SplitDraft(fun_, 5_000, excludedFromStatistics = true),
                ),
            ),
        )
        lunch = repo.save(repo.draft(cash, food, 2_000, note = "Lunch", date = "2026-11-10T12:00"))
        pay = repo.save(
            repo.draft(bank, salary, 100_000, TransactionType.INCOME, "2026-11-10T15:00"),
        )
        move = repo.save(repo.transfer(cash, bank, 3_000, date = "2026-11-11T09:00"))
        repo.transactions.get(month)!!.orderedSplits().map { it.split.id }.let {
            rentSplit = it[0]
            foodSplit = it[1]
            funSplit = it[2]
        }
        lunchSplit = repo.transactions.get(lunch)!!.splits.single().split.id
        paySplit = repo.transactions.get(pay)!!.splits.single().split.id
    }

    @After
    fun close() = repo.db.close()

    /** The rows History would list for the filter: transaction and split, newest first. */
    private suspend fun rows(filter: TransactionFilter): List<Pair<Long, Long?>> {
        val dao = repo.db.transactionDao()
        val transactionIds = mutableListOf<Long>()
        repo.db.openHelper.readableDatabase
            .query(ExpandedQuery.rows(filter, today, repo.zone, monday)).use { cursor ->
                val column = cursor.getColumnIndexOrThrow("id")
                while (cursor.moveToNext()) transactionIds += cursor.getLong(column)
            }
        return transactionIds.flatMap { id ->
            if (repo.transactions.get(id)!!.transaction.type == TransactionType.TRANSFER) {
                listOf(id to null)
            } else {
                dao.matchingSplitIds(
                    ExpandedQuery.matchingSplitIds(filter, id, today, repo.zone, monday),
                ).map { id to it }
            }
        }
    }

    private suspend fun splitsOf(filter: TransactionFilter): Set<Long?> =
        rows(filter).map { it.second }.toSet()

    @Test
    fun noFilterListsEverySplitOnceAndTheTransferAsOneRow() = runBlocking {
        val all = rows(TransactionFilter())
        // Newest first: the transfer, then the day's pay, lunch and the month's three splits.
        assertEquals(
            listOf(
                move to null,
                pay to paySplit,
                lunch to lunchSplit,
                month to rentSplit,
                month to foodSplit,
                month to funSplit,
            ),
            all,
        )
    }

    @Test
    fun dayHeaderNetCountsEachSplitOnce() = runBlocking {
        val time = Today(today, repo.zone)
        val expanded = repo.transactions
            .observeExpandedDailyNet(TransactionFilter(), time, monday).first()
        val grouped = repo.transactions.observeDailyNet(TransactionFilter(), time, monday).first()
        // 1,000.00 earned less 550.00 and 20.00 spent; the 550.00 is not counted per split and
        // again as a whole. The transfer's day is there, at zero.
        assertEquals(
            mapOf(LocalDate.of(2026, 11, 10) to 43_000L, LocalDate.of(2026, 11, 11) to 0L),
            expanded,
        )
        assertEquals(grouped, expanded)

        // With a filter the net is of the rows that remain: the rent split alone.
        val rentOnly = repo.transactions.observeExpandedDailyNet(
            TransactionFilter(categoryIds = setOf(rent)), time, monday,
        ).first()
        assertEquals(mapOf(LocalDate.of(2026, 11, 10) to -40_000L), rentOnly)
        // The Grouped list would have counted the whole 550.00 for the same filter.
        val groupedRent = repo.transactions.observeDailyNet(
            TransactionFilter(categoryIds = setOf(rent)), time, monday,
        ).first()
        assertEquals(mapOf(LocalDate.of(2026, 11, 10) to -55_000L), groupedRent)
    }

    @Test
    fun categoryFilterShowsOnlyMatchingSplits() = runBlocking {
        assertEquals(listOf(month to rentSplit), rows(TransactionFilter(categoryIds = setOf(rent))))
        assertEquals(
            listOf(lunch to lunchSplit, month to foodSplit),
            rows(TransactionFilter(categoryIds = setOf(food))),
        )
        assertEquals(
            setOf(rentSplit, funSplit),
            splitsOf(TransactionFilter(categoryIds = setOf(rent, fun_))),
        )
        // A transfer has no category, and a tag belongs to a split.
        assertFalse(rows(TransactionFilter(categoryIds = setOf(food))).any { it.first == move })
        assertEquals(listOf(month to foodSplit), rows(TransactionFilter(tagIds = setOf(bulk))))
    }

    @Test
    fun walletFilterAppliesPerSplit() = runBlocking {
        // The month was paid from Cash, except for the food, which the Bank paid.
        assertEquals(
            setOf(rentSplit, funSplit, lunchSplit, null),
            splitsOf(TransactionFilter(walletIds = setOf(cash))),
        )
        assertEquals(
            listOf(move to null, pay to paySplit, month to foodSplit),
            rows(TransactionFilter(walletIds = setOf(bank))),
        )
    }

    @Test
    fun hiddenFilterIsPerSplitInExpanded() = runBlocking {
        assertEquals(
            listOf(month to funSplit),
            rows(TransactionFilter(hidden = HiddenFilter.ONLY_HIDDEN)),
        )
        // The other two splits of the same transaction are shown ones.
        assertEquals(
            setOf(rentSplit, foodSplit, lunchSplit, paySplit, null),
            splitsOf(TransactionFilter(hidden = HiddenFilter.ONLY_SHOWN)),
        )
    }

    @Test
    fun searchMatchesEachFieldOfTheSplitAndTheParentNote() = runBlocking {
        fun search(text: String) = TransactionFilter(searchQuery = text)
        // The split's category, its tag, its note, its wallet and its amount.
        assertEquals(listOf(month to rentSplit), rows(search("Rent")))
        assertEquals(listOf(month to foodSplit), rows(search("bulk")))
        assertEquals(listOf(month to foodSplit), rows(search("receipts")))
        assertEquals(
            listOf(move to null, pay to paySplit, month to foodSplit),
            rows(search("Bank")),
        )
        assertEquals(listOf(month to rentSplit), rows(search("400.00")))
        // The note of the transaction belongs to every split of it.
        assertEquals(
            listOf(month to rentSplit, month to foodSplit, month to funSplit),
            rows(search("Month")),
        )
    }

    @Test
    fun amountRangeAppliesToTheSplitNotTheTransaction() = runBlocking {
        val expenses = setOf(TransactionType.EXPENSE)
        // The month is 550.00 in all, but only its rent split is 300.00 or more.
        assertEquals(
            listOf(month to rentSplit),
            rows(TransactionFilter(types = expenses, amountMin = 30_000)),
        )
        assertEquals(
            listOf(lunch to lunchSplit, month to foodSplit, month to funSplit),
            rows(TransactionFilter(types = expenses, amountMax = 10_000)),
        )
    }

    @Test
    fun toggleIsPersistedAcrossRestart() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val file = File(context.cacheDir, "history-expanded.preferences_pb")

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

        assertFalse(session { it.historyExpanded.first() })
        session { it.setHistoryExpanded(true) }
        assertTrue(file.exists())
        assertTrue(session { it.historyExpanded.first() })
        session { it.setHistoryExpanded(false) }
        assertFalse(session { it.historyExpanded.first() })
    }
}
