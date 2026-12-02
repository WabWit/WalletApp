package com.pesobudget.app.ui

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextReplacement
import com.pesobudget.app.MainActivity
import com.pesobudget.app.data.repository.TransactionInput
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

/** Wide enough for every card in these tests to be built at once. */
private const val WIDE = "w1200dp-h800dp-xhdpi"

/** The dashboard's wallet cards through the real activity, database and screens. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class DashboardWalletsTest {
    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val strip = hasTestTag("wallet_strip")
    private val seeAll = hasContentDescription("See all wallets")
    private val anyCard =
        hasContentDescription("Wallet ", substring = true) and hasAnyAncestor(strip)

    private fun card(name: String, balance: String) =
        hasContentDescription("Wallet $name, balance $balance")

    /** What the cards built so far are called, from left to right. */
    private fun cardsLeftToRight(): List<String> = compose.onAllNodes(anyCard)
        .fetchSemanticsNodes()
        .sortedBy { it.positionInRoot.x }
        .map { it.config.getOrNull(SemanticsProperties.ContentDescription)!!.single() }

    @Test
    @Config(qualifiers = WIDE)
    fun stripListsAllNonArchivedWalletsInOrder() {
        val cash = UiData.wallet("Cash", 100)
        val bank = UiData.wallet("Bank", 200, WalletType.BANK)
        val savings = UiData.wallet("Ipon", 300, WalletType.SAVINGS)
        val old = UiData.wallet("Old")
        val gcash = UiData.wallet("GCash", 400, WalletType.E_WALLET)
        runBlocking {
            container().wallets.archive(old)
            // The order chosen in the wallet list, not the order of creation.
            container().wallets.reorder(listOf(gcash, savings, old, cash, bank))
        }
        UiData.finishOnboarding()

        compose.await(seeAll)
        val expected = listOf(
            "Wallet GCash, balance ₱4.00",
            "Wallet Ipon, balance ₱3.00",
            "Wallet Cash, balance ₱1.00",
            "Wallet Bank, balance ₱2.00",
        )
        assertEquals(expected, cardsLeftToRight())
        compose.onNode(hasContentDescription("Wallet Old", substring = true))
            .assertDoesNotExist()
        // "See all" comes after the last card.
        val last = compose.onNode(card("Bank", "₱2.00")).fetchSemanticsNode()
        val end = compose.onNode(seeAll).fetchSemanticsNode()
        assertTrue(end.positionInRoot.x > last.positionInRoot.x)

        // Archiving elsewhere takes the card away.
        val added = UiData.wallet("Spare")
        val spare = card("Spare", "₱0.00")
        compose.await(spare)
        runBlocking { container().wallets.archive(added) }
        compose.awaitGone(spare)
        assertEquals(expected, cardsLeftToRight())
    }

    @Test
    @Config(qualifiers = WIDE)
    fun chipLabelMatchesWalletType() {
        val cash = UiData.wallet("Cash", 100_000)
        UiData.wallet("Bank", 50_000, WalletType.BANK)
        UiData.wallet("Ipon", 70_000, WalletType.SAVINGS)
        UiData.wallet("Utang", -300_000, WalletType.DEBT)
        UiData.bucket(cash, "Emergency", 20_000)
        UiData.finishOnboarding()
        compose.await(seeAll)
        val saved = hasText("saved", substring = true)

        // Ordinary with savings buckets: the whole balance, and how much of it is saved.
        compose.onNode(card("Cash", "₱1,000.00"))
            .assert(hasText("Cash"))
            .assert(hasText("₱1,000.00"))
            .assert(hasText("₱200.00 saved"))
            .assert(hasStateDescription("₱200.00 saved"))
        // Without buckets: the balance alone.
        compose.onNode(card("Bank", "₱500.00"))
            .assert(hasText("₱500.00"))
            .assert(!saved)
            .assert(!hasText("Savings"))
        compose.onNode(card("Ipon", "₱700.00"))
            .assert(hasText("₱700.00"))
            .assert(hasText("Savings"))
            .assert(hasStateDescription("Savings"))
            .assert(!saved)
        compose.onNode(card("Utang", "Owe ₱3,000.00"))
            .assert(hasText("Owe ₱3,000.00"))
            .assert(!saved)

        // The wallet list marks the same wallet the same way.
        compose.tap("Settings")
        compose.scrollAndTap("Wallets")
        compose.await(hasContentDescription("Options for Cash"))
        compose.await(button("Cash", substring = true) and hasText("₱200.00 saved"))
        assertEquals(1, compose.onAllNodes(saved).fetchSemanticsNodes().size)
    }

    @Test
    fun tappingChipOpensWalletEditor() {
        UiData.wallet("Cash", 100_000)
        UiData.wallet("Bank", 50_000, WalletType.BANK)
        UiData.finishOnboarding()
        val bank = card("Bank", "₱500.00")
        compose.await(bank)

        compose.onNode(bank).performClick()
        compose.awaitText("Edit wallet")
        compose.awaitText("Current balance: ₱500.00")
        compose.await(button("Save wallet"))
        compose.tapDescribed("Back")
        compose.await(bank)
        compose.await(hasTestTag("available"), unmerged = true)

        // "See all" opens the wallet list, and Back returns here too.
        compose.onNodeWithTag("wallet_strip").performScrollToNode(seeAll)
        compose.onNode(seeAll).performClick()
        compose.await(hasContentDescription("Options for Bank"))
        compose.tapDescribed("Back")
        compose.await(strip)
        compose.await(hasTestTag("available"), unmerged = true)
    }

    @Test
    fun noStripWhenNoWallets() {
        UiData.finishOnboarding()
        compose.awaitText("No wallets yet")
        compose.onNode(strip).assertDoesNotExist()
        compose.onNode(seeAll).assertDoesNotExist()

        compose.onNode(hasContentDescription("Hide dashboard details")).performClick()
        compose.await(hasContentDescription("Show dashboard details"))
        compose.awaitText("No wallets yet")
        compose.onNode(strip).assertDoesNotExist()

        // An archived wallet alone does not bring it back.
        val old = UiData.wallet("Old")
        compose.await(strip)
        runBlocking { container().wallets.archive(old) }
        compose.awaitGone(strip)
        compose.awaitText("No wallets yet")
    }

    @Test
    fun stripVisibleInCompactMode() {
        UiData.wallet("Cash", 100_000)
        runBlocking { container().preferences.setDashboardCompact(true) }
        UiData.finishOnboarding()

        compose.await(hasContentDescription("Show dashboard details"))
        compose.await(card("Cash", "₱1,000.00"))
        compose.onNode(strip).assertExists()
        compose.onNode(hasText("Safe to spend")).assertDoesNotExist()

        compose.onNode(hasContentDescription("Show dashboard details")).performClick()
        compose.await(hasText("Safe to spend"))
        compose.onNode(card("Cash", "₱1,000.00")).assertExists()
    }

    @Test
    fun stripBalanceUpdatesAfterNewTransaction() {
        val cash = UiData.wallet("Cash", 100_000)
        val food = UiData.category("Food")
        UiData.finishOnboarding()
        compose.await(card("Cash", "₱1,000.00"))

        // Added through the editor.
        compose.tapDescribed("Add transaction")
        compose.await(hasTestTag("amount"))
        compose.onNodeWithTag("amount").performTextReplacement("240")
        compose.choose("Category", "Food")
        compose.onNodeWithTag("save").performClick()
        compose.await(card("Cash", "₱760.00"))

        // Edited and deleted while the dashboard is showing.
        val id = UiData.latest().transaction.id
        runBlocking {
            container().transactions.save(
                TransactionInput(
                    id = id,
                    draft = TransactionDraft(
                        type = TransactionType.EXPENSE,
                        dateTime = System.currentTimeMillis(),
                        walletId = cash,
                        amount = 90_000,
                        splits = listOf(SplitDraft(food, 90_000)),
                    ),
                ),
            )
        }
        compose.await(card("Cash", "₱100.00"))
        runBlocking { container().transactions.delete(id) }
        compose.await(card("Cash", "₱1,000.00"))
        compose.awaitGone(card("Cash", "₱100.00"))
    }

    @Test
    fun twoCardsAndPartOfAThirdFitANarrowScreen() {
        for (name in listOf("One", "Two", "Three", "Four")) {
            UiData.wallet(name, 123_456_789)
        }
        UiData.finishOnboarding()
        compose.await(card("One", "₱1,234,567.89"))

        val shown = compose.onAllNodes(anyCard)
            .fetchSemanticsNodes()
            .sortedBy { it.positionInRoot.x }
        assertTrue("only ${shown.size} cards are on screen", shown.size >= 3)
        val widths = shown.map { it.boundsInRoot.width to it.size.width.toFloat() }
        // The first two are whole; the third is cut off by the edge, showing there is more.
        for ((visible, full) in widths.take(2)) assertEquals(full, visible, 1f)
        val (visible, full) = widths[2]
        assertTrue("third card: $visible of $full", visible > 0 && visible < full - 1)
        // Equal sizes, so the row never changes height as it scrolls.
        assertEquals(1, shown.map { it.size }.distinct().size)
    }
}
