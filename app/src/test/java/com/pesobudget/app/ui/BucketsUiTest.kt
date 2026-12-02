package com.pesobudget.app.ui

import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import com.pesobudget.app.MainActivity
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.domain.model.WalletType
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Savings bucket screens through the real activity, database and navigation. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class BucketsUiTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private fun openWalletEditor(name: String) {
        compose.tap("Settings")
        compose.scrollAndTap("Wallets")
        compose.tapDescribed("Options for $name")
        compose.tap("Edit")
        compose.awaitText("Edit wallet")
        compose.await(button("Save wallet"))
    }

    private fun backToWallets(name: String) {
        compose.tapDescribed("Back")
        compose.await(hasContentDescription("Options for $name"))
    }

    private fun backToDashboard() {
        compose.tapDescribed("Back")
        compose.await(button("Appearance"))
        compose.tap("Dashboard")
    }

    private fun fillBucket(name: String, amount: String) {
        compose.await(hasTestTag("bucket_name"))
        compose.onNodeWithTag("bucket_name").performTextReplacement(name)
        compose.onNodeWithTag("bucket_amount").performTextReplacement(amount)
    }

    private fun saveBucket() = compose.scrollAndTap("Save bucket")

    private fun save() = compose.onNodeWithTag("save").performClick()

    @Test
    fun createBucketReducesAvailableAndRaisesSavings() {
        val cash = UiData.wallet("Cash", 100_000)
        UiData.finishOnboarding()
        compose.awaitAmount("available", "₱1,000.00")
        compose.awaitAmount("savings", "₱0.00")

        openWalletEditor("Cash")
        compose.scrollAndTap("Add bucket")
        // The ceiling is in view above the amount it limits.
        compose.await(hasText("Wallet balance: ₱1,000.00"))
        compose.await(hasText("Earmarked in total: ₱0.00"))
        fillBucket("Emergency", "300")
        saveBucket()
        compose.awaitGone(hasTestTag("bucket_amount"))
        compose.await(button("Emergency", substring = true))
        compose.awaitText("Available in this wallet: ₱700.00 of ₱1,000.00")

        backToWallets("Cash")
        compose.awaitText("₱300.00 saved")
        backToDashboard()
        compose.awaitAmount("available", "₱700.00")
        compose.awaitAmount("savings", "₱300.00")

        // Setting money aside moves none: no transaction, and the balance is unchanged.
        assertEquals(listOf(30_000L), UiData.bucketAmounts(cash))
        assertEquals(100_000, UiData.balanceOf(cash))
        assertEquals(0, UiData.transactionCount())
    }

    @Test
    fun overEarmarkIsRejectedWithError() {
        val cash = UiData.wallet("Cash", 100_000)
        UiData.finishOnboarding()
        openWalletEditor("Cash")

        compose.scrollAndTap("Add bucket")
        fillBucket("Emergency", "1500")
        saveBucket()
        compose.awaitText("You can earmark at most ₱1,000.00 of this wallet.")
        assertEquals(emptyList<Long>(), UiData.bucketAmounts(cash))

        fillBucket("   ", "100")
        saveBucket()
        compose.awaitText("Enter a bucket name.")
        fillBucket("Emergency", "0")
        saveBucket()
        compose.awaitText("Enter an amount above zero.")

        fillBucket("Emergency", "600")
        saveBucket()
        compose.awaitGone(hasTestTag("bucket_amount"))
        assertEquals(listOf(60_000L), UiData.bucketAmounts(cash))

        // A name is unique in its wallet whatever its capitals, and the total has a ceiling.
        compose.scrollAndTap("Add bucket")
        compose.await(hasText("Earmarked in total: ₱600.00"))
        fillBucket("emergency", "100")
        saveBucket()
        compose.awaitText("This wallet already has a bucket named “Emergency”.")
        fillBucket("Rainy", "500")
        saveBucket()
        compose.awaitText("You can earmark at most ₱1,000.00 of this wallet.")
        fillBucket("Rainy", "400")
        saveBucket()
        compose.awaitGone(hasTestTag("bucket_amount"))
        assertEquals(listOf(60_000L, 40_000L), UiData.bucketAmounts(cash))
    }

    @Test
    fun bucketCannotBeCreatedOnSavingsOrDebtWallet() {
        UiData.wallet("Cash", 100_000)
        val ipon = UiData.wallet("Ipon", 50_000, WalletType.SAVINGS)
        val card = UiData.wallet("Card", -300_000, WalletType.DEBT)
        UiData.finishOnboarding()

        openWalletEditor("Ipon")
        compose.awaitText("Savings and debt wallets can’t have savings buckets.")
        compose.onNode(button("Add bucket")).assertDoesNotExist()
        backToWallets("Ipon")
        compose.tapDescribed("Options for Card")
        compose.tap("Edit")
        compose.awaitText("Edit wallet")
        compose.awaitText("Savings and debt wallets can’t have savings buckets.")
        compose.onNode(button("Add bucket")).assertDoesNotExist()

        // The repository refuses as well.
        for (id in listOf(ipon, card)) {
            val result = runBlocking { container().buckets.create(id, "Emergency", 100) }
            assertTrue(result is Outcome.Failure)
            assertEquals(emptyList<Long>(), UiData.bucketAmounts(id))
        }
    }

    @Test
    fun deleteBucketRestoresAvailable() {
        val cash = UiData.wallet("Cash", 100_000)
        UiData.bucket(cash, "Emergency", 30_000)
        UiData.finishOnboarding()
        compose.awaitAmount("available", "₱700.00")
        compose.awaitAmount("savings", "₱300.00")

        openWalletEditor("Cash")
        compose.await(button("Emergency", substring = true))
        compose.onNode(button("Emergency", substring = true)).performScrollTo().performClick()
        compose.await(hasTestTag("bucket_amount"))
        compose.scrollAndTap("Delete bucket")
        compose.awaitGone(hasTestTag("bucket_amount"))
        compose.awaitText("No savings buckets yet.")
        compose.awaitGone(button("Emergency", substring = true))

        backToWallets("Cash")
        compose.awaitGone(hasText("₱300.00 saved"))
        backToDashboard()
        compose.awaitAmount("available", "₱1,000.00")
        compose.awaitAmount("savings", "₱0.00")
        assertEquals(emptyList<Long>(), UiData.bucketAmounts(cash))
        assertEquals(100_000, UiData.balanceOf(cash))
    }

    @Test
    fun spendingIntoSavingsAsksOnceThenRecords() {
        // The first wallet is the one a new transaction starts with.
        UiData.wallet("Bank", 0, WalletType.BANK)
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.bucket(cash, "Emergency", 60_000)
        UiData.expense(cash, food, 30_000, note = "Kape")
        UiData.finishOnboarding()
        compose.awaitAmount("available", "₱100.00")

        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
        compose.onNodeWithTag("amount").performTextReplacement("200")
        // Available leads, the whole balance follows.
        compose.choose("Wallet", "Cash · ₱100.00 available of ₱700.00")
        compose.choose("Category", "Food")
        compose.onNodeWithTag("note").performScrollTo().performTextInput("Dinner")
        save()

        // ₱200.00 leaves ₱500.00, which is ₱100.00 short of what is set aside.
        compose.awaitText("Spend saved money?")
        compose.awaitText("This will spend ₱100.00 of your saved money. Continue?")
        assertEquals(1, UiData.transactionCount())
        compose.tap("Continue")
        compose.awaitAmount("savings", "₱500.00")
        compose.awaitAmount("available", "₱0.00")
        assertEquals(2, UiData.transactionCount())
        assertEquals(50_000, UiData.balanceOf(cash))

        // Editing it saves without asking again.
        compose.tap("History")
        compose.await(button("Dinner", substring = true))
        compose.onNode(button("Dinner", substring = true)).performClick()
        compose.awaitText("Edit transaction")
        compose.await(hasTestTag("amount"))
        compose.onNodeWithTag("amount").performTextReplacement("250")
        save()
        compose.await(hasTestTag("history_list"))
        assertEquals(2, UiData.transactionCount())
        assertEquals(45_000, UiData.balanceOf(cash))
    }

    @Test
    fun dashboardBreakdownLineMatchesFigures() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.bucket(cash, "Emergency", 30_000)
        UiData.finishOnboarding()

        // Only buckets: the other part is left out.
        compose.awaitAmount("savings", "₱300.00")
        compose.awaitText("₱300.00 earmarked in wallets")
        compose.onNode(hasText("savings wallets", substring = true)).assertDoesNotExist()
        compose.onNodeWithTag("overspent_banner").assertDoesNotExist()

        UiData.wallet("Ipon", 50_000, WalletType.SAVINGS)
        compose.awaitAmount("savings", "₱800.00")
        compose.awaitText("₱500.00 in savings wallets · ₱300.00 earmarked in wallets")

        // Spending leaves ₱200.00 of the ₱300.00 covered, and the dashboard says so.
        UiData.expense(cash, food, 80_000)
        compose.awaitAmount("savings", "₱700.00")
        compose.awaitText("₱500.00 in savings wallets · ₱200.00 earmarked in wallets")
        compose.awaitText("You have spent ₱100.00 of the money earmarked in Cash.")
        compose.onNodeWithTag("overspent_banner").performClick()
        compose.awaitText("Edit wallet")
        compose.awaitText("₱100.00 of your savings buckets is no longer covered by the balance.")
    }

    @Test
    fun archiveBlockedWhenBucketsExist() {
        val cash = UiData.wallet("Cash", 100_000)
        UiData.bucket(cash, "Emergency", 30_000)
        UiData.finishOnboarding()
        compose.tap("Settings")
        compose.scrollAndTap("Wallets")

        compose.tapDescribed("Options for Cash")
        compose.tap("Archive")
        compose.awaitText("Can’t archive yet")
        compose.awaitText("Clear this wallet's savings buckets first.")
        compose.tap("OK")
        compose.awaitGone(button("OK"))
        assertFalse(runBlocking { container().wallets.get(cash)!!.wallet.isArchived })

        // The wallet editor refuses in the same words.
        compose.tapDescribed("Options for Cash")
        compose.tap("Edit")
        compose.awaitText("Edit wallet")
        compose.scrollAndTap("Archive wallet")
        compose.awaitText("Clear this wallet's savings buckets first.")
        assertFalse(runBlocking { container().wallets.get(cash)!!.wallet.isArchived })
    }
}
