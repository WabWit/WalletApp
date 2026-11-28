package com.pesobudget.app.data

import androidx.paging.PagingSource
import com.pesobudget.app.data.dao.TransactionQuery
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
class TransactionQueryTest {
    private lateinit var repo: TestRepositories
    private var cash = 0L
    private var bank = 0L
    private var gcash = 0L
    private var food = 0L
    private var bills = 0L
    private var work = 0L
    private var lunch = 0L
    private var salary = 0L
    private var split = 0L
    private var move = 0L

    @Before
    fun seed() = runBlocking {
        repo = TestRepositories()
        cash = repo.wallet("Cash", 1_000_000)
        bank = repo.wallet("BPI Bank", 1_000_000)
        gcash = repo.wallet("GCash")
        food = repo.category("Food")
        bills = repo.category("Utilities")
        val pay = repo.category("Salary", CategoryType.INCOME)
        work = repo.categories.addTag(food, "officemates").value()

        lunch = repo.save(
            repo.draft(
                cash, food, 123_450, date = "2026-11-28T12:00",
                note = "Jollibee 100% treat", tagIds = setOf(work),
            ),
        )
        salary = repo.save(
            repo.draft(
                bank, pay, 5_000_000, TransactionType.INCOME,
                date = "2026-11-15T08:00", note = "November pay",
            ),
        )
        split = repo.save(
            repo.draft(cash, food, 30_000, date = "2026-10-31T23:59").copy(
                splits = listOf(
                    SplitDraft(food, 10_000, "rice"),
                    SplitDraft(bills, 20_000, "Meralco"),
                ),
            ),
        )
        move = repo.save(repo.transfer(bank, gcash, 50_000, fee = 1_500, date = "2026-11-23T10:00"))
    }

    @After
    fun close() = repo.db.close()

    private suspend fun find(filter: TransactionFilter): List<Long> {
        val query = TransactionQuery.rows(
            filter, LocalDate.parse("2026-11-28"), repo.zone, DayOfWeek.SUNDAY,
        )
        val result = repo.db.transactionDao().pagingSource(query)
            .load(PagingSource.LoadParams.Refresh(null, 100, false))
        return (result as PagingSource.LoadResult.Page).data.map { it.transaction.id }
    }

    private suspend fun search(text: String) = find(TransactionFilter(query = text))

    @Test
    fun noFilterListsNewestFirst() = runBlocking {
        assertEquals(listOf(lunch, move, salary, split), find(TransactionFilter()))
    }

    @Test
    fun searchesNotesCategoriesTagsAndWallets() = runBlocking {
        assertEquals(listOf(lunch), search("jolli"))
        assertEquals(listOf(split), search("meralco"))
        assertEquals(listOf(split), search("utilit"))
        assertEquals(listOf(lunch, split), search("food"))
        assertEquals(listOf(lunch), search("officemate"))
        assertEquals(listOf(move, salary), search("bpi"))
        assertEquals(listOf(move), search("gcash").filter { it == move })
        assertEquals(emptyList<Long>(), search("nothing here"))
    }

    @Test
    fun searchesAmountsInAnyFormat() = runBlocking {
        assertEquals(listOf(lunch), search("1234.5"))
        assertEquals(listOf(lunch), search("₱1,234.50"))
        assertEquals(listOf(salary), search("50,000.00"))
        // 200.00 appears only inside a split.
        assertEquals(listOf(split), search("200.00"))
    }

    @Test
    fun wildcardCharactersAreLiteral() = runBlocking {
        assertEquals(listOf(lunch), search("100%"))
        assertEquals(listOf(lunch), search("%"))
        assertEquals(emptyList<Long>(), search("_"))
        assertEquals(emptyList<Long>(), search("'; DROP TABLE transactions; --"))
    }

    @Test
    fun eachFilter() = runBlocking {
        assertEquals(
            listOf(move, salary),
            find(TransactionFilter(types = setOf(TransactionType.TRANSFER, TransactionType.INCOME))),
        )
        assertEquals(listOf(move), find(TransactionFilter(walletIds = setOf(gcash))))
        assertEquals(listOf(split), find(TransactionFilter(categoryIds = setOf(bills))))
        assertEquals(listOf(lunch), find(TransactionFilter(tagIds = setOf(work))))
        assertEquals(listOf(lunch, salary), find(TransactionFilter(minAmount = 123_450)))
        assertEquals(listOf(move, split), find(TransactionFilter(maxAmount = 50_000)))
    }

    @Test
    fun dateRanges() = runBlocking {
        suspend fun range(preset: RangePreset, start: String? = null, end: String? = null) = find(
            TransactionFilter(
                range = RangeSelection(
                    preset, start?.let(LocalDate::parse), end?.let(LocalDate::parse),
                ),
            ),
        )
        assertEquals(listOf(lunch), range(RangePreset.TODAY))
        assertEquals(listOf(lunch, move), range(RangePreset.THIS_WEEK))
        assertEquals(listOf(lunch, move, salary), range(RangePreset.THIS_MONTH))
        assertEquals(listOf(split), range(RangePreset.LAST_MONTH))
        assertEquals(listOf(salary, split), range(RangePreset.CUSTOM, "2026-10-31", "2026-11-15"))
    }

    @Test
    fun combinedFiltersMustAllMatch() = runBlocking {
        val filter = TransactionFilter(
            query = "food",
            types = setOf(TransactionType.EXPENSE),
            walletIds = setOf(cash),
            categoryIds = setOf(food),
            range = RangeSelection(RangePreset.THIS_MONTH),
            minAmount = 1,
            maxAmount = 200_000,
        )
        assertEquals(listOf(lunch), find(filter))
        assertEquals(emptyList<Long>(), find(filter.copy(walletIds = setOf(bank))))
        assertEquals(emptyList<Long>(), find(filter.copy(tagIds = setOf(work), query = "meralco")))
    }

    @Test
    fun dailyNetCoversTheFilteredSet() = runBlocking {
        val today = repo.time.today()
        val net = repo.transactions
            .observeDailyNet(TransactionFilter(), today, DayOfWeek.SUNDAY).first()
        assertEquals(-123_450L, net[LocalDate.parse("2026-11-28")])
        assertEquals(0L, net[LocalDate.parse("2026-11-23")])
        assertEquals(5_000_000L, net[LocalDate.parse("2026-11-15")])
        assertEquals(-30_000L, net[LocalDate.parse("2026-10-31")])
    }
}
