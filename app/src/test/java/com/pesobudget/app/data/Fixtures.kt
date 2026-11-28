package com.pesobudget.app.data

import com.pesobudget.app.data.repository.AttachmentRef
import com.pesobudget.app.data.repository.BudgetInput
import com.pesobudget.app.data.repository.TransactionInput
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import java.time.LocalDate

const val RECEIPT = "receipts/receipt-1.jpg"
val RECEIPT_BYTES = ByteArray(2048) { (it % 251).toByte() }

/** A small ledger that uses every table, with awkward text and a receipt. */
suspend fun TestRepositories.populate() {
    val cash = wallet("Cash", 100_000)
    val bank = wallet("Bank, \"main\"", 500_000, WalletType.BANK)
    val savings = wallet("Ipon", 0, WalletType.SAVINGS)
    val food = category("Food")
    val bills = category("Bills")
    val salary = category("Salary", CategoryType.INCOME)
    val lunch = categories.addTag(food, "lunch").value()
    val power = categories.addTag(bills, "power").value()

    store.receiptsDir.mkdirs()
    store.file(RECEIPT).writeBytes(RECEIPT_BYTES)
    transactions.save(
        TransactionInput(
            draft = draft(
                cash, food, 12_345, note = "say \"hi\", then\nbye", tagIds = setOf(lunch),
            ),
            attachments = listOf(AttachmentRef(localPath = RECEIPT, mimeType = "image/jpeg")),
        ),
    ).value()
    save(
        draft(bank, food, 3_000, date = "2026-11-20T19:05").copy(
            splits = listOf(
                SplitDraft(food, 1_000, "rice", setOf(lunch)),
                SplitDraft(bills, 2_000, tagIds = setOf(power)),
            ),
        ),
    )
    save(
        draft(
            bank, salary, 200_000,
            type = TransactionType.INCOME,
            date = "2026-11-01T08:30:15.250",
        ),
    )
    save(transfer(bank, savings, 20_000, fee = 150))
    save(transfer(cash, bank, 5_000, fee = 25, payer = FeePayer.DESTINATION))
    budgets.save(
        BudgetInput(
            categoryId = food,
            amount = 50_000,
            periodType = PeriodType.CUSTOM,
            periodLengthDays = 10,
            startDate = LocalDate.of(2026, 11, 1),
        ),
    ).value()
}

suspend fun TestRepositories.balancesByName(): Map<String, Long> =
    wallets.getAll().associate { it.wallet.name to it.balance }
