package com.pesobudget.app.domain.csv

import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.CsvSplit
import com.pesobudget.app.domain.model.CsvTransaction
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.money.LedgerEntry
import com.pesobudget.app.domain.money.WalletBalance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import kotlin.random.Random

class CsvRoundTripTest {
    private val wallets = listOf("Cash", "Bank, main", "GCash \"personal\"", "Ipon")
    private val initial = listOf(100_000L, -2_500L, 0L, 5_000_000L)
    private val header = CsvCodec.HEADER.joinToString(",")

    private fun balances(transactions: List<CsvTransaction>): List<Long> {
        val entries = transactions.map {
            LedgerEntry(
                it.type,
                wallets.indexOf(it.wallet).toLong(),
                it.toWallet?.let { name -> wallets.indexOf(name).toLong() },
                it.amount,
                it.fee,
                it.feePayer,
            )
        }
        return wallets.indices.map { WalletBalance.of(it.toLong(), initial[it], entries) }
    }

    private fun randomTransactions(count: Int, seed: Int): List<CsvTransaction> {
        val random = Random(seed)
        val base = LocalDateTime.of(2026, 1, 1, 0, 0)
        val texts = listOf(null, "lunch", "a, b", "say \"hi\"", "two\nlines", "  padded  ", "₱ ñ")
        return List(count) {
            val type = TransactionType.entries.random(random)
            val from = random.nextInt(wallets.size)
            // A coarse clock forces identical timestamps between neighbours.
            val time = base.plusMinutes(random.nextLong(40))
            if (type == TransactionType.TRANSFER) {
                val to = (from + 1 + random.nextInt(wallets.size - 1)) % wallets.size
                CsvTransaction(
                    time, type, wallets[from], wallets[to],
                    amount = random.nextLong(1, 100_000),
                    fee = random.nextLong(0, 2_000),
                    feePayer = FeePayer.entries.random(random),
                    note = texts.random(random),
                )
            } else {
                val splits = List(random.nextInt(1, 4)) {
                    CsvSplit(
                        category = listOf("Food", "Bills, utilities").random(random),
                        amount = random.nextLong(1, 3) * 100,
                        note = texts.random(random),
                        tags = listOf("work", "home").shuffled(random).take(random.nextInt(3)),
                        excludedFromStatistics = random.nextBoolean(),
                    )
                }
                CsvTransaction(
                    time, type, wallets[from],
                    amount = splits.sumOf { it.amount },
                    note = texts.random(random),
                    splits = splits,
                )
            }
        }
    }

    @Test
    fun roundTripPreservesEveryTransactionAndBalance() {
        for (seed in 0 until 50) {
            val original = randomTransactions(200, seed)
            val result = CsvCodec.parse(CsvCodec.export(original))
            assertEquals("seed $seed", emptyList<Any>(), result.errors)
            assertEquals("seed $seed", original, result.transactions)
            assertEquals("seed $seed", balances(original), balances(result.transactions))
        }
    }

    @Test
    fun identicalNeighboursStaySeparate() {
        val one = CsvTransaction(
            LocalDateTime.of(2026, 1, 1, 8, 0), TransactionType.EXPENSE, "Cash",
            amount = 100, splits = listOf(CsvSplit("Food", 100)),
        )
        assertEquals(listOf(one, one), CsvCodec.parse(CsvCodec.export(listOf(one, one))).transactions)
    }

    @Test
    fun headerOnlyFileIsValidAndEmpty() {
        val result = CsvCodec.parse(CsvCodec.export(emptyList()))
        assertTrue(result.isValid)
        assertTrue(result.transactions.isEmpty())
    }

    @Test
    fun wrongHeaderIsRejected() {
        val result = CsvCodec.parse("date,amount\n2026-01-01,5")
        assertEquals(1, result.errors.single().line)
        assertTrue(result.transactions.isEmpty())
    }

    @Test
    fun emptyFileIsRejected() {
        assertEquals(1, CsvCodec.parse("").errors.size)
    }

    @Test
    fun reportsEachBadRowWithItsLine() {
        val text = listOf(
            header,
            "2026-13-01,08:00,EXPENSE,Cash,,1.00,,,Food,1.00,,,,",
            "2026-01-01,08:00,EXPENSE,Cash,,1.001,,,Food,1.00,,,,",
            "2026-01-01,08:00,TRANSFER,Cash,cash,1.00,0,SOURCE,,,,,,",
            "2026-01-01,08:00,EXPENSE,Cash,,1.00,,,,1.00,,,,",
            "too,short",
        ).joinToString("\n")
        assertEquals(listOf(2, 3, 4, 5, 6), CsvCodec.parse(text).errors.map { it.line })
    }

    @Test
    fun splitSumMismatchIsAnError() {
        val short = "$header\n2026-01-01,08:00,EXPENSE,Cash,,10.00,,,Food,4.00,,,,"
        val over = "$header\n2026-01-01,08:00,EXPENSE,Cash,,10.00,,,Food,11.00,,,,"
        assertEquals(listOf(2), CsvCodec.parse(short).errors.map { it.line })
        assertEquals(listOf(2), CsvCodec.parse(over).errors.map { it.line })
    }

    @Test
    fun lineNumbersAccountForMultilineValues() {
        val text = "$header\n2026-01-01,08:00,EXPENSE,Cash,,1.00,,,Food,1.00,,,\"a\nb\",\nbad,row"
        assertEquals(listOf(4), CsvCodec.parse(text).errors.map { it.line })
    }

    @Test
    fun unterminatedQuoteIsAnError() {
        assertEquals(listOf(2), CsvCodec.parse("$header\n\"oops").errors.map { it.line })
    }

    @Test
    fun mergingOwnExportAddsNothing() {
        val data = randomTransactions(100, 7)
        val parsed = CsvCodec.parse(CsvCodec.export(data)).transactions
        assertTrue(CsvImportPlanner.newForMerge(data, parsed).isEmpty())
    }

    @Test
    fun mergeCountsDuplicates() {
        val one = randomTransactions(1, 3).single()
        assertEquals(listOf(one), CsvImportPlanner.newForMerge(listOf(one, one), listOf(one, one, one)))
    }

    @Test
    fun reportsMissingWalletsAndCategories() {
        val data = listOf(
            CsvTransaction(
                LocalDateTime.of(2026, 1, 1, 8, 0), TransactionType.INCOME, "cash",
                amount = 100, splits = listOf(CsvSplit("Food", 100)),
            ),
            CsvTransaction(
                LocalDateTime.of(2026, 1, 1, 9, 0), TransactionType.TRANSFER, "Cash", "Maya", 100,
            ),
        )
        val missing = CsvImportPlanner.missingReferences(
            data, listOf("Cash"), listOf(CsvCategoryRef(CategoryType.EXPENSE, "Food")),
        )
        assertEquals(listOf("Maya"), missing.wallets)
        assertEquals(listOf(CsvCategoryRef(CategoryType.INCOME, "Food")), missing.categories)
    }
}
