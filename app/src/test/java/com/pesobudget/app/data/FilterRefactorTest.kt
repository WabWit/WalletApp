package com.pesobudget.app.data

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.pesobudget.app.data.dao.ExpandedQuery
import com.pesobudget.app.data.dao.TransactionQuery
import com.pesobudget.app.data.dao.buildFilterQuery
import com.pesobudget.app.data.repository.PreferencesRepository
import com.pesobudget.app.domain.model.EffectiveRange
import com.pesobudget.app.domain.model.FilterDateRange
import com.pesobudget.app.domain.model.HiddenFilter
import com.pesobudget.app.domain.model.STATS_DEFAULT_RANGE
import com.pesobudget.app.domain.model.StatsTypeFilter
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.statisticsFilter
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import com.pesobudget.app.ui.screens.history.FilterForm
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * History and Statistics share one filter model, one query builder and separate saved copies.
 * The test names are the spec's `filterRefactor:` list.
 */
@RunWith(RobolectricTestRunner::class)
class FilterRefactorTest {
    @get:Rule
    val folder = TemporaryFolder()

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

    private val zone = ZoneId.of("Asia/Manila")

    private fun millis(text: String) = LocalDateTime.parse(text).atZone(zone).toInstant().toEpochMilli()

    private val now get() = millis("2026-11-28T12:00")

    /** Each call is a fresh store over the same file, closed again afterwards: an app restart. */
    private fun <T> session(file: File, use: suspend (PreferencesRepository) -> T): T = runBlocking {
        val job = Job()
        val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
        try {
            use(PreferencesRepository(store))
        } finally {
            job.cancelAndJoin()
        }
    }

    private val everythingHistory = TransactionFilter(
        searchQuery = "rice",
        types = setOf(TransactionType.EXPENSE, TransactionType.TRANSFER),
        walletIds = setOf(2, 3),
        categoryIds = setOf(4),
        tagIds = setOf(5, 6),
        amountMin = 100,
        amountMax = 90_000,
        dateRange = FilterDateRange.Preset(RangePreset.THIS_WEEK),
        hidden = HiddenFilter.ONLY_SHOWN,
    )

    private val everythingStats = statisticsFilter(
        walletId = 5, categoryIds = setOf(1), tagIds = setOf(2), type = StatsTypeFilter.EXPENSE_ONLY,
        searchQuery = "a; b=c %", amountMin = 100, amountMax = 900, dateAnchorTransactionId = 8,
    ).withRange(FilterDateRange.Custom(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 15)))

    @Test
    fun historyAndStatisticsHaveIndependentFilterState() {
        val file = folder.newFile("both.preferences_pb").also { it.delete() }

        session(file) { prefs ->
            prefs.setHistoryFilter(everythingHistory)
            // Narrowing History leaves Statistics alone.
            assertEquals(statisticsFilter(), prefs.statsFilter.first())

            prefs.setStatsFilter(everythingStats)
            // And the other way round.
            assertEquals(everythingHistory, prefs.historyFilter.first())
        }

        // Restarted, each has its own back.
        session(file) { prefs ->
            assertEquals(everythingHistory, prefs.historyFilter.first())
            assertEquals(everythingStats, prefs.statsFilter.first())
            // Clearing one does not clear the other.
            prefs.setHistoryFilter(TransactionFilter())
        }
        session(file) { prefs ->
            assertEquals(TransactionFilter(), prefs.historyFilter.first())
            assertEquals(everythingStats, prefs.statsFilter.first())
        }
    }

    private suspend fun historyRows(filter: TransactionFilter) = run {
        val query = ExpandedQuery.amounts(filter, f.november.start, repo.zone, DayOfWeek.MONDAY)
        val start = f.november.startMillis(repo.zone)
        val end = f.november.endMillisExclusive(repo.zone)
        repo.db.transactionDao().observeAmounts(query).first().filter { it.dateTime in start until end }
    }

    @Test
    fun sameFilterProducesSameResultsInBothTabs() = runBlocking {
        val filters = listOf(
            TransactionFilter(walletIds = setOf(f.bank), categoryIds = setOf(f.food)),
            TransactionFilter(walletIds = setOf(f.cash)),
            TransactionFilter(walletIds = setOf(f.cash, f.bank)),
            TransactionFilter(categoryIds = setOf(f.food, f.rent)),
            TransactionFilter(tagIds = setOf(f.lunch)),
            TransactionFilter(amountMin = 2_000),
            TransactionFilter(amountMax = 3_000),
            TransactionFilter(searchQuery = "food"),
            TransactionFilter(types = setOf(TransactionType.EXPENSE), walletIds = setOf(f.cash)),
            TransactionFilter(walletIds = setOf(f.cash), categoryIds = setOf(f.fun_), amountMin = 2_000),
        )
        for (filter in filters) {
            val rows = historyRows(filter)
            val stats = f.statistics(filter)
            val context = filter.toString()
            assertEquals(context, rows.size, stats.incomeSummary.count + stats.expenseSummary.count)
            assertEquals(
                context,
                rows.filter { it.type == TransactionType.INCOME }.sumOf { it.amount },
                stats.totals.income,
            )
            assertEquals(
                context,
                rows.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amount },
                stats.totals.expense,
            )
        }

        // The one the spec names: wallet and category, one split, 1,500 (the coffee beans).
        val both = TransactionFilter(walletIds = setOf(f.bank), categoryIds = setOf(f.food))
        assertEquals(1, historyRows(both).size)
        assertEquals(1, f.statistics(both).expenseSummary.count)
        // Grouped History lists the same one transaction.
        val grouped = repo.db.transactionDao().listRows(
            TransactionQuery.rows(both, f.november.start, repo.zone, DayOfWeek.MONDAY),
        ).filter { it.transaction.dateTime in f.november.startMillis(repo.zone) until f.november.endMillisExclusive(repo.zone) }
        assertEquals(listOf(f.coffee), grouped.map { it.transaction.id })
    }

    @Test
    fun existingHistoryFiltersMigrateToSharedModel() {
        // History kept its filter on screen only, so there is no older stored value: nothing
        // stored reads as no filter. What was on screen is the form, and it turns into the model.
        val file = folder.newFile("history-old.preferences_pb").also { it.delete() }
        session(file) { prefs -> assertEquals(TransactionFilter(), prefs.historyFilter.first()) }

        val form = FilterForm(
            query = " rice ",
            types = listOf(TransactionType.EXPENSE),
            walletIds = listOf(4),
            categoryIds = listOf(1),
            tagIds = listOf(10),
            preset = RangePreset.CUSTOM,
            customStart = LocalDate.of(2026, 11, 1).toEpochDay(),
            customEnd = LocalDate.of(2026, 11, 20).toEpochDay(),
            minAmount = "1",
            maxAmount = "2.50",
            hidden = HiddenFilter.ONLY_HIDDEN,
        )
        val expected = TransactionFilter(
            searchQuery = "rice",
            types = setOf(TransactionType.EXPENSE),
            walletIds = setOf(4),
            categoryIds = setOf(1),
            tagIds = setOf(10),
            amountMin = 100,
            amountMax = 250,
            dateRange = FilterDateRange.Custom(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 20)),
            hidden = HiddenFilter.ONLY_HIDDEN,
        )
        assertEquals(expected, form.toFilter())
        // Saved, restarted and shown again, it is the same form on screen.
        session(file) { it.setHistoryFilter(form.toFilter()) }
        val back = session(file) { it.historyFilter.first() }
        assertEquals(expected, back)
        assertEquals(form.copy(query = "rice", minAmount = "1.00", maxAmount = "2.50"), FilterForm.of(back))
        assertEquals(expected, FilterForm.of(back).toFilter())

        // Any time, the default, stays any time.
        assertEquals(TransactionFilter(), FilterForm().toFilter())
        assertEquals(FilterForm(), FilterForm.of(TransactionFilter()))
    }

    @Test
    fun existingStatisticsFiltersMigrateToSharedModel() {
        val file = folder.newFile("stats-old.preferences_pb").also { it.delete() }
        val filterKey = stringPreferencesKey("stats_filter")
        val rangeKey = stringPreferencesKey("stats_range")

        // What the app saved before: the filter line without a period, and the period apart.
        runBlocking {
            val job = Job()
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
            store.edit {
                it[filterKey] = "w=3;c=1,2;t=4;type=INCOME_ONLY;q=lunch;min=100;max=900;a=7"
                it[rangeKey] = "THIS_WEEK"
            }
            job.cancelAndJoin()
        }

        session(file) { prefs ->
            val expected = statisticsFilter(
                walletId = 3, categoryIds = setOf(1, 2), tagIds = setOf(4),
                type = StatsTypeFilter.INCOME_ONLY, searchQuery = "lunch",
                amountMin = 100, amountMax = 900, dateAnchorTransactionId = 7,
            ).withRange(FilterDateRange.Preset(RangePreset.THIS_WEEK))
            assertEquals(expected, prefs.statsFilter.first())
            assertEquals(RangeSelection(RangePreset.THIS_WEEK), prefs.statsRange.first())

            // Changing the period keeps the filter and the anchor, and moves everything to the new form.
            prefs.setStatsRange(RangeSelection(RangePreset.LAST_MONTH))
            assertEquals(
                expected.withRange(FilterDateRange.Preset(RangePreset.LAST_MONTH)),
                prefs.statsFilter.first(),
            )
        }
        session(file) { prefs ->
            assertEquals(RangeSelection(RangePreset.LAST_MONTH), prefs.statsRange.first())
            assertEquals(7L, prefs.statsFilter.first().dateAnchorTransactionId)
        }
        runBlocking {
            val job = Job()
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { file }
            assertNull(store.data.first()[rangeKey])
            job.cancelAndJoin()
        }

        // A filter line without a stored period gets This month.
        val plain = folder.newFile("stats-old-plain.preferences_pb").also { it.delete() }
        runBlocking {
            val job = Job()
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + job)) { plain }
            store.edit { it[filterKey] = "w=5;type=EXPENSE_ONLY" }
            job.cancelAndJoin()
        }
        session(plain) { prefs ->
            assertEquals(
                statisticsFilter(walletId = 5, type = StatsTypeFilter.EXPENSE_ONLY),
                prefs.statsFilter.first(),
            )
            assertEquals(RangeSelection.DEFAULT, prefs.statsRange.first())
        }
    }

    @Test
    fun isActiveIsFalseForDefaultFilter() {
        assertFalse(TransactionFilter().isActive)
        assertFalse(TransactionFilter(searchQuery = "   ").isActive)
        assertFalse(statisticsFilter().isActiveAgainst(STATS_DEFAULT_RANGE))
        assertFalse(statisticsFilter().isActiveBesidesPeriod)
    }

    @Test
    fun isActiveIsTrueForEachFieldThatCanActivateIt() {
        val each = listOf(
            TransactionFilter(searchQuery = "a"),
            TransactionFilter(types = setOf(TransactionType.INCOME)),
            TransactionFilter(walletIds = setOf(1)),
            TransactionFilter(categoryIds = setOf(1)),
            TransactionFilter(tagIds = setOf(1)),
            TransactionFilter(amountMin = 0),
            TransactionFilter(amountMax = 0),
            TransactionFilter(dateRange = FilterDateRange.Preset(RangePreset.TODAY)),
            TransactionFilter(dateRange = FilterDateRange.Custom(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 1, 2))),
            TransactionFilter(dateRange = FilterDateRange.Anchor(1)),
            TransactionFilter(hidden = HiddenFilter.ONLY_HIDDEN),
        )
        for (filter in each) assertTrue(filter.toString(), filter.isActive)

        // Statistics' own default period does not count, any other does, and an anchor always does.
        assertTrue(statisticsFilter().withRange(FilterDateRange.Preset(RangePreset.THIS_YEAR)).isActiveAgainst(STATS_DEFAULT_RANGE))
        assertTrue(statisticsFilter(dateAnchorTransactionId = 3).isActiveBesidesPeriod)
        assertFalse(
            statisticsFilter().withRange(FilterDateRange.Preset(RangePreset.THIS_YEAR)).isActiveBesidesPeriod,
        )
    }

    @Test
    fun effectiveRangeResolvesPresetToStartEnd() {
        val filter = TransactionFilter(dateRange = FilterDateRange.Preset(RangePreset.THIS_MONTH))
        assertEquals(
            EffectiveRange(millis("2026-11-01T00:00"), millis("2026-12-01T00:00")),
            filter.effectiveRange(now, zone, DayOfWeek.MONDAY) { null },
        )
        // Any time has no bounds.
        assertNull(TransactionFilter().effectiveRange(now, zone, DayOfWeek.MONDAY) { null })
    }

    @Test
    fun effectiveRangeResolvesCustomToStartEnd() {
        val filter = TransactionFilter(
            dateRange = FilterDateRange.Custom(LocalDate.of(2026, 11, 3), LocalDate.of(2026, 11, 5)),
        )
        assertEquals(
            EffectiveRange(millis("2026-11-03T00:00"), millis("2026-11-06T00:00")),
            filter.effectiveRange(now, zone, DayOfWeek.MONDAY) { null },
        )
    }

    @Test
    fun effectiveRangeResolvesAnchorToStartAndNow() {
        val anchorAt = millis("2026-11-10T09:30")
        val filter = TransactionFilter(dateRange = FilterDateRange.Anchor(7, null, STATS_DEFAULT_RANGE))
        val lookup = { id: Long -> anchorAt.takeIf { id == 7L } }
        // From the anchor until now, both included.
        assertEquals(EffectiveRange(anchorAt, now + 1), filter.effectiveRange(now, zone, DayOfWeek.MONDAY, lookup))
        // Now moves on; so does the end.
        assertEquals(
            EffectiveRange(anchorAt, now + 5_001),
            filter.effectiveRange(now + 5_000, zone, DayOfWeek.MONDAY, lookup),
        )
        // An anchor in the future is its own moment.
        assertEquals(
            EffectiveRange(now + 10, now + 11),
            filter.effectiveRange(now, zone, DayOfWeek.MONDAY) { now + 10 },
        )
        // A transaction that is gone gives way to the range below the anchor.
        assertEquals(
            EffectiveRange(millis("2026-11-01T00:00"), millis("2026-12-01T00:00")),
            filter.effectiveRange(now, zone, DayOfWeek.MONDAY) { null },
        )
    }

    @Test
    fun effectiveRangeResolvesPinnedAnchorToStartAndPinnedEnd() {
        val anchorAt = millis("2026-11-10T09:30")
        val pinned = millis("2026-11-20T00:00")
        val filter = TransactionFilter(dateRange = FilterDateRange.Anchor(7, pinned))
        val lookup = { _: Long -> anchorAt }
        assertEquals(EffectiveRange(anchorAt, pinned + 1), filter.effectiveRange(now, zone, DayOfWeek.MONDAY, lookup))
        // Later than now or not, the end stays where it was pinned.
        assertEquals(
            EffectiveRange(anchorAt, pinned + 1),
            filter.effectiveRange(now + 86_400_000, zone, DayOfWeek.MONDAY, lookup),
        )
        // And it survives being saved.
        assertEquals(filter, TransactionFilter.decode(filter.encode()))
    }

    @Test
    fun buildFilterQueryIgnoresDateRangeWhenFlagSet() {
        val filter = TransactionFilter(walletIds = setOf(1), categoryIds = setOf(2), searchQuery = "x")
        val range = EffectiveRange(1_000, 2_000)

        val dated = buildFilterQuery(filter, ignoreDateRange = false, range = range)
        for (part in listOf(dated.transaction, dated.split, dated.transfer)) {
            assertTrue(part.sql, part.sql.contains("t.dateTime >= ? AND t.dateTime < ?"))
            assertTrue(part.args.containsAll(listOf(1_000L, 2_000L)))
        }

        val undated = buildFilterQuery(filter, ignoreDateRange = true, range = range)
        val none = buildFilterQuery(filter)
        for ((got, expected) in listOf(
            undated.transaction to none.transaction,
            undated.split to none.split,
            undated.transfer to none.transfer,
        )) {
            assertFalse(got.sql, got.sql.contains("dateTime"))
            assertFalse(got.args.contains(1_000L))
            assertEquals(expected.sql, got.sql)
            assertEquals(expected.args, got.args)
        }
    }

    @Test
    fun clearingFiltersResetsAllFields() {
        val file = folder.newFile("clear.preferences_pb").also { it.delete() }
        session(file) { prefs ->
            prefs.setHistoryFilter(everythingHistory)
            prefs.setStatsFilter(everythingStats)
            assertTrue(prefs.historyFilter.first().isActive)
            assertTrue(prefs.statsFilter.first().isActiveAgainst(STATS_DEFAULT_RANGE))

            // What each tab's Clear does: every field back to its default, the date range too.
            prefs.setHistoryFilter(TransactionFilter())
            prefs.setStatsFilter(TransactionFilter(dateRange = STATS_DEFAULT_RANGE))
            assertEquals(TransactionFilter(), prefs.historyFilter.first())
            assertEquals(statisticsFilter(), prefs.statsFilter.first())
            assertFalse(prefs.statsFilter.first().isActiveAgainst(STATS_DEFAULT_RANGE))
            assertEquals(RangeSelection.DEFAULT, prefs.statsRange.first())
        }
        // And stays cleared after a restart.
        session(file) { prefs ->
            assertEquals(TransactionFilter(), prefs.historyFilter.first())
            assertEquals(statisticsFilter(), prefs.statsFilter.first())
        }
    }
}
