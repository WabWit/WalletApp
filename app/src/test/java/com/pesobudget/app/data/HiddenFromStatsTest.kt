package com.pesobudget.app.data

import com.pesobudget.app.domain.model.FilterDateRange
import androidx.paging.PagingSource
import com.pesobudget.app.data.dao.TransactionQuery
import com.pesobudget.app.data.entity.allSplitsHidden
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.data.repository.BackupData
import com.pesobudget.app.data.repository.BackupFormat
import com.pesobudget.app.data.repository.BudgetInput
import com.pesobudget.app.data.repository.CsvPreview
import com.pesobudget.app.data.repository.CustomTotalInput
import com.pesobudget.app.data.repository.ImportMode
import com.pesobudget.app.data.repository.Statistics
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.CustomTotalMode
import com.pesobudget.app.domain.model.HiddenFilter
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.period.RangePreset
import com.pesobudget.app.domain.period.RangeSelection
import com.pesobudget.app.domain.usecase.SafeToSpend
import com.pesobudget.app.ui.screens.addedit.TransactionForm
import com.pesobudget.app.ui.screens.statistics.StatisticsUiState
import com.pesobudget.app.ui.screens.statistics.StatsFilter
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/** The "hide from statistics" flag. It narrows Statistics and nothing else. */
@RunWith(RobolectricTestRunner::class)
class HiddenFromStatsTest {
    private lateinit var repo: TestRepositories
    private lateinit var stats: StatsRepository

    private val november = DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1))

    @Before
    fun open() {
        repo = TestRepositories()
        stats = StatsRepository(repo.db)
    }

    @After
    fun close() = repo.db.close()

    private suspend fun statistics(walletId: Long? = null): Statistics =
        stats.observe(november, repo.zone, walletId).first()

    /** Saves the draft with every split hidden. */
    private suspend fun hide(draft: TransactionDraft): Long =
        repo.save(draft.hidden())

    private fun TransactionDraft.hidden(vararg flags: Boolean): TransactionDraft = copy(
        splits = splits.mapIndexed { index, split ->
            split.copy(excludedFromStatistics = flags.getOrElse(index) { true })
        },
    )

    private suspend fun setHidden(id: Long, hidden: Boolean) =
        repo.transactions.setExcludedFromStatistics(id, hidden).value()

    private suspend fun isHidden(id: Long): Boolean =
        repo.transactions.get(id)!!.allSplitsHidden

    /** The flag of each split of a transaction, in the order entered. */
    private suspend fun flags(id: Long): List<Boolean> =
        repo.transactions.get(id)!!.orderedSplits().map { it.split.excludedFromStatistics }

    private fun split(category: Long, amount: Long, hidden: Boolean) =
        SplitDraft(category, amount, excludedFromStatistics = hidden)

    private fun splitDraft(
        walletId: Long,
        type: TransactionType,
        date: String,
        vararg splits: SplitDraft,
    ) = TransactionDraft(
        type = type, dateTime = repo.at(date), walletId = walletId,
        amount = splits.sumOf { it.amount!! }, splits = splits.toList(),
    )

    private suspend fun income(walletId: Long, categoryId: Long, amount: Long, date: String) =
        repo.draft(walletId, categoryId, amount, TransactionType.INCOME, date)

    @Test
    fun perSplitFlagHidesOnlyThatSplit() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        val bills = repo.category("Bills")

        // 50.00 spent, 40.00 of it hidden.
        val id = repo.save(
            splitDraft(
                cash, TransactionType.EXPENSE, "2026-11-10T09:00",
                split(bills, 4_000, hidden = true), split(food, 1_000, hidden = false),
            ),
        )

        assertEquals(listOf(true, false), flags(id))
        assertFalse(isHidden(id))
        val shown = statistics()
        assertEquals(1_000, shown.totals.expense)
        assertEquals(-1_000, shown.totals.net)
        assertEquals(listOf("Food" to 1_000L), shown.categories.map { it.name to it.total })
        assertEquals(1_000, shown.trend.points.sumOf { it.total })
        assertEquals(1, shown.hiddenSplitCount)
        assertFalse(shown.everythingHidden)
        // The wallet still pays all of it.
        assertEquals(95_000, repo.balance(cash))
        // The transaction is listed among the ones with something hidden.
        assertEquals(
            listOf(id),
            stats.hidden(november, repo.zone, null).first().map { it.transaction.id },
        )

        // Flipping the transaction as a whole flips every split.
        setHidden(id, true)
        assertEquals(listOf(true, true), flags(id))
        assertEquals(0, statistics().totals.expense)
        assertEquals(2, statistics().hiddenSplitCount)
        setHidden(id, false)
        assertEquals(listOf(false, false), flags(id))
        assertEquals(5_000, statistics().totals.expense)
        assertEquals(0, statistics().hiddenSplitCount)
    }

    @Test
    fun splitIncomeWithDifferentCategoryAndFlags() = runBlocking {
        val bank = repo.wallet("Bank", 0, WalletType.BANK)
        val rent = repo.category("Rent", CategoryType.INCOME)
        val gifts = repo.category("Gifts", CategoryType.INCOME)

        repo.save(
            splitDraft(
                bank, TransactionType.INCOME, "2026-11-05T09:00",
                split(rent, 4_000, hidden = true), split(gifts, 1_000, hidden = false),
            ),
        )

        val totals = statistics().totals
        assertEquals(1_000, totals.income)
        assertEquals(0, totals.expense)
        assertEquals(1, statistics().hiddenSplitCount)
        assertEquals(5_000, repo.balance(bank))

        // Income per category, as the visible splits add up: Gifts has 10.00, Rent nothing.
        val visibleByCategory = repo.db.backupDao().splits()
            .filter { !it.excludedFromStatistics }
            .groupBy({ it.categoryId }, { it.amount })
            .mapValues { it.value.sum() }
        assertEquals(mapOf(gifts to 1_000L), visibleByCategory)
        assertEquals(null, visibleByCategory[rent])

        // The category chart is of spending only, so income categories are never in it.
        assertEquals(emptyList<Any>(), statistics().categories)

        // The same split, as an expense, is what the chart does show: Rent has no slice.
        val groceries = repo.category("Groceries")
        val rentExpense = repo.category("House rent")
        repo.save(
            splitDraft(
                bank, TransactionType.EXPENSE, "2026-11-06T09:00",
                split(rentExpense, 4_000, hidden = true), split(groceries, 1_000, hidden = false),
            ),
        )
        assertEquals(
            listOf("Groceries" to 1_000L),
            statistics().categories.map { it.name to it.total },
        )
        assertEquals(1_000, statistics().totals.expense)
    }

    @Test
    fun aggregatesExcludeHiddenExpensesAndIncomes() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 100_000, WalletType.BANK)
        val food = repo.category("Food")
        val bills = repo.category("Bills")
        val salary = repo.category("Salary", CategoryType.INCOME)

        repo.save(repo.draft(cash, food, 1_000, date = "2026-11-10T09:00"))
        repo.save(income(bank, salary, 10_000, "2026-11-05T09:00"))
        repo.save(repo.transfer(bank, cash, 5_000, fee = 100, date = "2026-11-12T09:00"))
        val hidden = listOf(
            hide(repo.draft(cash, food, 2_000, date = "2026-11-10T18:00")),
            hide(repo.draft(bank, bills, 3_000, date = "2026-11-20T09:00")),
            hide(income(bank, salary, 40_000, "2026-11-06T09:00")),
            hide(
                repo.draft(bank, food, 300, date = "2026-11-21T09:00").copy(
                    splits = listOf(SplitDraft(food, 100), SplitDraft(bills, 200)),
                ),
            ),
        )

        val all = statistics()
        assertEquals(10_000, all.totals.income)
        assertEquals(1_000, all.totals.expense)
        assertEquals(9_000, all.totals.net)
        assertEquals(100, all.totals.fees)
        // Bills was only ever spent in hidden transactions, so it has no slice.
        assertEquals(listOf("Food" to 1_000L), all.categories.map { it.name to it.total })
        assertEquals(
            mapOf(LocalDate.of(2026, 11, 10) to 1_000L),
            all.trend.points.filter { it.total != 0L }.associate { it.start to it.total },
        )
        // The last hidden expense has two splits.
        assertEquals(5, all.hiddenSplitCount)
        assertFalse(all.everythingHidden)

        val fromBank = statistics(bank)
        assertEquals(10_000, fromBank.totals.income)
        assertEquals(0, fromBank.totals.expense)
        assertEquals(100, fromBank.totals.fees)
        assertEquals(emptyList<Any>(), fromBank.categories)
        assertTrue(fromBank.trend.isEmpty)

        // Showing them again brings every figure back.
        hidden.forEach { setHidden(it, false) }
        val shown = statistics()
        assertEquals(50_000, shown.totals.income)
        assertEquals(6_300, shown.totals.expense)
        assertEquals(43_700, shown.totals.net)
        assertEquals(100, shown.totals.fees)
        assertEquals(
            mapOf("Food" to 3_100L, "Bills" to 3_200L),
            shown.categories.associate { it.name to it.total },
        )
        assertEquals(6_300, shown.trend.points.sumOf { it.total })
        assertEquals(0, shown.hiddenSplitCount)
    }

    @Test
    fun balancesBudgetsAndSafeToSpendStillIncludeHiddenTransactions() = runBlocking {
        // Nothing that derives a balance, a budget's spending or safe-to-spend reads the flag.
        for (path in MONEY_SOURCES) {
            val source = File("src/main/java/com/pesobudget/app/$path").readText()
            assertFalse(path, source.contains("excludedFromStatistics"))
        }

        val bank = repo.wallet("Bank", 1_000_000, WalletType.BANK)
        val savings = repo.wallet("Ipon", 200_000, WalletType.SAVINGS)
        val card = repo.wallet("Card", -50_000, WalletType.DEBT)
        val food = repo.category("Food")
        val salary = repo.category("Salary", CategoryType.INCOME)
        repo.budgets.save(
            BudgetInput(
                categoryId = food,
                amount = 50_000,
                periodType = PeriodType.MONTHLY,
                startDate = LocalDate.of(2026, 11, 1),
            ),
        ).value()
        val ids = listOf(
            repo.save(repo.draft(bank, food, 30_000)),
            repo.save(repo.draft(card, food, 5_000)),
            repo.save(repo.draft(savings, food, 1_000)),
            repo.save(income(bank, salary, 20_000, "2026-11-27T09:00")),
        )

        suspend fun safeToSpend() = SafeToSpend.calculate(
            repo.wallets.getAll().summary().available,
            repo.budgets.observeStatuses().first().map { it.progress },
        )

        suspend fun everythingElse(): List<Any> = listOf(
            repo.balancesByName(),
            repo.wallets.getAll().summary(),
            repo.budgets.observeStatuses().first().map { it.progress },
            safeToSpend(),
            history(TransactionFilter()),
            repo.transactions
                .observeDailyNet(TransactionFilter(), repo.time.today(), DayOfWeek.SUNDAY)
                .first(),
            repo.transactions.observeRecent(10).first().map { it.transaction.id },
        )

        val before = everythingElse()
        ids.forEach { setHidden(it, true) }

        assertEquals(before, everythingElse())
        assertEquals(0, statistics().totals.expense)
        assertEquals(0, statistics().totals.income)

        // The hidden expenses still use up their budget, by design.
        val progress = repo.budgets.observeStatuses().first().single().progress
        assertEquals(36_000, progress.spent)
        assertEquals(14_000, progress.remaining)
        assertEquals(990_000, repo.balance(bank))
        assertEquals(-55_000, repo.balance(card))
        val summary = repo.wallets.getAll().summary()
        assertEquals(990_000, summary.available)
        assertEquals(199_000, summary.savings)
        assertEquals(55_000, summary.totalDebt)
        assertEquals(1_134_000, summary.netWorth)
        assertEquals(976_000, safeToSpend())

        // Hiding a new expense still consumes the budget as it is saved.
        hide(repo.draft(bank, food, 4_000))
        assertEquals(40_000, repo.budgets.observeStatuses().first().single().progress.spent)
    }

    @Test
    fun budgetsStillCountHiddenSplits() = runBlocking {
        val bank = repo.wallet("Bank", 1_000_000, WalletType.BANK)
        val food = repo.category("Food")
        val bills = repo.category("Bills")
        for (category in listOf(food, bills)) {
            repo.budgets.save(
                BudgetInput(
                    categoryId = category,
                    amount = 50_000,
                    periodType = PeriodType.MONTHLY,
                    startDate = LocalDate.of(2026, 11, 1),
                ),
            ).value()
        }
        suspend fun spent() = repo.budgets.observeStatuses().first()
            .associate { it.category.name to it.progress.spent }

        repo.save(
            splitDraft(
                bank, TransactionType.EXPENSE, "2026-11-10T09:00",
                split(food, 4_000, hidden = true), split(bills, 1_000, hidden = false),
            ),
        )
        repo.save(
            splitDraft(
                bank, TransactionType.EXPENSE, "2026-11-11T09:00",
                split(food, 2_000, hidden = true),
            ),
        )

        // Statistics sees 10.00; the budgets see all of it.
        assertEquals(1_000, statistics().totals.expense)
        assertEquals(mapOf("Food" to 6_000L, "Bills" to 1_000L), spent())
        val before = repo.budgets.observeStatuses().first().map { it.progress }

        // Showing every split changes Statistics and leaves the budgets as they were.
        repo.db.backupDao().transactions().forEach { setHidden(it.id, false) }
        assertEquals(7_000, statistics().totals.expense)
        assertEquals(before, repo.budgets.observeStatuses().first().map { it.progress })
    }

    @Test
    fun balancesNetWorthAndCustomTotalsAreUnaffectedByTheFlag() = runBlocking {
        // Nothing that derives a balance or a custom total reads the flag.
        for (path in MONEY_SOURCES) {
            val source = File("src/main/java/com/pesobudget/app/$path").readText()
            assertFalse(path, source.contains("excludedFromStatistics"))
        }

        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 500_000, WalletType.BANK)
        val savings = repo.wallet("Ipon", 200_000, WalletType.SAVINGS)
        val card = repo.wallet("Card", -50_000, WalletType.DEBT)
        val food = repo.category("Food")
        val bills = repo.category("Bills")
        val salary = repo.category("Salary", CategoryType.INCOME)
        val liquid = repo.customTotals.create(
            CustomTotalInput(
                "Liquid", CustomTotalMode.BY_TYPE, types = setOf(WalletType.CASH, WalletType.BANK),
            ),
        ).value()
        val picked = repo.customTotals.create(
            CustomTotalInput("Picked", CustomTotalMode.BY_WALLET, walletIds = setOf(savings, card)),
        ).value()
        val ids = listOf(
            repo.save(
                splitDraft(
                    bank, TransactionType.EXPENSE, "2026-11-10T09:00",
                    split(food, 3_000, hidden = false), split(bills, 7_000, hidden = false),
                ),
            ),
            repo.save(repo.draft(card, food, 5_000)),
            repo.save(repo.draft(savings, food, 1_000)),
            repo.save(income(cash, salary, 20_000, "2026-11-27T09:00")),
        )

        suspend fun everything(): List<Any> = listOf(
            repo.balancesByName(),
            repo.wallets.getAll().summary(),
            repo.customTotals.getAll().map { it.total.id to it.value },
            repo.customTotals.totalValue(liquid),
            repo.customTotals.totalValue(picked),
            repo.customTotals.matchedWalletCount(liquid),
        )

        val before = everything()
        ids.forEach { setHidden(it, true) }
        assertEquals(before, everything())
        // Hiding only one split of the two-split expense changes nothing either.
        repo.save(
            splitDraft(
                bank, TransactionType.EXPENSE, "2026-11-10T09:00",
                split(food, 3_000, hidden = true), split(bills, 7_000, hidden = false),
            ),
            ids.first(),
        )
        assertEquals(before, everything())

        // Cash 100.00 + 200.00 income, Bank 5,000.00 - 100.00; Ipon 2,000.00 - 10.00 and
        // Card -500.00 - 50.00, all as if nothing were hidden.
        assertEquals(610_000, repo.customTotals.totalValue(liquid))
        assertEquals(144_000, repo.customTotals.totalValue(picked))
    }

    @Test
    fun walletComparisonChartIgnoresFlag() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 500_000, WalletType.BANK)
        val food = repo.category("Food")
        val first = repo.save(repo.draft(cash, food, 10_000))
        val second = repo.save(repo.draft(bank, food, 20_000))

        suspend fun chart(walletId: Long?) = StatisticsUiState(
            StatsFilter(walletId = walletId),
            november,
            statistics(walletId),
            repo.wallets.observeAll().first(),
        ).let { state -> state.comparison.map { it.wallet.name to it.balance } to state.balances }

        val everyWallet = chart(null)
        val oneWallet = chart(bank)
        setHidden(first, true)
        setHidden(second, true)

        assertEquals(everyWallet, chart(null))
        assertEquals(oneWallet, chart(bank))
        assertEquals(listOf("Cash" to 90_000L, "Bank" to 480_000L), chart(null).first)
    }

    @Test
    fun transferHasNoSplitsSoNothingToHide() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 100_000, WalletType.BANK)
        val food = repo.category("Food")

        // A transfer has no splits, so there is nothing on it to hide.
        val transfer = repo.save(repo.transfer(cash, bank, 5_000, fee = 100))
        assertEquals(emptyList<Boolean>(), flags(transfer))
        assertFalse(isHidden(transfer))
        setHidden(transfer, true)
        assertFalse(isHidden(transfer))
        assertEquals(0, repo.db.backupDao().splits().size)
        assertEquals(100, statistics().totals.fees)
        assertEquals(0, statistics().hiddenSplitCount)

        // A hidden expense turned into a transfer has no splits left, hidden or not.
        val expense = hide(repo.draft(cash, food, 1_000))
        assertTrue(isHidden(expense))
        repo.save(repo.transfer(cash, bank, 1_000), expense)
        assertFalse(isHidden(expense))
        assertEquals(0, repo.db.backupDao().splits().size)

        // The Add/Edit form's switch stays on while Transfer is selected, which has no splits
        // to hide, and applies again when the type goes back to an expense.
        val form = TransactionForm(
            type = TransactionType.TRANSFER, dateTime = 0,
            splits = listOf(com.pesobudget.app.ui.screens.addedit.SplitForm(0, hidden = true)),
        )
        assertEquals(emptyList<SplitDraft>(), form.toDraft().splits)
        assertTrue(
            form.withType(TransactionType.EXPENSE).toDraft().splits
                .all { it.excludedFromStatistics },
        )

        // A file can say 1 on a transfer row; it is read and ignored.
        val preview = preview(
            HEADER + "2026-11-02,10:00,TRANSFER,Cash,Bank,10.00,0,SOURCE,,,,,,1\n",
        )
        assertTrue(preview.parsed.errors.toString(), preview.canImport)
        assertEquals(emptyList<Any>(), preview.parsed.transactions.single().splits)
        repo.csv.import(preview.parsed.transactions, ImportMode.MERGE)
        assertEquals(0, repo.db.backupDao().splits().size)

        // So can a version 4 backup, on the transaction.
        val oldDocument = asVersion4(BackupFormat.encode(snapshot(), 0), hidden = { true })
        restore(oldDocument)
        assertEquals(0, repo.db.backupDao().splits().size)
        assertEquals(0, statistics().hiddenSplitCount)
    }

    @Test
    fun hiddenSplitCountMatchesPerSplitFilter() = runBlocking {
        val random = Random(11)
        val wallets = listOf("Cash", "Bank", "GCash").map { repo.wallet(it, 1_000_000) }
        val food = repo.category("Food")
        val bills = repo.category("Bills")
        val salary = repo.category("Salary", CategoryType.INCOME)
        val gift = repo.category("Gift", CategoryType.INCOME)
        // The first and last instants of November and their neighbours outside it.
        val edges = listOf(
            "2026-10-31T23:59:59", "2026-11-01T00:00", "2026-11-30T23:59:59", "2026-12-01T00:00",
        )
        val random80 = List(80) {
            "2026-%02d-%02dT%02d:00".format(
                random.nextInt(10, 13), random.nextInt(1, 29), random.nextInt(24),
            )
        }
        val saved = (edges + random80).mapIndexed { index, date ->
            val from = wallets.random(random)
            // Every edge is an expense with a hidden split, so a boundary mistake changes
            // the count.
            val kind = if (index < edges.size) 0 else random.nextInt(3)
            val draft = when (kind) {
                0 -> {
                    val parts = List(random.nextInt(1, 4)) {
                        split(listOf(food, bills).random(random), 100, random.nextBoolean())
                    }
                    val forced = if (index < edges.size) {
                        listOf(parts.first().copy(excludedFromStatistics = true)) + parts.drop(1)
                    } else {
                        parts
                    }
                    splitDraft(from, TransactionType.EXPENSE, date, *forced.toTypedArray())
                }
                1 -> splitDraft(
                    from, TransactionType.INCOME, date,
                    *List(random.nextInt(1, 3)) {
                        split(listOf(salary, gift).random(random), 100, random.nextBoolean())
                    }.toTypedArray(),
                )
                else -> repo.transfer(from, wallets.first { it != from }, 100, date = date)
            }
            repo.save(draft) to draft
        }

        val ranges = listOf(
            november,
            DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1)),
            DateRange(LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 11)),
            DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1)),
        )
        var nonZero = 0
        var partial = 0
        for (range in ranges) {
            for (wallet in listOf<Long?>(null) + wallets) {
                val inScope = saved.filter { (_, d) ->
                    d.dateTime >= range.startMillis(repo.zone) &&
                        d.dateTime < range.endMillisExclusive(repo.zone) &&
                        (wallet == null || d.walletId == wallet)
                }
                val expected = inScope.filter { (_, d) -> d.splits.any { it.excludedFromStatistics } }
                    .sortedWith(
                        compareByDescending<Pair<Long, TransactionDraft>> { it.second.dateTime }
                            .thenByDescending { it.first },
                    ).map { it.first }
                val hiddenSplits = inScope.sumOf { (_, d) ->
                    d.splits.count { it.excludedFromStatistics }
                }
                val context = "$range, wallet $wallet"

                val listed = stats.hidden(range, repo.zone, wallet).first()
                assertEquals(context, expected, listed.map { it.transaction.id })
                assertEquals(
                    context, hiddenSplits, stats.hiddenSplitCount(range, repo.zone, wallet).first(),
                )
                val statistics = stats.observe(range, repo.zone, wallet).first()
                assertEquals(context, hiddenSplits, statistics.hiddenSplitCount)

                // The totals are the visible splits, whatever the transaction's own amount.
                fun visible(type: TransactionType) = inScope
                    .filter { (_, d) -> d.type == type }
                    .sumOf { (_, d) ->
                        d.splits.filter { !it.excludedFromStatistics }.sumOf { it.amount!! }
                    }
                assertEquals(context, visible(TransactionType.EXPENSE), statistics.totals.expense)
                assertEquals(context, visible(TransactionType.INCOME), statistics.totals.income)
                assertEquals(
                    context, visible(TransactionType.EXPENSE),
                    statistics.categories.sumOf { it.total },
                )

                // The history filter finds the same rows, and its two sides do not overlap.
                fun filter(hidden: HiddenFilter) = TransactionFilter(
                    walletIds = setOfNotNull(wallet),
                    dateRange = FilterDateRange.of(
                        RangeSelection(RangePreset.CUSTOM, range.start, range.endInclusive),
                    ),
                    hidden = hidden,
                )
                val onlyHidden = history(filter(HiddenFilter.ONLY_HIDDEN))
                val onlyShown = history(filter(HiddenFilter.ONLY_SHOWN))
                val any = history(filter(HiddenFilter.ANY))
                assertEquals(context, expected, onlyHidden)
                assertEquals(context, any.toSet(), (onlyHidden + onlyShown).toSet())
                assertEquals(context, emptySet<Long>(), onlyHidden.toSet() intersect onlyShown.toSet())
                if (expected.isNotEmpty()) nonZero++
                partial += inScope.count { (_, d) ->
                    d.splits.any { it.excludedFromStatistics } &&
                        d.splits.any { !it.excludedFromStatistics }
                }
            }
        }
        assertTrue("only $nonZero combinations had hidden rows", nonZero >= 10)
        assertTrue("only $partial partly hidden transactions", partial >= 10)
    }

    @Test
    fun emptyStateWhenAllSplitsOfEveryTransactionAreHidden() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        val bills = repo.category("Bills")
        val salary = repo.category("Salary", CategoryType.INCOME)

        val twoSplits = splitDraft(
            cash, TransactionType.EXPENSE, "2026-11-10T09:00",
            split(food, 1_000, hidden = true), split(bills, 2_000, hidden = true),
        )
        val expense = repo.save(twoSplits)
        hide(income(cash, salary, 5_000, "2026-11-12T09:00"))

        val allHidden = statistics()
        assertEquals(3, allHidden.hiddenSplitCount)
        assertEquals(0, allHidden.totals.income)
        assertEquals(0, allHidden.totals.expense)
        assertTrue(allHidden.everythingHidden)

        // One visible split is enough for the period to have figures again.
        repo.save(twoSplits.hidden(true, false), expense)
        val partly = statistics()
        assertEquals(2, partly.hiddenSplitCount)
        assertEquals(2_000, partly.totals.expense)
        assertFalse(partly.everythingHidden)

        // And a period with nothing at all is not "everything hidden" either.
        val empty = stats.observe(
            DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2026, 2, 1)), repo.zone, null,
        ).first()
        assertEquals(0, empty.hiddenSplitCount)
        assertFalse(empty.everythingHidden)
    }

    @Test
    fun csvRoundTripPreservesPerSplitFlag() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 500_000, WalletType.BANK)
        val food = repo.category("Food")
        val bills = repo.category("Bills")
        val salary = repo.category("Salary", CategoryType.INCOME)
        val gift = repo.category("Gift", CategoryType.INCOME)
        val bonus = repo.category("Bonus", CategoryType.INCOME)
        repo.save(
            splitDraft(
                bank, TransactionType.EXPENSE, "2026-11-20T19:05",
                split(food, 4_000, hidden = true), split(bills, 1_000, hidden = false),
            ),
        )
        repo.save(
            splitDraft(
                cash, TransactionType.INCOME, "2026-11-21T08:00",
                split(salary, 7_000, hidden = false), split(gift, 200, hidden = true),
                split(bonus, 300, hidden = false),
            ),
        )
        repo.save(repo.draft(cash, food, 1_500, date = "2026-11-22T12:00"))
        repo.save(repo.transfer(bank, cash, 2_000, fee = 25, date = "2026-11-23T09:00"))
        val balances = repo.balancesByName()
        val savedFlags = repo.db.backupDao().splits().map { it.excludedFromStatistics }
        val csv = export()

        // One row per split, each with its own flag, so one transaction has both values.
        val lines = csv.trimEnd().split("\r\n")
        assertEquals(HEADER.trim(), lines.first())
        assertEquals(
            listOf(
                "Food" to "1", "Bills" to "0", "Salary" to "0", "Gift" to "1", "Bonus" to "0",
                "Food" to "0",
            ),
            lines.drop(1).filter { ",EXPENSE," in it || ",INCOME," in it }
                .map { it.split(",").let { f -> f[8] to f.last() } },
        )
        assertTrue(lines.drop(1).single { ",TRANSFER," in it }.endsWith(",0"))

        val preview = preview(csv)
        assertTrue(preview.parsed.errors.toString(), preview.canImport)
        assertEquals(0, preview.newCount)
        assertEquals(
            listOf(true, false),
            preview.parsed.transactions.first().splits.map { it.excludedFromStatistics },
        )
        repo.csv.import(preview.parsed.transactions, ImportMode.REPLACE)
        assertEquals(balances, repo.balancesByName())
        assertEquals(csv, export())
        assertEquals(
            savedFlags,
            repo.db.backupDao().splits().sortedBy { it.id }.map { it.excludedFromStatistics },
        )
        assertEquals(2, repo.db.backupDao().splits().count { it.excludedFromStatistics })

        // Into another device by merging.
        val other = TestRepositories()
        try {
            repo.db.walletDao().getAll().forEach { other.wallet(it.name, it.initialBalance) }
            val incoming = other.csv.preview(ByteArrayInputStream(csv.toByteArray()))
            other.csv.import(incoming.parsed.transactions, ImportMode.MERGE)
            assertEquals(balances, other.balancesByName())
            assertEquals(csv, export(other))
            assertEquals(
                2, other.db.backupDao().splits().count { it.excludedFromStatistics },
            )
        } finally {
            other.db.close()
        }
    }

    @Test
    fun importingOldCsvWithoutColumnDefaultsFalse() = runBlocking {
        val old = OLD_HEADER +
            "2026-11-01,10:00,EXPENSE,Cash,,10.00,,,Food,10.00,,,lunch\n" +
            "2026-11-02,10:00,INCOME,Cash,,50.00,,,Gift,50.00,,,\n" +
            "2026-11-03,10:00,TRANSFER,Cash,Bank,5.00,1.00,SOURCE,,,,,\n"
        val preview = preview(old)
        assertTrue(preview.parsed.errors.toString(), preview.canImport)
        repo.csv.import(preview.parsed.transactions, ImportMode.MERGE)
        val stored = repo.db.backupDao().transactions()
        assertEquals(3, stored.size)
        assertEquals(2, repo.db.backupDao().splits().size)
        assertTrue(repo.db.backupDao().splits().none { it.excludedFromStatistics })
        val balances = repo.balancesByName()

        // Merging the old file again neither duplicates a row hidden since, nor shows it.
        val hidden = stored.first { it.type == TransactionType.EXPENSE }.id
        setHidden(hidden, true)
        val again = preview(old)
        assertEquals(0, again.newCount)
        assertEquals(0, repo.csv.import(again.parsed.transactions, ImportMode.MERGE).imported)
        assertTrue(isHidden(hidden))
        assertEquals(balances, repo.balancesByName())
    }

    @Test
    fun csvFlagValuesAreCheckedRowByRow() = runBlocking {
        fun row(flag: String) = "2026-11-01,10:00,EXPENSE,Cash,,10.00,,,Food,10.00,,,x,$flag\n"
        val accepted = listOf("1", "0", "true", "false", "", " TRUE ", "False")
        val good = preview(HEADER + accepted.joinToString("") { row(it) })
        assertTrue(good.parsed.errors.toString(), good.canImport)
        assertEquals(
            listOf(true, false, true, false, false, true, false),
            good.parsed.transactions.map { it.splits.single().excludedFromStatistics },
        )

        val bad = preview(
            HEADER + row("1") + row("yes") + row("0") + row("2") +
                // The column is in the header, so a row without it is short.
                "2026-11-01,10:00,EXPENSE,Cash,,10.00,,,Food,10.00,,,x\n",
        )
        assertFalse(bad.canImport)
        assertEquals(listOf(3, 5, 6), bad.parsed.errors.map { it.line })
        assertEquals(
            "excluded_from_stats must be 1, 0, true, false or blank",
            bad.parsed.errors.first().message,
        )
        assertEquals(0, repo.db.backupDao().transactions().size)
    }

    @Test
    fun mergePairsRowsThatAgreeOnTheFlagFirst() = runBlocking {
        val row = "2026-11-01,10:00,EXPENSE,Cash,,10.00,,,Food,10.00,,,x,"
        repo.csv.import(preview("$HEADER${row}1\n").parsed.transactions, ImportMode.MERGE)

        // The file has one more than the device: the shown one is the new one.
        val both = preview("$HEADER${row}0\n${row}1\n")
        assertEquals(1, both.newCount)
        repo.csv.import(both.parsed.transactions, ImportMode.MERGE)

        assertEquals(
            listOf(false, true),
            repo.db.backupDao().splits().map { it.excludedFromStatistics }.sorted(),
        )
    }

    @Test
    fun backupV5RoundTripPreservesPerSplitFlag() = runBlocking {
        seedPartlyHidden()
        val original = snapshot()
        assertEquals(
            listOf(true, false, false, true, false),
            original.splits.map { it.excludedFromStatistics },
        )
        val bytes = ByteArrayOutputStream().also { repo.backups.write(it) }.toByteArray()

        // The document carries the flag on splits only.
        val document = ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            generateSequence { zip.nextEntry }.first { it.name == BackupFormat.JSON_ENTRY }
            JSONObject(zip.readBytes().toString(Charsets.UTF_8))
        }
        assertEquals(7, document.getInt("version"))
        val splits = document.getJSONArray("splits")
        assertEquals(
            original.splits.map { it.excludedFromStatistics },
            List(splits.length()) { splits.getJSONObject(it).getBoolean("excludedFromStatistics") },
        )
        val transactions = document.getJSONArray("transactions")
        assertTrue(
            List(transactions.length()) { transactions.getJSONObject(it) }
                .none { it.has("excludedFromStatistics") },
        )

        // Change every flag, then restore: they come back exactly.
        repo.db.backupDao().transactions().forEach { setHidden(it.id, true) }
        assertTrue(snapshot() != original)
        repo.backups.restore(repo.backups.prepare(ByteArrayInputStream(bytes)).value()).value()

        assertEquals(original, snapshot())
        assertEquals(
            listOf(true, false, false, true, false),
            repo.db.backupDao().splits().map { it.excludedFromStatistics },
        )
        // Only the visible splits count: Bills 10.00 and Salary 70.00 + Gift 3.00.
        assertEquals(1_000, statistics().totals.expense)
        assertEquals(7_300, statistics().totals.income)
    }

    @Test
    fun restoreV4BackupMapsTransactionFlagToAllSplits() = runBlocking {
        seedPartlyHidden()
        val transactions = repo.db.backupDao().transactions()
        val expense = transactions.first { it.type == TransactionType.EXPENSE }.id
        val income = transactions.first { it.type == TransactionType.INCOME }.id
        // As an older app wrote it: the flag on the transaction, with the splits knowing nothing.
        val v4 = asVersion4(
            BackupFormat.encode(snapshot(), 0),
            hidden = { it == expense },
        )
        for (version in listOf(4, 3)) {
            val document = JSONObject(v4).apply {
                put("version", version)
                if (version < 4) remove("customTotals")
            }.toString()
            // Anything the device holds now is replaced.
            setHidden(income, true)

            restore(document)

            val restored = repo.db.backupDao().splits().groupBy { it.transactionId }
            // Every split of the hidden transaction is hidden, and nothing else is.
            assertEquals("v$version", listOf(true, true), restored.getValue(expense).map { it.excludedFromStatistics })
            assertEquals(
                "v$version", listOf(false, false, false),
                restored.getValue(income).map { it.excludedFromStatistics },
            )
            assertEquals(
                "v$version", 2,
                repo.db.backupDao().splits().count { it.excludedFromStatistics },
            )
            assertEquals("v$version", 0, statistics().totals.expense)
            assertEquals("v$version", 7_500, statistics().totals.income)
        }

        // A transaction without the flag is shown, as before version 3.
        val v2 = JSONObject(v4).apply {
            put("version", 2)
            remove("customTotals")
            val rows = getJSONArray("transactions")
            for (i in 0 until rows.length()) rows.getJSONObject(i).remove("excludedFromStatistics")
        }.toString()
        restore(v2)
        assertTrue(repo.db.backupDao().splits().none { it.excludedFromStatistics })
    }

    @Test
    fun preFlagBackupRestoresWithFalse() = runBlocking {
        // A hidden row that the restore must replace.
        hide(repo.draft(repo.wallet("Now", 100), repo.category("Food"), 1))
        val version1 = javaClass.classLoader!!.getResource("pre-debt-backup.json")!!.readText()
        assertTrue("excludedFromStatistics" !in version1)

        restore(version1)

        assertTrue(repo.db.backupDao().transactions().isNotEmpty())
        assertTrue(repo.db.backupDao().splits().none { it.excludedFromStatistics })

        // Version 2: a savings buckets array that is ignored, and no flag.
        val bank = repo.wallet("Spare", 10_000)
        val data = snapshot()
        val balances = repo.balancesByName()
        val version2 = JSONObject(BackupFormat.encode(data, 0)).asBeforeSplitWallets().apply {
            put("version", 2)
            put(
                "savingsBuckets",
                JSONArray().put(
                    JSONObject()
                        .put("id", 1).put("walletId", bank).put("name", "Emergency")
                        .put("amount", 500).put("createdAt", 1).put("updatedAt", 1),
                ),
            )
            // The flag did not exist yet, on transactions or on splits.
            val rows = getJSONArray("splits")
            for (i in 0 until rows.length()) {
                rows.getJSONObject(i).remove("excludedFromStatistics")
            }
        }.toString()
        val spending = data.categories.first { it.type == CategoryType.EXPENSE }.id
        repo.save(repo.draft(bank, spending, 100))
        setHidden(
            data.transactions.first { it.type == TransactionType.EXPENSE }.id,
            true,
        )

        restore(version2)

        assertEquals(data, snapshot())
        assertTrue(snapshot().splits.none { it.excludedFromStatistics })
        assertEquals(balances, repo.balancesByName())

        // The current version must say it for every split.
        val missing = JSONObject(BackupFormat.encode(data, 0)).apply {
            getJSONArray("splits").getJSONObject(0).remove("excludedFromStatistics")
        }.toString()
        assertTrue(prepare(missing) is Outcome.Failure)
    }

    /**
     * A hidden-in-part expense (Food 40.00 hidden, Bills 10.00 shown), an income with three
     * splits (Salary 70.00, Gift 2.00 hidden, Bonus 3.00) and a transfer.
     */
    private suspend fun seedPartlyHidden() {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 500_000, WalletType.BANK)
        val food = repo.category("Food")
        val bills = repo.category("Bills")
        val salary = repo.category("Salary", CategoryType.INCOME)
        val gift = repo.category("Gift", CategoryType.INCOME)
        val bonus = repo.category("Bonus", CategoryType.INCOME)
        repo.save(
            splitDraft(
                bank, TransactionType.EXPENSE, "2026-11-10T09:00",
                split(food, 4_000, hidden = true), split(bills, 1_000, hidden = false),
            ),
        )
        repo.save(
            splitDraft(
                cash, TransactionType.INCOME, "2026-11-12T09:00",
                split(salary, 7_000, hidden = false), split(gift, 200, hidden = true),
                split(bonus, 300, hidden = false),
            ),
        )
        repo.save(repo.transfer(bank, cash, 2_000, fee = 25, date = "2026-11-14T09:00"))
    }

    /**
     * The document as an app before version 5 wrote it: the flag on each transaction
     * ([hidden] says which) and none on the splits.
     */
    private fun asVersion4(document: String, hidden: (Long) -> Boolean): String =
        JSONObject(document).asBeforeSplitWallets().apply {
            put("version", 4)
            val splits = getJSONArray("splits")
            for (i in 0 until splits.length()) splits.getJSONObject(i).remove("excludedFromStatistics")
            val rows = getJSONArray("transactions")
            for (i in 0 until rows.length()) {
                val row = rows.getJSONObject(i)
                row.put("excludedFromStatistics", hidden(row.getLong("id")))
            }
        }.toString()

    private suspend fun history(filter: TransactionFilter): List<Long> {
        val query = TransactionQuery.rows(
            filter, LocalDate.of(2026, 11, 28), repo.zone, DayOfWeek.SUNDAY,
        )
        val result = repo.db.transactionDao().pagingSource(query)
            .load(PagingSource.LoadParams.Refresh(null, 200, false))
        return (result as PagingSource.LoadResult.Page).data.map { it.transaction.id }
    }

    private suspend fun export(from: TestRepositories = repo): String =
        ByteArrayOutputStream().also { from.csv.export(it) }.toString("UTF-8")

    private suspend fun preview(text: String): CsvPreview =
        repo.csv.preview(ByteArrayInputStream(text.toByteArray()))

    private suspend fun snapshot(): BackupData {
        val dao = repo.db.backupDao()
        return BackupData(
            // A backup does not carry "last used" (recents start again after a restore).
            dao.wallets().map { it.copy(lastUsedAt = null) },
            dao.categories().map { it.copy(lastUsedAt = null) },
            dao.tags().map { it.copy(lastUsedAt = null) },
            dao.transactions(), dao.splits(),
            dao.splitTags(), dao.attachments(), dao.budgets(),
        )
    }

    /** An archive holding [document] and the receipt the older fixture refers to. */
    private suspend fun prepare(document: String) = repo.backups.prepare(
        ByteArrayInputStream(
            ByteArrayOutputStream().also { out ->
                ZipOutputStream(out).use { zip ->
                    zip.putNextEntry(ZipEntry(BackupFormat.JSON_ENTRY))
                    zip.write(document.toByteArray())
                    zip.closeEntry()
                    zip.putNextEntry(ZipEntry(RECEIPT))
                    zip.write(RECEIPT_BYTES)
                    zip.closeEntry()
                }
            }.toByteArray(),
        ),
    )

    private suspend fun restore(document: String) {
        repo.backups.restore(prepare(document).value()).value()
    }

    private companion object {
        val MONEY_SOURCES = listOf(
            "data/dao/WalletDao.kt",
            "data/dao/BudgetDao.kt",
            "data/repository/WalletRepository.kt",
            "data/repository/BudgetRepository.kt",
            "data/repository/CustomTotalRepository.kt",
            "data/dao/CustomTotalDao.kt",
            "domain/money/CustomTotals.kt",
            "ui/screens/settings/totals/CustomTotalItem.kt",
            "domain/money/WalletBalance.kt",
            "domain/usecase/BudgetMath.kt",
            "ui/screens/dashboard/DashboardViewModel.kt",
        )

        const val OLD_HEADER = "date,time,type,wallet,to_wallet,amount,fee,fee_payer," +
            "category,split_amount,split_note,tags,note\n"
        const val HEADER = "date,time,type,wallet,to_wallet,amount,fee,fee_payer," +
            "category,split_amount,split_note,tags,note,excluded_from_stats\n"
    }
}
