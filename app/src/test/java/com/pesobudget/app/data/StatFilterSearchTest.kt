package com.pesobudget.app.data

import com.pesobudget.app.domain.model.STATS_DEFAULT_RANGE
import com.pesobudget.app.data.dao.ExpandedQuery
import com.pesobudget.app.domain.model.statisticsFilter
import com.pesobudget.app.domain.model.StatsTypeFilter
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.usecase.StatsMath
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
import java.time.DayOfWeek

/** The Statistics search, which has to find what History's search finds. */
@RunWith(RobolectricTestRunner::class)
class StatFilterSearchTest {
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

    private fun search(text: String) = statisticsFilter(searchQuery = text)

    @Test
    fun searchAppliesToAllAggregations() = runBlocking {
        // "food" is the name of a category: the sandwich and the coffee beans, and last month's pizza.
        val result = f.statistics(search("food"))

        assertEquals(0, result.totals.income)
        assertEquals(4_500, result.totals.expense)
        assertEquals(-4_500, result.totals.net)
        assertEquals(null, StatsMath.savingsRate(result.totals.income, result.totals.expense))
        assertEquals(emptyList<Any>(), result.incomeCategories)
        assertEquals(listOf("Food" to 4_500L), result.categories.map { it.name to it.total })
        assertEquals(0, result.incomeTrend.points.sumOf { it.total })
        assertEquals(4_500, result.trend.points.sumOf { it.total })
        with(f) { assertEquals(mapOf(day(5) to -3_000L, day(6) to -1_500L), result.nets()) }
        assertEquals(2, result.expenseSummary.count)
        assertEquals(0, result.incomeSummary.count)
        // Both stretches follow the search: October has the pizza and no income.
        assertEquals(2_000, result.previousTotals.expense)
        assertEquals(0, result.previousTotals.income)

        // And one that finds income.
        val pay = f.statistics(search("payday"))
        assertEquals(10_000, pay.totals.income)
        assertEquals(0, pay.totals.expense)
        assertEquals(100, StatsMath.savingsRate(pay.totals.income, pay.totals.expense))
        assertEquals(listOf("Salary" to 10_000L), pay.incomeCategories.map { it.name to it.total })
        assertEquals(10_000, pay.incomeTrend.points.sumOf { it.total })
        assertEquals(8_000, pay.previousTotals.income)
    }

    /** Which splits History's search lists for [text]: its Expanded rows, one for each split. */
    private suspend fun history(text: String): Pair<Long, Long> {
        val query = ExpandedQuery.amounts(
            TransactionFilter(searchQuery = text), f.november.start, repo.zone, DayOfWeek.MONDAY,
        )
        val start = f.november.startMillis(repo.zone)
        val end = f.november.endMillisExclusive(repo.zone)
        val rows = repo.db.transactionDao().observeAmounts(query).first()
            .filter { it.dateTime in start until end }
        fun sum(type: TransactionType) = rows.filter { it.type == type }.sumOf { it.amount }
        return sum(TransactionType.INCOME) to sum(TransactionType.EXPENSE)
    }

    @Test
    fun searchMatchesSameFieldsAsHistorySearch() = runBlocking {
        // One for every field History reads, and some that find nothing or need escaping.
        val queries = listOf(
            "sandwich", // transaction note
            "coffee", // split note
            "food", // category name
            "lunch", // tag name
            "bank", // wallet name
            "movie night", // note with a space
            "12.34", // amount as text
            "₱12.34", // with the peso sign
            "1,500", // with a thousands comma
            "15", // part of an amount, 15.00
            "25.00", // another
            "payday",
            "FOOD",
            "  rent  ", // spaces around
            "monthly",
            "nothing matches this",
            "%", // LIKE characters are text
            "_",
            "o_d",
        )
        for (text in queries) {
            val mine = f.statistics(search(text))
            val (income, expense) = history(text)
            assertEquals("income for '$text'", income, mine.totals.income)
            assertEquals("expense for '$text'", expense, mine.totals.expense)
        }
        // The fields that matter really did match something.
        assertEquals(3_000, f.statistics(search("lunch")).totals.expense)
        assertEquals(1_500, f.statistics(search("coffee")).totals.expense)
        assertEquals(6_500, f.statistics(search("bank")).totals.expense)
        assertEquals(1_234, f.statistics(search("₱12.34")).totals.expense)
    }

    @Test
    fun searchIsCaseInsensitiveForEnglish() = runBlocking {
        val lower = f.statistics(search("sandwich")).totals
        assertEquals(3_000, lower.expense)
        for (text in listOf("SANDWICH", "Sandwich", "sAnDwIcH")) {
            assertEquals(lower, f.statistics(search(text)).totals)
        }
        assertEquals(f.statistics(search("food")).totals, f.statistics(search("FOOD")).totals)
        assertEquals(f.statistics(search("lunch")).totals, f.statistics(search("LUNCH")).totals)
        assertEquals(f.statistics(search("bank")).totals, f.statistics(search("BANK")).totals)
    }

    @Test
    fun emptySearchIsInactive() = runBlocking {
        assertFalse(search("").isActiveBesidesPeriod)
        assertFalse(search("   ").isActiveBesidesPeriod)
        assertTrue(search("a").isActiveBesidesPeriod)
        val everything = f.statistics()
        assertEquals(everything.totals, f.statistics(search("")).totals)
        assertEquals(everything.totals, f.statistics(search("  ")).totals)
        // Nothing is left out when nothing is searched for.
        assertEquals(0, f.statistics(search("")).excluded.count)
        // A blank search is not kept in the saved text either.
        assertEquals("", TransactionFilter.decode(search("  ").encode(STATS_DEFAULT_RANGE), STATS_DEFAULT_RANGE).searchQuery)
    }

    @Test
    fun searchCombinesWithExistingFilters() = runBlocking {
        // "food" finds the sandwich (cash) and the coffee beans (bank).
        assertEquals(1_500, f.statistics(search("food").withWallet(f.bank)).totals.expense)
        assertEquals(3_000, f.statistics(search("food").copy(tagIds = setOf(f.lunch))).totals.expense)
        assertEquals(
            0,
            f.statistics(search("food").withWallet(f.bank).copy(tagIds = setOf(f.lunch))).totals.expense,
        )
        assertEquals(
            4_500,
            f.statistics(search("food").copy(categoryIds = setOf(f.food))).totals.expense,
        )
        assertEquals(
            0,
            f.statistics(search("food").copy(categoryIds = setOf(f.rent))).totals.expense,
        )
        assertEquals(
            0,
            f.statistics(search("food").withType(StatsTypeFilter.INCOME_ONLY)).totals.expense,
        )
        // With an amount range: only the sandwich has 3,000 or more among the food.
        assertEquals(
            3_000,
            f.statistics(search("food").copy(amountMin = 2_000)).totals.expense,
        )
        // Searching for income with the expense type gives nothing.
        val none = f.statistics(search("payday").withType(StatsTypeFilter.EXPENSE_ONLY))
        assertEquals(0, none.totals.income + none.totals.expense)
    }
}
