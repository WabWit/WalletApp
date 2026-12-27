package com.pesobudget.app.data

import com.pesobudget.app.domain.model.TransactionFilter
import com.pesobudget.app.data.repository.Statistics
import com.pesobudget.app.data.repository.StatsRepository
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.statisticsFilter
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.domain.period.DateRange
import com.pesobudget.app.domain.period.StatsWindow
import kotlinx.coroutines.flow.first
import java.time.LocalDate

/**
 * November 2026 is the range (the app's "now" in tests is 28 Nov 12:00) and October the window
 * before it. Amounts are centavos.
 *
 * November: Payday income 10,000 (cash, 3rd), Sandwich 3,000 food + lunch tag (cash, 5th),
 * 1,500 food with the split note "Coffee beans" (bank, 6th), Landlord 5,000 rent + monthly tag
 * (bank, 7th), Movie night 1,234 fun (cash, 9th), Concert 2,500 fun (cash, 20th).
 * October: Payday income 8,000 (3rd) and Pizza 2,000 food (5th).
 */
class StatFilterFixture(val repo: TestRepositories) {
    val stats = StatsRepository(repo.db)
    val november = DateRange(LocalDate.of(2026, 11, 1), LocalDate.of(2026, 12, 1))
    val october = DateRange(LocalDate.of(2026, 10, 1), LocalDate.of(2026, 11, 1))

    var cash = 0L
    var bank = 0L
    var salary = 0L
    var food = 0L
    var rent = 0L
    var fun_ = 0L
    var lunch = 0L
    var monthly = 0L

    var payday = 0L
    var sandwich = 0L
    var coffee = 0L
    var landlord = 0L
    var movie = 0L
    var concert = 0L

    suspend fun seed() {
        cash = repo.wallet("Cash", 100_000)
        bank = repo.wallet("Bank", 500_000, WalletType.BANK)
        salary = repo.category("Salary", CategoryType.INCOME)
        food = repo.category("Food")
        rent = repo.category("Rent")
        fun_ = repo.category("Fun")
        lunch = repo.categories.addTag(food, "lunch").value()
        monthly = repo.categories.addTag(rent, "monthly").value()

        payday = add(TransactionType.INCOME, "2026-11-03T09:00", salary, 10_000, cash, "Payday")
        sandwich = add(TransactionType.EXPENSE, "2026-11-05T09:00", food, 3_000, cash, "Sandwich", setOf(lunch))
        coffee = add(TransactionType.EXPENSE, "2026-11-06T09:00", food, 1_500, bank, null, splitNote = "Coffee beans")
        landlord = add(TransactionType.EXPENSE, "2026-11-07T09:00", rent, 5_000, bank, "Landlord", setOf(monthly))
        movie = add(TransactionType.EXPENSE, "2026-11-09T09:00", fun_, 1_234, cash, "Movie night")
        concert = add(TransactionType.EXPENSE, "2026-11-20T09:00", fun_, 2_500, cash, "Concert")
        add(TransactionType.INCOME, "2026-10-03T09:00", salary, 8_000, cash, "Payday")
        add(TransactionType.EXPENSE, "2026-10-05T09:00", food, 2_000, cash, "Pizza")
    }

    suspend fun add(
        type: TransactionType,
        date: String,
        category: Long,
        amount: Long,
        wallet: Long,
        note: String?,
        tags: Set<Long> = emptySet(),
        hidden: Boolean = false,
        splitNote: String? = null,
    ): Long = repo.save(
        TransactionDraft(
            type = type,
            dateTime = repo.at(date),
            walletId = wallet,
            amount = amount,
            note = note,
            splits = listOf(
                SplitDraft(category, amount, note = splitNote, tagIds = tags, excludedFromStatistics = hidden),
            ),
        ),
    )

    suspend fun statistics(filter: TransactionFilter = statisticsFilter()): Statistics =
        stats.observe(november, repo.zone, filter, october).first()

    suspend fun statistics(window: StatsWindow, filter: TransactionFilter = statisticsFilter()): Statistics =
        stats.observe(window, repo.zone, filter).first()

    fun day(d: Int): LocalDate = LocalDate.of(2026, 11, d)

    /** What each bar of the net cash flow chart adds up to, leaving out the empty days. */
    fun Statistics.nets() = netTrend.points.associate { it.start to it.total }.filterValues { it != 0L }
}
