package com.pesobudget.app.data

import com.pesobudget.app.domain.model.FilterDateRange
import androidx.paging.PagingSource
import com.pesobudget.app.data.dao.TransactionQuery
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.HiddenFilter
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.DayOfWeek
import java.time.LocalDate
import kotlin.random.Random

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

    private suspend fun search(text: String) = find(TransactionFilter(searchQuery = text))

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
        assertEquals(listOf(lunch, salary), find(TransactionFilter(amountMin = 123_450)))
        assertEquals(listOf(move, split), find(TransactionFilter(amountMax = 50_000)))
    }

    @Test
    fun dateRanges() = runBlocking {
        suspend fun range(preset: RangePreset, start: String? = null, end: String? = null) = find(
            TransactionFilter(
                dateRange = FilterDateRange.of(
                    RangeSelection(
                        preset, start?.let(LocalDate::parse), end?.let(LocalDate::parse),
                    ),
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
            searchQuery = "food",
            types = setOf(TransactionType.EXPENSE),
            walletIds = setOf(cash),
            categoryIds = setOf(food),
            dateRange = FilterDateRange.of(RangeSelection(RangePreset.THIS_MONTH)),
            amountMin = 1,
            amountMax = 200_000,
        )
        assertEquals(listOf(lunch), find(filter))
        assertEquals(emptyList<Long>(), find(filter.copy(walletIds = setOf(bank))))
        assertEquals(emptyList<Long>(), find(filter.copy(tagIds = setOf(work), searchQuery = "meralco")))
    }

    /**
     * Combines every kind of search and filter, in all 768 ways, over a random ledger, and
     * compares the query with the same rules written in plain Kotlin.
     */
    @Test
    fun everyCombinationOfSearchAndFiltersMatchesAPlainImplementation() = runBlocking {
        val random = Random(7)
        val other = repo.categories.addTag(bills, "monthly").value()
        val categoryNames = mapOf(food to "Food", bills to "Utilities")
        val tagNames = mapOf(work to "officemates", other to "monthly")
        val tagOf = mapOf(food to work, bills to other)
        val walletNames = mapOf(cash to "Cash", bank to "BPI Bank", gcash to "GCash")
        val wallets = walletNames.keys.toList()
        val notes = listOf(null, "groceries", "monthly dues", "cash advance", "load")

        val saved = (1..80).map {
            val day = random.nextInt(1, 29)
            val month = random.nextInt(10, 12)
            val date = "2026-%02d-%02dT%02d:00".format(month, day, random.nextInt(0, 24))
            val amount = random.nextLong(1, 40) * 2_500
            val from = wallets.random(random)
            val note = notes.random(random)
            val draft = if (random.nextInt(4) == 0) {
                val to = wallets.filter { it != from }.random(random)
                repo.transfer(from, to, amount, date = date).copy(note = note)
            } else {
                val parts = if (random.nextBoolean()) {
                    listOf(food, bills)
                } else {
                    listOf(listOf(food, bills).random(random))
                }
                val shares = if (parts.size == 2) listOf(amount - 500, 500L) else listOf(amount)
                repo.draft(from, parts[0], amount, date = date, note = note).copy(
                    splits = parts.mapIndexed { index, category ->
                        val tags = if (random.nextBoolean()) {
                            setOf(tagOf.getValue(category))
                        } else {
                            emptySet()
                        }
                        SplitDraft(category, shares[index], tagIds = tags)
                    },
                )
            }
            // A transfer has no splits to hide. Other splits are hidden one by one, so some
            // transactions are partly hidden.
            val marked = draft.copy(
                splits = draft.splits.map { it.copy(excludedFromStatistics = random.nextInt(3) == 0) },
            )
            repo.save(marked) to marked
        }
        // Start from this test's own rows only.
        listOf(lunch, salary, split, move).forEach { repo.transactions.delete(it).value() }

        val today = LocalDate.parse("2026-11-28")
        var nonEmpty = 0
        val switches = listOf(false, true).flatMap { withQuery ->
            HiddenFilter.entries.map { withQuery to it }
        }
        for (query in listOf("monthly", "cash", "25.00")) {
            for (mask in 0 until 128) {
                fun on(bit: Int) = mask and (1 shl bit) != 0
                for ((withQuery, hidden) in switches) {
                    val filter = TransactionFilter(
                        searchQuery = if (withQuery) query else "",
                        types = if (on(0)) setOf(TransactionType.EXPENSE) else emptySet(),
                        walletIds = if (on(1)) setOf(cash, gcash) else emptySet(),
                        categoryIds = if (on(2)) setOf(bills) else emptySet(),
                        tagIds = if (on(3)) setOf(other, work) else emptySet(),
                        dateRange = FilterDateRange.of(
                            if (on(4)) RangeSelection(RangePreset.THIS_MONTH) else null,
                        ),
                        amountMin = if (on(5)) 20_000 else null,
                        amountMax = if (on(6)) 70_000 else null,
                        hidden = hidden,
                    )
                    val expected = saved.filter { (_, d) ->
                        val amount = d.amount!!
                        val range = filter.dateRange.selection()?.resolve(today, DayOfWeek.SUNDAY)
                        val text = filter.searchQuery
                        val names = listOf(d.walletId, d.toWalletId).map { walletNames[it] }
                        val words = listOfNotNull(d.note) + names.filterNotNull() +
                            d.splits.flatMap { s ->
                                listOfNotNull(categoryNames[s.categoryId]) +
                                    s.tagIds.map { tagNames.getValue(it) }
                            }
                        val amounts = (d.splits.map { it.amount!! } + amount)
                            .map { "%d.%02d".format(it / 100, it % 100) }
                        (filter.types.isEmpty() || d.type in filter.types) &&
                            (filter.walletIds.isEmpty() || d.walletId in filter.walletIds ||
                                d.toWalletId in filter.walletIds) &&
                            (filter.categoryIds.isEmpty() ||
                                d.splits.any { it.categoryId in filter.categoryIds }) &&
                            (filter.tagIds.isEmpty() ||
                                d.splits.any { s -> s.tagIds.any { it in filter.tagIds } }) &&
                            (range == null || (d.dateTime >= range.startMillis(repo.zone) &&
                                d.dateTime < range.endMillisExclusive(repo.zone))) &&
                            (filter.amountMin == null || amount >= filter.amountMin!!) &&
                            (filter.amountMax == null || amount <= filter.amountMax!!) &&
                            when (filter.hidden) {
                                HiddenFilter.ANY -> true
                                HiddenFilter.ONLY_HIDDEN ->
                                    d.splits.any { it.excludedFromStatistics }
                                HiddenFilter.ONLY_SHOWN ->
                                    d.splits.none { it.excludedFromStatistics }
                            } &&
                            (text.isEmpty() || words.any { it.contains(text, ignoreCase = true) } ||
                                (text[0].isDigit() && amounts.any { text in it }))
                    }.sortedWith(
                        compareByDescending<Pair<Long, TransactionDraft>> { it.second.dateTime }
                            .thenByDescending { it.first },
                    ).map { it.first }

                    assertEquals(filter.toString(), expected, find(filter))
                    if (expected.isNotEmpty()) nonEmpty++
                }
            }
        }
        // Guards against a comparison that passes only because nothing ever matches.
        assertTrue("only $nonEmpty combinations matched anything", nonEmpty > 200)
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
