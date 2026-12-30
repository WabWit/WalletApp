package com.pesobudget.app.data

import com.pesobudget.app.data.repository.TagBreakdown
import com.pesobudget.app.data.repository.TagLine
import com.pesobudget.app.data.dao.TagTotal
import com.pesobudget.app.data.dao.UntaggedTotal
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.model.statisticsFilter
import com.pesobudget.app.domain.period.DateRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate

/** The by-tag figures behind the Filtered total card: only with a category filter on. */
@RunWith(RobolectricTestRunner::class)
class TagBreakdownTest {
    private lateinit var repo: TestRepositories
    private lateinit var stats: StatsRepository
    private lateinit var f: Seed

    private val november = DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1))
    private val october = DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1))

    /**
     * November: Food 3,000 [lunch] (cash), Food 1,000 [lunch, snack] (cash), Food 2,000 untagged
     * (bank), Food 500 [snack, secret] hidden from statistics, Fun 4,000 [movie] (cash), Fun 700
     * untagged (bank), Misc 300 untagged. October: Food 9,999 [lunch].
     */
    private class Seed(
        val cash: Long, val bank: Long, val food: Long, val fun_: Long, val misc: Long,
        val lunch: Long, val snack: Long, val secret: Long, val movie: Long,
    )

    @Before
    fun open(): Unit = runBlocking {
        repo = TestRepositories()
        stats = StatsRepository(repo.db)
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 100_000, WalletType.BANK)
        val food = repo.category("Food")
        val fun_ = repo.category("Fun")
        val misc = repo.category("Misc")
        val lunch = repo.categories.addTag(food, "lunch").value()
        val snack = repo.categories.addTag(food, "snack").value()
        val secret = repo.categories.addTag(food, "secret").value()
        val movie = repo.categories.addTag(fun_, "movie").value()
        f = Seed(cash, bank, food, fun_, misc, lunch, snack, secret, movie)
        repo.save(repo.draft(cash, food, 3_000, date = "2026-11-05T09:00", note = "Sandwich", tagIds = setOf(lunch)))
        repo.save(repo.draft(cash, food, 1_000, date = "2026-11-06T09:00", tagIds = setOf(lunch, snack)))
        repo.save(repo.draft(bank, food, 2_000, date = "2026-11-07T09:00"))
        repo.save(repo.draft(cash, food, 500, date = "2026-11-08T09:00", tagIds = setOf(snack, secret), hidden = true))
        repo.save(repo.draft(cash, fun_, 4_000, date = "2026-11-09T09:00", tagIds = setOf(movie)))
        repo.save(repo.draft(bank, fun_, 700, date = "2026-11-10T09:00"))
        repo.save(repo.draft(bank, misc, 300, date = "2026-11-11T09:00"))
        repo.save(repo.draft(cash, food, 9_999, date = "2026-10-05T09:00", tagIds = setOf(lunch)))
    }

    @After
    fun close() = repo.db.close()

    private suspend fun lines(filter: TransactionFilter): List<Pair<String, Long>>? =
        stats.observe(november, repo.zone, filter, october).first().tagBreakdown
            ?.lines?.map { it.name to it.total }

    @Test
    fun sumsPerTagAndIncludesUntagged() = runBlocking {
        val result = lines(statisticsFilter(categoryIds = setOf(f.food)))!!

        // A split with two tags counts for both; the untagged one has its own line.
        assertEquals(
            setOf("lunch" to 4_000L, "snack" to 1_000L, "Untagged" to 2_000L),
            result.toSet(),
        )
        assertEquals(3, result.size)
    }

    @Test
    fun hidesWhenNoCategoryFilter() = runBlocking {
        assertNull(lines(statisticsFilter()))
        // A tag filter alone does not turn it on, and neither does a wallet or search.
        assertNull(lines(statisticsFilter(tagIds = setOf(f.lunch))))
        assertNull(lines(statisticsFilter(walletId = f.cash, searchQuery = "lunch")))
    }

    @Test
    fun sortsByAmountDescending() = runBlocking {
        val result = lines(statisticsFilter(categoryIds = setOf(f.food)))!!
        assertEquals(listOf("lunch", "Untagged", "snack"), result.map { it.first })
        assertEquals(result.map { it.second }.sortedDescending(), result.map { it.second })
    }

    @Test
    fun equalAmountsSortByNameWithUntaggedLast() {
        val breakdown = TagBreakdown.of(
            listOf(TagTotal(2, "beta", 500), TagTotal(1, "Alpha", 500), TagTotal(3, "gamma", 900)),
            UntaggedTotal(2, 500),
        )
        assertEquals(
            listOf("gamma", "Alpha", "beta", "Untagged"),
            breakdown.lines.map { it.name },
        )
        assertEquals(TagLine(null, "Untagged", 500), breakdown.lines.last())
        assertTrue(breakdown.hasTags)
    }

    @Test
    fun excludesHiddenSplits() = runBlocking {
        val result = lines(statisticsFilter(categoryIds = setOf(f.food)))!!
        // The hidden 500 is in neither snack's line (1,000, not 1,500) nor a line of its own.
        assertEquals(1_000L, result.first { it.first == "snack" }.second)
        assertFalse(result.any { it.first == "secret" })
        // It is not counted as untagged or anywhere else either.
        assertEquals(2_000L, result.first { it.first == "Untagged" }.second)
    }

    @Test
    fun multipleCategoriesAggregateTagsTogether() = runBlocking {
        val result = lines(statisticsFilter(categoryIds = setOf(f.food, f.fun_)))!!

        assertEquals(
            listOf("lunch" to 4_000L, "movie" to 4_000L, "Untagged" to 2_700L, "snack" to 1_000L),
            result,
        )
    }

    @Test
    fun respectsAllOtherFilters() = runBlocking {
        val food = setOf(f.food)
        // Amount range: each split's own amount, so the 1,000 and 500 splits fall out.
        assertEquals(
            listOf("lunch" to 3_000L, "Untagged" to 2_000L),
            lines(statisticsFilter(categoryIds = food, amountMin = 1_500)),
        )
        // Wallet: Bank only has the untagged split.
        assertEquals(
            listOf("Untagged" to 2_000L),
            lines(statisticsFilter(categoryIds = food, walletId = f.bank)),
        )
        // Search: the text is matched against tag names too, and the untagged split has none.
        assertEquals(
            listOf("lunch" to 4_000L, "snack" to 1_000L),
            lines(statisticsFilter(categoryIds = food, searchQuery = "lunch")),
        )
        // Date range: October's 9,999 is never in November's window.
        assertEquals(
            4_000L,
            lines(statisticsFilter(categoryIds = food))!!.first { it.first == "lunch" }.second,
        )
    }

    @Test
    fun noTagsShowsMutedMessage() = runBlocking {
        val breakdown = stats.observe(november, repo.zone, statisticsFilter(categoryIds = setOf(f.misc)), october)
            .first().tagBreakdown
        assertNotNull(breakdown)
        // Nothing in Misc has a tag: only the untagged line, and the card says there are no tags.
        assertFalse(breakdown!!.hasTags)
        assertEquals(listOf("Untagged" to 300L), breakdown.lines.map { it.name to it.total })

        // A category with nothing in the period has no lines at all.
        val empty = repo.category("Empty")
        val none = stats.observe(november, repo.zone, statisticsFilter(categoryIds = setOf(empty)), october)
            .first().tagBreakdown
        assertNotNull(none)
        assertFalse(none!!.hasTags)
        assertTrue(none.lines.isEmpty())
    }
}
