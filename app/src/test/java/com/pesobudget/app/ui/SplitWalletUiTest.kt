package com.pesobudget.app.ui

import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextReplacement
import com.pesobudget.app.MainActivity
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A wallet for each split, through the real activity, database and screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class SplitWalletUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun openAddScreen() {
        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
    }

    private fun enterAmount(text: String) =
        compose.onNodeWithTag("amount").performTextReplacement(text)

    private fun splitAmount(index: Int, text: String) =
        compose.onNodeWithTag("split_amount_$index").performScrollTo().performTextReplacement(text)

    /** The drop-down with this tag shows [wallet]; the tag sits on a box around its field. */
    private fun assertWallet(tag: String, wallet: String) =
        compose.await(hasAnyAncestor(hasTestTag(tag)) and hasText(wallet, substring = true))

    /** Opens the drop-down with this tag and picks the option that starts with [option]. */
    private fun pick(tag: String, option: String) {
        compose.onNodeWithTag(tag).performScrollTo().performClick()
        compose.await(button(option, substring = true))
        compose.onNode(button(option, substring = true)).performClick()
    }

    private fun saveAndWait() {
        compose.onNodeWithTag("save").performClick()
        compose.awaitGone(hasTestTag("save"))
    }

    private fun incomeDraft(vararg splits: SplitDraft, wallet: Long, note: String) = TransactionDraft(
        type = TransactionType.INCOME,
        dateTime = System.currentTimeMillis(),
        walletId = wallet,
        amount = splits.sumOf { it.amount!! },
        note = note,
        splits = splits.toList(),
    )

    private fun splitWallets(transactionId: Long): List<Long> = runBlocking {
        container().transactions.get(transactionId)!!.orderedSplits().map { it.split.walletId }
    }

    @Test
    fun splitIncomeAcrossTwoWalletsPrefillsAndSaves() {
        val bank = UiData.wallet("Bank", 100_000, WalletType.BANK)
        val savings = UiData.wallet("Savings", 50_000, WalletType.SAVINGS)
        UiData.category("Salary", CategoryType.INCOME)
        UiData.category("Stipend", CategoryType.INCOME)
        UiData.finishOnboarding()
        openAddScreen()

        compose.scrollAndTap("Income")
        // The first wallet, Bank, is already picked.
        enterAmount("8000")
        compose.scrollAndTap("Split into categories")
        compose.await(hasTestTag("split_amount_1"))

        // Both splits start in the wallet picked before, and the top picker steps aside.
        compose.onNodeWithTag("wallet_summary").performScrollTo().assertTextContains("Bank")
        assertWallet("split_wallet_0", "Bank")
        assertWallet("split_wallet_1", "Bank")

        splitAmount(0, "6000")
        splitAmount(1, "2000")
        pick("split_category_0", "Salary")
        pick("split_category_1", "Stipend")
        pick("split_wallet_1", "Savings")
        assertWallet("split_wallet_0", "Bank")
        compose.onNodeWithTag("wallet_summary").performScrollTo().assertTextContains("Multiple wallets")

        // A third split follows the one before it.
        compose.scrollAndTap("Add split")
        compose.await(hasTestTag("split_wallet_2"))
        assertWallet("split_wallet_2", "Savings")
        compose.tapDescribed("Remove split 3")
        compose.awaitGone(hasTestTag("split_wallet_2"))
        compose.onNodeWithTag("save").assertIsEnabled()

        saveAndWait()

        val saved = UiData.latest()
        assertEquals(null, saved.transaction.walletId)
        assertEquals(listOf(bank, savings), splitWallets(saved.transaction.id))
        assertEquals(listOf(600_000L, 200_000L), saved.orderedSplits().map { it.split.amount })
        assertEquals(700_000, UiData.balanceOf(bank))
        assertEquals(250_000, UiData.balanceOf(savings))

        compose.tap("Statistics")
        compose.awaitAmount("income", "₱8,000.00")
    }

    @Test
    fun expenseSplitAcrossWalletsReducesBoth() {
        val cash = UiData.wallet("Cash", 100_000)
        val bank = UiData.wallet("Bank", 100_000, WalletType.BANK)
        UiData.category("Food")
        UiData.category("Fun")
        UiData.finishOnboarding()
        openAddScreen()

        // The first wallet, Cash, is already picked.
        enterAmount("50")
        compose.scrollAndTap("Split into categories")
        compose.await(hasTestTag("split_amount_1"))
        splitAmount(0, "30")
        splitAmount(1, "20")
        pick("split_category_0", "Food")
        pick("split_category_1", "Fun")
        pick("split_wallet_1", "Bank")
        saveAndWait()

        val saved = UiData.latest()
        assertEquals(listOf(cash, bank), splitWallets(saved.transaction.id))
        assertEquals(97_000, UiData.balanceOf(cash))
        assertEquals(98_000, UiData.balanceOf(bank))
    }

    @Test
    fun archivedSplitWalletBlocksSave() {
        val bank = UiData.wallet("Bank", 100_000, WalletType.BANK)
        val spare = UiData.wallet("Spare", 0)
        UiData.wallet("Cash", 0)
        val salary = UiData.category("Salary", CategoryType.INCOME)
        val stipend = UiData.category("Stipend", CategoryType.INCOME)
        val food = UiData.category("Food")
        UiData.save(
            incomeDraft(
                SplitDraft(salary, 600_000), SplitDraft(stipend, 200_000, walletId = spare),
                wallet = bank, note = "Payday",
            ),
        )
        // Spare is empty again, so it can be archived.
        UiData.expense(spare, food, 200_000)
        UiData.archiveWallet(spare)
        UiData.finishOnboarding()

        compose.tap("History")
        val row = button("Payday", substring = true)
        compose.await(row)
        compose.onNode(row).performClick()
        compose.awaitText("Edit transaction")
        compose.await(hasTestTag("split_wallet_1"))

        compose.onNodeWithTag("save").assertIsNotEnabled()
        compose.awaitText("This wallet is archived. Choose another.")
        compose.awaitText("A split uses an archived wallet. Choose another wallet, or unarchive it first.")
        // The archived wallet stays on its split as it is, but is not offered as a choice.
        compose.onNodeWithTag("split_wallet_1").performScrollTo().performClick()
        compose.await(button("Cash", substring = true))
        assertEquals(1, compose.onAllNodes(button("Spare", substring = true)).fetchSemanticsNodes().size)
        compose.onNode(button("Cash", substring = true)).performClick()

        // With every split in an open wallet the block is lifted. (Saving would still be
        // refused by the data layer, since the archived wallet's balance would change.)
        compose.awaitGone(hasText("This wallet is archived. Choose another."))
        compose.onNodeWithTag("save").assertIsEnabled()
        assertEquals(0, UiData.balanceOf(spare))
    }

    @Test
    fun historyShowsMultipleWalletsForSplitTransactions() {
        val bank = UiData.wallet("Bank", 100_000, WalletType.BANK)
        val savings = UiData.wallet("Savings", 0, WalletType.SAVINGS)
        val cash = UiData.wallet("Cash", 0)
        val salary = UiData.category("Salary", CategoryType.INCOME)
        val food = UiData.category("Food")
        UiData.save(
            incomeDraft(
                SplitDraft(salary, 600_000), SplitDraft(salary, 200_000, walletId = savings),
                wallet = bank, note = "Two wallets",
            ),
        )
        UiData.save(
            incomeDraft(
                SplitDraft(salary, 100_000), SplitDraft(salary, 100_000, walletId = savings),
                SplitDraft(salary, 100_000, walletId = cash),
                wallet = bank, note = "Three wallets",
            ),
        )
        UiData.save(
            incomeDraft(
                SplitDraft(salary, 100_000), SplitDraft(salary, 100_000),
                wallet = bank, note = "One wallet",
            ),
        )
        UiData.expense(bank, food, 1_000, note = "Single")
        UiData.transfer(bank, savings, 5_000)
        UiData.finishOnboarding()

        compose.tap("History")
        compose.await(hasText("Bank + Savings · 2 splits", substring = true))
        compose.await(hasText("Bank +2 · 3 splits", substring = true))
        compose.await(hasText("Bank · 2 splits", substring = true))
        compose.await(hasText("Bank → Savings", substring = true))
    }

    @Test
    fun statisticsWalletFilterIsPerSplit() {
        val bank = UiData.wallet("Bank", 100_000, WalletType.BANK)
        val savings = UiData.wallet("Savings", 0, WalletType.SAVINGS)
        val cash = UiData.wallet("Cash", 100_000)
        val salary = UiData.category("Salary", CategoryType.INCOME)
        val food = UiData.category("Food")
        // 8,000 of income, 6,000 of it to Bank and 2,000 to Savings.
        UiData.save(
            incomeDraft(
                SplitDraft(salary, 600_000), SplitDraft(salary, 200_000, walletId = savings),
                wallet = bank, note = "Payday",
            ),
        )
        // 50.00 of spending, 30.00 from Cash and 20.00 from Bank.
        UiData.save(
            TransactionDraft(
                type = TransactionType.EXPENSE,
                dateTime = System.currentTimeMillis(),
                walletId = cash,
                amount = 5_000,
                splits = listOf(SplitDraft(food, 3_000), SplitDraft(food, 2_000, walletId = bank)),
            ),
        )
        UiData.finishOnboarding()

        compose.tap("Statistics")
        compose.awaitAmount("income", "₱8,000.00")
        compose.awaitAmount("expense", "₱50.00")

        // Only the splits in Bank, not every transaction that touched it.
        compose.choose("Wallet", "Bank")
        compose.awaitAmount("income", "₱6,000.00")
        compose.awaitAmount("expense", "₱20.00")

        compose.choose("Wallet", "Savings")
        compose.awaitAmount("income", "₱2,000.00")

        compose.choose("Wallet", "Cash")
        compose.awaitAmount("expense", "₱30.00")
    }

    @Test
    fun transferHasNoSplitToggle() {
        UiData.wallet("Cash", 100_000)
        UiData.wallet("Bank", 100_000, WalletType.BANK)
        UiData.category("Food")
        UiData.finishOnboarding()
        openAddScreen()

        compose.scrollAndTap("Split into categories")
        compose.await(hasTestTag("split_amount_1"))
        compose.onNodeWithTag("wallet_summary").assertExists()

        compose.scrollAndTap("Transfer")
        compose.awaitGone(button("Add split"))
        compose.onAllNodes(button("Split into categories")).fetchSemanticsNodes().let {
            assertTrue(it.isEmpty())
        }
        compose.onAllNodes(hasTestTag("split_wallet_0")).fetchSemanticsNodes().let {
            assertTrue(it.isEmpty())
        }
        compose.onNodeWithTag("wallet_summary").assertDoesNotExist()
        // One source and one destination.
        compose.await(hasTestTag("From wallet"))
        compose.await(hasTestTag("To wallet"))
    }
}
