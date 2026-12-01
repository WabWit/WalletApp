package com.pesobudget.app.data

import androidx.paging.PagingSource
import com.pesobudget.app.data.dao.TransactionQuery
import com.pesobudget.app.data.repository.BackupData
import com.pesobudget.app.data.repository.BackupFormat
import com.pesobudget.app.data.repository.BudgetInput
import com.pesobudget.app.data.repository.CsvPreview
import com.pesobudget.app.data.repository.ImportMode
import com.pesobudget.app.data.repository.Statistics
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.data.repository.summary
import com.pesobudget.app.domain.model.CategoryType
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

    private suspend fun hide(draft: TransactionDraft): Long =
        repo.save(draft.copy(excludedFromStatistics = true))

    private suspend fun setHidden(id: Long, hidden: Boolean) =
        repo.transactions.setExcludedFromStatistics(id, hidden).value()

    private suspend fun isHidden(id: Long): Boolean =
        repo.transactions.get(id)!!.transaction.excludedFromStatistics

    private suspend fun income(walletId: Long, categoryId: Long, amount: Long, date: String) =
        repo.draft(walletId, categoryId, amount, TransactionType.INCOME, date)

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
        assertEquals(4, all.hiddenCount)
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
        assertEquals(0, shown.hiddenCount)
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
        repo.buckets.create(bank, "Emergency", 100_000).value()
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
        assertEquals(890_000, summary.available)
        assertEquals(299_000, summary.savings)
        assertEquals(55_000, summary.totalDebt)
        assertEquals(1_134_000, summary.netWorth)
        assertEquals(876_000, safeToSpend())

        // Hiding a new expense still consumes the budget as it is saved.
        hide(repo.draft(bank, food, 4_000))
        assertEquals(40_000, repo.budgets.observeStatuses().first().single().progress.spent)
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
    fun transferCannotBeHidden() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 100_000, WalletType.BANK)
        val food = repo.category("Food")

        // Whatever the screen sends.
        val transfer = hide(repo.transfer(cash, bank, 5_000, fee = 100))
        assertFalse(isHidden(transfer))
        setHidden(transfer, true)
        assertFalse(isHidden(transfer))
        assertEquals(100, statistics().totals.fees)
        assertEquals(0, statistics().hiddenCount)

        // A hidden expense turned into a transfer loses the flag.
        val expense = hide(repo.draft(cash, food, 1_000))
        assertTrue(isHidden(expense))
        repo.save(repo.transfer(cash, bank, 1_000).copy(excludedFromStatistics = true), expense)
        assertFalse(isHidden(expense))

        val form = TransactionForm(
            type = TransactionType.TRANSFER, dateTime = 0, excludedFromStatistics = true,
        )
        assertFalse(form.toDraft().excludedFromStatistics)
        assertTrue(form.withType(TransactionType.EXPENSE).toDraft().excludedFromStatistics)

        // Files cannot bring one in either.
        val preview = preview(
            HEADER + "2026-11-02,10:00,TRANSFER,Cash,Bank,10.00,0,SOURCE,,,,,,1\n",
        )
        assertTrue(preview.parsed.errors.toString(), preview.canImport)
        assertFalse(preview.parsed.transactions.single().excludedFromStatistics)
        repo.csv.import(
            preview.parsed.transactions.map { it.copy(excludedFromStatistics = true) },
            ImportMode.MERGE,
        )
        assertTrue(repo.db.backupDao().transactions().none { it.excludedFromStatistics })

        val data = snapshot()
        val tampered = data.copy(
            transactions = data.transactions.map { it.copy(excludedFromStatistics = true) },
        )
        restore(BackupFormat.encode(tampered, 0))
        assertTrue(repo.db.backupDao().transactions().none { it.excludedFromStatistics })
    }

    @Test
    fun hiddenCountMatchesFilteredQuery() = runBlocking {
        val random = Random(11)
        val wallets = listOf("Cash", "Bank", "GCash").map { repo.wallet(it, 1_000_000) }
        val food = repo.category("Food")
        val salary = repo.category("Salary", CategoryType.INCOME)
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
            // Every edge is a hidden expense, so a boundary mistake changes the count.
            val kind = if (index < edges.size) 0 else random.nextInt(3)
            val draft = when (kind) {
                0 -> repo.draft(from, food, 100, date = date)
                1 -> income(from, salary, 100, date)
                else -> repo.transfer(from, wallets.first { it != from }, 100, date = date)
            }.copy(excludedFromStatistics = index < edges.size || random.nextBoolean())
            repo.save(draft) to draft
        }

        val ranges = listOf(
            november,
            DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1)),
            DateRange(LocalDate.of(2026, 11, 10), LocalDate.of(2026, 11, 11)),
            DateRange(LocalDate.of(2026, 1, 1), LocalDate.of(2027, 1, 1)),
        )
        var nonZero = 0
        for (range in ranges) {
            for (wallet in listOf<Long?>(null) + wallets) {
                val expected = saved.filter { (_, d) ->
                    d.excludedFromStatistics && d.type != TransactionType.TRANSFER &&
                        d.dateTime >= range.startMillis(repo.zone) &&
                        d.dateTime < range.endMillisExclusive(repo.zone) &&
                        (wallet == null || d.walletId == wallet)
                }.sortedWith(
                    compareByDescending<Pair<Long, TransactionDraft>> { it.second.dateTime }
                        .thenByDescending { it.first },
                ).map { it.first }
                val context = "$range, wallet $wallet"

                val listed = stats.hidden(range, repo.zone, wallet).first()
                assertEquals(context, expected, listed.map { it.transaction.id })
                assertEquals(
                    context, expected.size,
                    stats.hiddenCount(range, repo.zone, wallet).first(),
                )
                assertEquals(
                    context, expected.size,
                    stats.observe(range, repo.zone, wallet).first().hiddenCount,
                )
                // The history filter finds the same rows.
                val filtered = history(
                    TransactionFilter(
                        walletIds = setOfNotNull(wallet),
                        range = RangeSelection(
                            RangePreset.CUSTOM, range.start, range.endInclusive,
                        ),
                        hidden = HiddenFilter.ONLY_HIDDEN,
                    ),
                )
                assertEquals(context, expected, filtered)
                if (expected.isNotEmpty()) nonZero++
            }
        }
        assertTrue("only $nonZero combinations had hidden rows", nonZero >= 10)
    }

    @Test
    fun csvRoundTripPreservesFlag() = runBlocking {
        repo.populate()
        // One split expense and one income, leaving other expenses shown.
        val chosen = repo.db.backupDao().transactions()
            .filter { it.amount == 3_000L || it.type == TransactionType.INCOME }
        assertEquals(2, chosen.size)
        chosen.forEach { setHidden(it.id, true) }
        val balances = repo.balancesByName()
        val csv = export()

        val lines = csv.trimEnd().split("\r\n")
        assertEquals(HEADER.trim(), lines.first())
        // Both rows of the split carry the flag, as does the income.
        assertEquals(3, lines.count { it.endsWith(",1") })
        assertTrue(lines.drop(1).all { it.endsWith(",1") || it.endsWith(",0") })

        val preview = preview(csv)
        assertTrue(preview.parsed.errors.toString(), preview.canImport)
        assertEquals(0, preview.newCount)
        repo.csv.import(preview.parsed.transactions, ImportMode.REPLACE)
        assertEquals(balances, repo.balancesByName())
        assertEquals(csv, export())
        assertEquals(2, repo.db.backupDao().transactions().count { it.excludedFromStatistics })

        val other = TestRepositories()
        try {
            repo.db.walletDao().getAll().forEach { other.wallet(it.name, it.initialBalance) }
            val incoming = other.csv.preview(ByteArrayInputStream(csv.toByteArray()))
            other.csv.import(incoming.parsed.transactions, ImportMode.MERGE)
            assertEquals(balances, other.balancesByName())
            assertEquals(csv, export(other))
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
        assertTrue(stored.none { it.excludedFromStatistics })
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
            good.parsed.transactions.map { it.excludedFromStatistics },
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
            repo.db.backupDao().transactions().map { it.excludedFromStatistics }.sorted(),
        )
    }

    @Test
    fun backupRoundTripPreservesFlag() = runBlocking {
        repo.populate()
        val one = repo.db.backupDao().transactions()
            .first { it.type == TransactionType.EXPENSE }.id
        setHidden(one, true)
        val original = snapshot()
        val bytes = ByteArrayOutputStream().also { repo.backups.write(it) }.toByteArray()

        setHidden(one, false)
        repo.backups.restore(repo.backups.prepare(ByteArrayInputStream(bytes)).value()).value()

        assertEquals(original, snapshot())
        assertTrue(isHidden(one))
    }

    @Test
    fun preFlagBackupRestoresWithFalse() = runBlocking {
        // A hidden row that the restore must replace.
        hide(repo.draft(repo.wallet("Now", 100), repo.category("Food"), 1))
        val version1 = javaClass.classLoader!!.getResource("pre-debt-backup.json")!!.readText()
        assertTrue("excludedFromStatistics" !in version1)

        restore(version1)

        assertTrue(repo.db.backupDao().transactions().isNotEmpty())
        assertTrue(repo.db.backupDao().transactions().none { it.excludedFromStatistics })

        // Version 2, with savings buckets and no flag.
        val bank = repo.wallet("Spare", 10_000)
        repo.buckets.create(bank, "Emergency", 500).value()
        val data = snapshot()
        val balances = repo.balancesByName()
        val version2 = JSONObject(BackupFormat.encode(data, 0)).apply {
            put("version", 2)
            val rows = getJSONArray("transactions")
            for (i in 0 until rows.length()) {
                rows.getJSONObject(i).remove("excludedFromStatistics")
            }
        }.toString()
        repo.buckets.delete(data.savingsBuckets.single().id)
        val spending = data.categories.first { it.type == CategoryType.EXPENSE }.id
        repo.save(repo.draft(bank, spending, 100))
        setHidden(
            data.transactions.first { it.type == TransactionType.EXPENSE }.id,
            true,
        )

        restore(version2)

        assertEquals(data, snapshot())
        assertTrue(snapshot().transactions.none { it.excludedFromStatistics })
        assertEquals(balances, repo.balancesByName())

        // The current version must say it for every transaction.
        val missing = JSONObject(BackupFormat.encode(data, 0)).apply {
            getJSONArray("transactions").getJSONObject(0).remove("excludedFromStatistics")
        }.toString()
        assertTrue(prepare(missing) is Outcome.Failure)
    }

    @Test
    fun hiddenExpenseDoesNotConsumeSavingsBucket() = runBlocking {
        val bank = repo.wallet("Bank", 2_000_000, WalletType.BANK)
        val food = repo.category("Food")
        repo.buckets.create(bank, "Emergency", 1_000_000).value()
        val stored = repo.buckets.getForWallet(bank)
        suspend fun row() = repo.wallets.get(bank)!!

        val first = hide(repo.draft(bank, food, 300_000))

        assertEquals(stored, repo.buckets.getForWallet(bank))
        assertEquals(1_000_000, row().saved)
        assertEquals(0, row().overdrawn)
        assertEquals(700_000, repo.wallets.getAll().summary().available)

        // Past the unreserved money, the bucket itself is still untouched; only the part
        // the balance covers shrinks, exactly as for an expense that is shown.
        val second = hide(repo.draft(bank, food, 900_000))
        assertEquals(stored, repo.buckets.getForWallet(bank))
        assertEquals(800_000, row().saved)
        assertEquals(200_000, row().overdrawn)
        val whileHidden = row() to repo.wallets.getAll().summary()

        setHidden(first, false)
        setHidden(second, false)
        assertEquals(whileHidden, row() to repo.wallets.getAll().summary())
        assertEquals(stored, repo.buckets.getForWallet(bank))
    }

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
            dao.wallets(), dao.categories(), dao.tags(), dao.transactions(), dao.splits(),
            dao.splitTags(), dao.attachments(), dao.budgets(), dao.savingsBuckets(),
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
            "data/dao/SavingsBucketDao.kt",
            "data/repository/WalletRepository.kt",
            "data/repository/BudgetRepository.kt",
            "data/repository/SavingsBucketRepository.kt",
            "domain/money/WalletBalance.kt",
            "domain/money/Earmark.kt",
            "domain/usecase/BudgetMath.kt",
            "ui/screens/dashboard/DashboardViewModel.kt",
        )

        const val OLD_HEADER = "date,time,type,wallet,to_wallet,amount,fee,fee_payer," +
            "category,split_amount,split_note,tags,note\n"
        const val HEADER = "date,time,type,wallet,to_wallet,amount,fee,fee_payer," +
            "category,split_amount,split_note,tags,note,excluded_from_stats\n"
    }
}
