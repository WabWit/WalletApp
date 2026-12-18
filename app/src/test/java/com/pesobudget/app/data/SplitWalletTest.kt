package com.pesobudget.app.data

import com.pesobudget.app.data.TestData.ledgerEntries
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.data.entity.primaryWallet
import com.pesobudget.app.data.repository.BackupFormat
import com.pesobudget.app.data.repository.BudgetInput
import com.pesobudget.app.data.repository.CustomTotalInput
import com.pesobudget.app.data.repository.ImportMode
import com.pesobudget.app.data.repository.PresetInput
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.data.repository.TransactionInput
import com.pesobudget.app.domain.csv.CsvCodec
import com.pesobudget.app.domain.model.AppError
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.CustomTotalMode
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.model.walletOf
import com.pesobudget.app.domain.money.WalletBalance
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.usecase.ValidationError
import com.pesobudget.app.ui.screens.presets.HintField
import com.pesobudget.app.ui.screens.presets.presetPrefill
import com.pesobudget.app.ui.screens.addedit.SplitForm
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.random.Random

/** Each split of an expense or income has its own wallet. */
@RunWith(RobolectricTestRunner::class)
class SplitWalletTest {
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

    /** An expense or income taking [parts] (wallet to amount), one split each. */
    private fun across(
        type: TransactionType,
        category: Long,
        vararg parts: Pair<Long, Long>,
        hiddenLast: Boolean = false,
    ) = TransactionDraft(
        type = type,
        dateTime = repo.at("2026-11-28T09:00"),
        walletId = parts.first().first,
        amount = parts.sumOf { it.second },
        splits = parts.mapIndexed { index, (wallet, amount) ->
            SplitDraft(
                category, amount, walletId = wallet,
                excludedFromStatistics = hiddenLast && index == parts.lastIndex,
            )
        },
    )

    private suspend fun splitWalletNames(): List<List<String>> {
        val names = repo.wallets.getAll().associate { it.wallet.id to it.wallet.name }
        return repo.db.transactionDao().getAllDetails().map { details ->
            details.orderedSplits().map { names.getValue(it.split.walletId) }
        }
    }

    @Test
    fun singleSplitTransactionBehavesAsBefore() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        val id = repo.save(repo.draft(cash, food, 1_000))

        val saved = repo.transactions.get(id)!!
        // The wallet picked on the Add screen is carried by the one split.
        assertNull(saved.transaction.walletId)
        assertEquals(cash, saved.splits.single().split.walletId)
        assertEquals("Cash", saved.primaryWallet.name)
        assertEquals(99_000L, repo.balance(cash))

        repo.save(repo.draft(cash, food, 400), id)
        assertEquals(99_600L, repo.balance(cash))
        repo.transactions.delete(id).value()
        assertEquals(100_000L, repo.balance(cash))
    }

    @Test
    fun multiSplitIncomeAcrossWallets() = runBlocking {
        val bank = repo.wallet("Bank", 0, WalletType.BANK)
        val savings = repo.wallet("Ipon", 0, WalletType.SAVINGS)
        val stipend = repo.category("Stipend", CategoryType.INCOME)
        val id = repo.save(across(TransactionType.INCOME, stipend, bank to 6_000, savings to 2_000))

        assertEquals(6_000L, repo.balance(bank))
        assertEquals(2_000L, repo.balance(savings))
        val saved = repo.transactions.get(id)!!
        assertEquals(8_000L, saved.transaction.amount)
        assertNull(saved.transaction.walletId)
        assertEquals(listOf(bank, savings), saved.orderedSplits().map { it.split.walletId })
    }

    @Test
    fun expenseSplitAcrossWallets() = runBlocking {
        val cash = repo.wallet("Cash", 10_000)
        val bank = repo.wallet("Bank", 10_000, WalletType.BANK)
        val food = repo.category("Food")
        val id = repo.save(across(TransactionType.EXPENSE, food, cash to 3_000, bank to 2_000))

        assertEquals(7_000L, repo.balance(cash))
        assertEquals(8_000L, repo.balance(bank))

        // Moving one split to the other wallet moves only that part of the money.
        repo.save(across(TransactionType.EXPENSE, food, cash to 3_000, cash to 2_000), id)
        assertEquals(5_000L, repo.balance(cash))
        assertEquals(10_000L, repo.balance(bank))
        repo.transactions.delete(id).value()
        assertEquals(10_000L, repo.balance(cash))
    }

    @Test
    fun archivedSplitWalletRejected() = runBlocking {
        val cash = repo.wallet("Cash", 10_000)
        val old = repo.wallet("Old", 0)
        repo.wallets.archive(old).value()
        val food = repo.category("Food")

        val onlyOld = repo.transactions.save(
            TransactionInput(draft = across(TransactionType.EXPENSE, food, old to 100)),
        )
        assertTrue(onlyOld.error() is AppError.ArchivedWallet)
        // One archived split is enough, whatever the others do.
        val mixed = repo.transactions.save(
            TransactionInput(draft = across(TransactionType.EXPENSE, food, cash to 500, old to 100)),
        )
        assertTrue(mixed.error() is AppError.ArchivedWallet)
        assertEquals(0, repo.db.backupDao().transactions().size)
        assertEquals(10_000L, repo.balance(cash))
    }

    @Test
    fun transfersRemainSingleSourceAndDestination() = runBlocking {
        val bank = repo.wallet("Bank", 10_000, WalletType.BANK)
        val savings = repo.wallet("Ipon", 0, WalletType.SAVINGS)
        val id = repo.save(repo.transfer(bank, savings, 5_000, fee = 100))

        val saved = repo.transactions.get(id)!!
        assertEquals(bank, saved.transaction.walletId)
        assertEquals(savings, saved.transaction.toWalletId)
        assertTrue(saved.splits.isEmpty())
        assertEquals("Bank", saved.primaryWallet.name)
        assertEquals(4_900L, repo.balance(bank))
        assertEquals(5_000L, repo.balance(savings))
    }

    @Test
    fun statisticsWalletFilterIsPerSplit() = runBlocking {
        val cash = repo.wallet("Cash", 0)
        val bank = repo.wallet("Bank", 0, WalletType.BANK)
        val savings = repo.wallet("Ipon", 0, WalletType.SAVINGS)
        val food = repo.category("Food")
        val stipend = repo.category("Stipend", CategoryType.INCOME)
        repo.save(across(TransactionType.EXPENSE, food, cash to 3_000, bank to 2_000, hiddenLast = true))
        repo.save(across(TransactionType.INCOME, stipend, bank to 6_000, savings to 2_000))

        suspend fun shown(wallet: Long?): Pair<Long, Long> =
            stats.observe(november, repo.zone, wallet).first().totals.let { it.expense to it.income }
        assertEquals(3_000L to 0L, shown(cash))
        // The bank's 2,000 expense split is the hidden one, so only its income shows.
        assertEquals(0L to 6_000L, shown(bank))
        assertEquals(0L to 2_000L, shown(savings))
        assertEquals(3_000L to 8_000L, shown(null))

        assertEquals(0, stats.hiddenSplitCount(november, repo.zone, cash).first())
        assertEquals(1, stats.hiddenSplitCount(november, repo.zone, bank).first())
        assertEquals(1, stats.hiddenSplitCount(november, repo.zone, null).first())
        assertEquals(1, stats.hidden(november, repo.zone, bank).first().size)
        assertEquals(0, stats.hidden(november, repo.zone, cash).first().size)
    }

    @Test
    fun budgetsUnaffectedBySplitWallet() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 100_000, WalletType.BANK)
        val food = repo.category("Food")
        repo.budgets.save(
            BudgetInput(
                categoryId = food, amount = 50_000, periodType = PeriodType.MONTHLY,
                startDate = LocalDate.of(2026, 11, 1),
            ),
        ).value()
        repo.save(across(TransactionType.EXPENSE, food, cash to 3_000, bank to 2_000))

        // The budget counts the category's splits, whichever wallet each one came out of.
        assertEquals(5_000L, repo.budgets.observeStatuses().first().single().progress.spent)
        repo.save(repo.draft(bank, food, 1_000))
        assertEquals(6_000L, repo.budgets.observeStatuses().first().single().progress.spent)
    }

    @Test
    fun customTotalsReflectSplitWallets() = runBlocking {
        val cash = repo.wallet("Cash", 9_999)
        val bank = repo.wallet("Bank", 1_000, WalletType.BANK)
        val savings = repo.wallet("Ipon", 500, WalletType.SAVINGS)
        val stipend = repo.category("Stipend", CategoryType.INCOME)
        val total = repo.customTotals.create(
            CustomTotalInput(
                "Bank and savings", CustomTotalMode.BY_TYPE,
                types = setOf(WalletType.BANK, WalletType.SAVINGS),
            ),
        ).value()
        assertEquals(1_500L, repo.customTotals.totalValue(total))

        repo.save(across(TransactionType.INCOME, stipend, bank to 6_000, savings to 2_000))
        assertEquals(9_500L, repo.customTotals.totalValue(total))

        // Income that all lands outside those wallets does not count.
        repo.save(across(TransactionType.INCOME, stipend, cash to 700))
        assertEquals(9_500L, repo.customTotals.totalValue(total))
    }

    @Test
    fun backupRoundTripPreservesPerSplitWallets() = runBlocking {
        val cash = repo.wallet("Cash", 10_000)
        val bank = repo.wallet("Bank", 10_000, WalletType.BANK)
        val food = repo.category("Food")
        val salary = repo.category("Salary", CategoryType.INCOME)
        repo.save(across(TransactionType.EXPENSE, food, cash to 3_000, bank to 2_000))
        repo.save(across(TransactionType.INCOME, salary, bank to 600, cash to 400, bank to 50))
        repo.save(repo.transfer(cash, bank, 1_000))
        repo.presets.createPreset(
            PresetInput(
                "Split lunch", TransactionType.EXPENSE, cash, amount = 5_000,
                splits = listOf(
                    SplitDraft(food, 3_000, walletId = cash),
                    SplitDraft(food, 2_000, walletId = bank),
                ),
            ),
        ).value()
        val balances = repo.balancesByName()
        val before = repo.db.backupDao()
        val splits = before.splits()
        val transactions = before.transactions()
        val presetSplits = before.presetSplits()
        assertTrue(transactions.filter { it.type != TransactionType.TRANSFER }.all { it.walletId == null })

        val out = ByteArrayOutputStream().also { repo.backups.write(it) }.toByteArray()
        val fresh = TestRepositories()
        try {
            val prepared = fresh.backups.prepare(ByteArrayInputStream(out)).value()
            fresh.backups.restore(prepared).value()
            val after = fresh.db.backupDao()
            assertEquals(transactions, after.transactions())
            assertEquals(splits, after.splits())
            assertEquals(presetSplits, after.presetSplits())
            assertEquals(balances, fresh.balancesByName())
            assertEquals(
                listOf(listOf(cash, bank), listOf(bank, cash, bank)),
                after.splits().groupBy { it.transactionId }.values.map { rows -> rows.map { it.walletId } },
            )
        } finally {
            fresh.db.close()
        }
    }

    @Test
    fun restoreOlderBackupSetsSplitWalletToTransactionWallet() = runBlocking {
        val document = """
            {"format":"pesobudget-backup","version":6,"createdAt":1,
             "wallets":[
              {"id":1,"name":"Cash","type":"CASH","initialBalance":100000,"color":1,"icon":"wallet","isArchived":false,"sortOrder":0,"createdAt":0},
              {"id":2,"name":"Bank","type":"BANK","initialBalance":0,"color":1,"icon":"bank","isArchived":false,"sortOrder":1,"createdAt":0}],
             "categories":[{"id":1,"name":"Food","type":"EXPENSE","icon":"c","color":1,"isArchived":false,"sortOrder":0}],
             "tags":[],
             "transactions":[
              {"id":1,"type":"EXPENSE","dateTime":10,"walletId":2,"toWalletId":null,"amount":5000,"feeAmount":0,"feePayer":"SOURCE","note":null,"createdAt":1,"updatedAt":1},
              {"id":2,"type":"TRANSFER","dateTime":20,"walletId":1,"toWalletId":2,"amount":1000,"feeAmount":0,"feePayer":"SOURCE","note":null,"createdAt":1,"updatedAt":1}],
             "splits":[
              {"id":1,"transactionId":1,"categoryId":1,"amount":3000,"note":null,"sortOrder":0,"excludedFromStatistics":false},
              {"id":2,"transactionId":1,"categoryId":1,"amount":2000,"note":null,"sortOrder":1,"excludedFromStatistics":true}],
             "splitTags":[],"attachments":[],"budgets":[],"customTotals":[],
             "presets":[{"id":1,"name":"Lunch","type":"EXPENSE","walletId":2,"toWalletId":null,"amount":500,"feeAmount":0,"feePayer":"SOURCE","note":null,"sortOrder":0,"createdAt":1,"updatedAt":1,
               "splits":[{"id":1,"categoryId":1,"amount":300,"note":null,"excludedFromStatistics":false,"sortOrder":0,"tags":[]},
                         {"id":2,"categoryId":1,"amount":200,"note":null,"excludedFromStatistics":false,"sortOrder":1,"tags":[]}]}]}
        """.trimIndent()

        val (data, _) = BackupFormat.decode(document)
        // Every split takes the wallet its transaction had; the expense itself keeps none.
        assertEquals(listOf(2L, 2L), data.splits.map { it.walletId })
        assertEquals(listOf(null, 1L), data.transactions.map { it.walletId })
        assertEquals(listOf(2L, 2L), data.presets.single().splits.map { it.split.walletId })

        val zip = ByteArrayOutputStream().also { out ->
            ZipOutputStream(out).use {
                it.putNextEntry(ZipEntry("backup.json"))
                it.write(document.toByteArray())
                it.closeEntry()
            }
        }.toByteArray()
        repo.backups.restore(repo.backups.prepare(ByteArrayInputStream(zip)).value()).value()
        assertEquals(mapOf("Cash" to 99_000L, "Bank" to -4_000L), repo.balancesByName())
        assertEquals(listOf(2L, 2L), repo.db.backupDao().splits().map { it.walletId })
        assertEquals(listOf(2L, 2L), repo.db.backupDao().presetSplits().map { it.walletId })
        assertEquals(BackupFormat.VERSION, 7)
    }

    @Test
    fun csvRoundTripPreservesPerSplitWallets() = runBlocking {
        val cash = repo.wallet("Cash", 10_000)
        val bank = repo.wallet("Bank", 10_000, WalletType.BANK)
        val food = repo.category("Food")
        val salary = repo.category("Salary", CategoryType.INCOME)
        repo.save(across(TransactionType.EXPENSE, food, cash to 3_000, bank to 2_000))
        repo.save(across(TransactionType.INCOME, salary, bank to 600, cash to 400))
        repo.save(across(TransactionType.EXPENSE, food, bank to 1_000))
        repo.save(repo.transfer(cash, bank, 1_000, fee = 10))
        val balances = repo.balancesByName()
        val names = splitWalletNames()

        val csv = ByteArrayOutputStream().also { repo.csv.export(it) }.toString("UTF-8")
        val rows = csv.trim().split("\r\n").drop(1).map { it.split(",") }
        // The wallet column is each row's own split's wallet; a transfer's is its source.
        assertEquals(listOf("Cash", "Bank", "Bank", "Cash", "Bank", "Cash"), rows.map { it[3] })
        val preview = repo.csv.preview(ByteArrayInputStream(csv.toByteArray()))
        assertTrue(preview.parsed.errors.toString(), preview.canImport)
        assertEquals(4, preview.parsed.transactions.size)
        // The same file adds nothing on Merge: wallets are part of what makes a row the same.
        assertEquals(0, preview.newCount)

        repo.csv.import(preview.parsed.transactions, ImportMode.REPLACE)
        assertEquals(balances, repo.balancesByName())
        assertEquals(names, splitWalletNames())
        assertEquals(csv, ByteArrayOutputStream().also { repo.csv.export(it) }.toString("UTF-8"))

        // Into an empty device the wallets are created from the split rows.
        val fresh = TestRepositories()
        try {
            val parsed = fresh.csv.preview(ByteArrayInputStream(csv.toByteArray())).parsed
            fresh.csv.import(parsed.transactions, ImportMode.MERGE)
            val freshNames = fresh.db.transactionDao().getAllDetails().map { details ->
                details.orderedSplits().map { it.wallet.name }
            }
            assertEquals(names, freshNames)
        } finally {
            fresh.db.close()
        }
    }

    @Test
    fun olderCsvWithOneWalletOnEveryRowImportsCleanly() = runBlocking {
        val text = "date,time,type,wallet,to_wallet,amount,fee,fee_payer,category,split_amount," +
            "split_note,tags,note,excluded_from_stats\r\n" +
            "2026-11-01,09:00,EXPENSE,Cash,,50.00,,,Food,30.00,,,,0\r\n" +
            "2026-11-01,09:00,EXPENSE,cash,,50.00,,,Fun,20.00,,,,0\r\n"
        val parsed = CsvCodec.parse(text)
        assertTrue(parsed.errors.toString(), parsed.isValid)
        val transaction = parsed.transactions.single()
        assertEquals("Cash", transaction.wallet)
        // Rows that name the transaction's own wallet leave the split's wallet unsaid.
        assertEquals(listOf(null, null), transaction.splits.map { it.wallet })
        assertEquals(listOf("Cash", "Cash"), transaction.splits.map { transaction.walletOf(it) })

        repo.csv.import(parsed.transactions, ImportMode.MERGE)
        assertEquals(listOf(listOf("Cash", "Cash")), splitWalletNames())
    }

    @Test
    fun totalEqualsSumOfExistingDerivation() = runBlocking {
        val random = Random(7)
        val wallets = (0 until 5).map { repo.wallet("W$it", random.nextLong(0, 100_000)) }
        val food = repo.category("Food")
        val pay = repo.category("Pay", CategoryType.INCOME)
        repeat(300) {
            if (random.nextInt(3) == 0) {
                val from = wallets.random(random)
                val to = wallets.random(random)
                if (from != to) {
                    repo.save(
                        repo.transfer(
                            from, to, random.nextLong(1, 5_000), fee = random.nextLong(0, 90),
                            payer = FeePayer.entries.random(random),
                        ),
                    )
                }
            } else {
                val income = random.nextBoolean()
                val parts = List(random.nextInt(1, 4)) {
                    wallets.random(random) to random.nextLong(1, 5_000)
                }
                repo.save(
                    across(
                        if (income) TransactionType.INCOME else TransactionType.EXPENSE,
                        if (income) pay else food,
                        *parts.toTypedArray(),
                    ),
                )
            }
        }

        // Rebuilt by hand from the rows, with no help from the derivation under test.
        val transactions = repo.db.backupDao().transactions()
        val splits = repo.db.backupDao().splits().groupBy { it.transactionId }
        val entries = repo.db.ledgerEntries()
        for (wallet in repo.db.backupDao().wallets()) {
            var expected = wallet.initialBalance
            for (t in transactions) {
                when (t.type) {
                    TransactionType.INCOME ->
                        expected += splits[t.id].orEmpty().filter { it.walletId == wallet.id }.sumOf { it.amount }
                    TransactionType.EXPENSE ->
                        expected -= splits[t.id].orEmpty().filter { it.walletId == wallet.id }.sumOf { it.amount }
                    TransactionType.TRANSFER -> {
                        if (t.walletId == wallet.id) {
                            expected -= t.amount +
                                if (t.feePayer == FeePayer.SOURCE) t.feeAmount else 0
                        }
                        if (t.toWalletId == wallet.id) {
                            expected += t.amount -
                                if (t.feePayer == FeePayer.DESTINATION) t.feeAmount else 0
                        }
                    }
                }
            }
            assertEquals(wallet.name, expected, repo.balance(wallet.id))
            assertEquals(
                wallet.name, expected, WalletBalance.of(wallet.id, wallet.initialBalance, entries),
            )
        }
    }

    @Test
    fun splitWalletsSurviveAPresetRoundTrip() = runBlocking {
        val cash = repo.wallet("Cash", 10_000)
        val bank = repo.wallet("Bank", 10_000, WalletType.BANK)
        val food = repo.category("Food")
        val id = repo.presets.createPreset(
            PresetInput(
                "Split lunch", TransactionType.EXPENSE, cash, amount = 5_000,
                splits = listOf(
                    SplitDraft(food, 3_000),
                    SplitDraft(food, 2_000, walletId = bank),
                ),
            ),
        ).value()
        val preset = repo.presets.get(id)!!
        // A split that names no wallet takes the preset's.
        assertEquals(listOf(cash, bank), preset.orderedSplits().map { it.split.walletId })
        assertEquals(cash, preset.preset.walletId)

        // Saving a transaction as a preset copies each split's wallet.
        val txId = repo.save(across(TransactionType.EXPENSE, food, bank to 700, cash to 300))
        val copied = repo.presets.get(repo.presets.saveTransactionAsPreset(txId, "Copy").value())!!
        assertEquals(listOf(bank, cash), copied.orderedSplits().map { it.split.walletId })
        assertEquals(bank, copied.preset.walletId)

        // Starting from it fills each split's wallet; the form's wallet is the preset's.
        val wallets = repo.db.walletDao().getAll()
        val categories = repo.db.categoryDao().getAll()
        val prefill = presetPrefill(preset, wallets, categories, dateTime = 0)
        assertEquals(cash, prefill.form.walletId)
        assertEquals(listOf(null, bank), prefill.form.splits.map { it.walletId })
        assertEquals(listOf(cash, bank), prefill.form.toDraft().let { d -> d.splits.map { d.walletOf(it) } })

        // A wallet that only a preset's split uses cannot be deleted.
        val spare = repo.wallet("Spare", 0)
        val spareId = repo.presets.createPreset(
            PresetInput(
                "Spare split", TransactionType.EXPENSE, cash, amount = 5_000,
                splits = listOf(
                    SplitDraft(food, 3_000),
                    SplitDraft(food, 2_000, walletId = spare),
                ),
            ),
        ).value()
        assertTrue(repo.wallets.delete(spare).error() is AppError.UsedByPreset)

        // An archived split wallet is left to be chosen, and nothing takes its place.
        repo.wallets.archive(spare).value()
        val blanked = presetPrefill(
            repo.presets.get(spareId)!!, repo.db.walletDao().getAll(), categories, dateTime = 0,
        )
        assertEquals(listOf(null, SplitForm.NO_WALLET), blanked.form.splits.map { it.walletId })
        assertEquals(cash, blanked.form.walletId)
        assertEquals(listOf(HintField.WALLET), blanked.origin.hints.map { it.target })
        val errors = (
            repo.transactions.save(TransactionInput(draft = blanked.form.toDraft())).error()
                as AppError.Validation
            ).errors
        assertTrue(errors.toString(), ValidationError.WalletMissing in errors)
        // Only the transaction saved earlier is there: the refused one wrote nothing.
        assertEquals(1, repo.db.backupDao().transactions().size)
    }
}
