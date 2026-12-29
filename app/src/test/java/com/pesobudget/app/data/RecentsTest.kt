package com.pesobudget.app.data

import com.pesobudget.app.data.repository.PresetInput
import com.pesobudget.app.data.repository.TransactionInput
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.usecase.Recency
import com.pesobudget.app.ui.screens.addedit.AddEditFlags
import com.pesobudget.app.ui.screens.addedit.AddEditUiState
import com.pesobudget.app.ui.screens.addedit.TransactionForm
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** Pickers put what was used last first; only saving a transaction counts as using. */
@RunWith(RobolectricTestRunner::class)
class RecentsTest {
    private lateinit var repo: TestRepositories

    @Before
    fun open() {
        repo = TestRepositories()
    }

    @After
    fun close() = repo.db.close()

    private val now get() = repo.time.nowMillis()

    private suspend fun walletUsed(id: Long) = repo.wallets.get(id)!!.wallet.lastUsedAt

    private suspend fun categoryUsed(id: Long) = repo.categories.get(id)!!.lastUsedAt

    private suspend fun tagUsed(id: Long) = repo.db.tagDao().getById(id)!!.lastUsedAt

    private suspend fun presetUsed(id: Long) = repo.presets.get(id)!!.preset.lastUsedAt

    @Test
    fun transactionSaveUpdatesWalletCategoryTagLastUsedAt() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 100_000)
        val food = repo.category("Food")
        val fare = repo.category("Fare")
        val lunch = repo.categories.addTag(food, "lunch").value()
        val dinner = repo.categories.addTag(food, "dinner").value()
        listOf(walletUsed(cash), walletUsed(bank), categoryUsed(food), categoryUsed(fare), tagUsed(lunch))
            .forEach { assertNull(it) }

        repo.save(repo.draft(cash, food, 1_000, tagIds = setOf(lunch)))

        assertEquals(now, walletUsed(cash))
        assertEquals(now, categoryUsed(food))
        assertEquals(now, tagUsed(lunch))
        // What the transaction did not touch stays "never used".
        assertNull(walletUsed(bank))
        assertNull(categoryUsed(fare))
        assertNull(tagUsed(dinner))
    }

    @Test
    fun saveCountsEverySplitsCategoryAndTagAndTheTransferWallets() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 100_000)
        val food = repo.category("Food")
        val fare = repo.category("Fare")
        val rice = repo.categories.addTag(food, "rice").value()
        val bus = repo.categories.addTag(fare, "bus").value()
        repo.save(
            repo.draft(cash, food, 3_000).copy(
                amount = 3_000,
                splits = listOf(
                    SplitDraft(food, 1_000, tagIds = setOf(rice)),
                    SplitDraft(fare, 2_000, tagIds = setOf(bus), walletId = bank),
                ),
            ),
        )
        assertEquals(now, walletUsed(cash))
        assertEquals(now, walletUsed(bank))
        assertEquals(now, categoryUsed(fare))
        assertEquals(now, tagUsed(rice))
        assertEquals(now, tagUsed(bus))
    }

    @Test
    fun anEditTouchesOnlyWhatItNewlyBringsIn() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val bank = repo.wallet("Bank", 100_000)
        val food = repo.category("Food")
        val id = repo.save(repo.draft(cash, food, 1_000))
        // Forget the first use so a later touch would show.
        repo.db.walletDao().markUsed(listOf(cash), 5)
        repo.db.categoryDao().markUsed(listOf(food), 5)

        // A new note changes none of the wallet, category or tags.
        repo.save(repo.draft(cash, food, 1_000, note = "edited"), id)
        assertEquals(5L, walletUsed(cash))
        assertEquals(5L, categoryUsed(food))

        // Moving it to another wallet touches that wallet only.
        repo.save(repo.draft(bank, food, 1_000, note = "edited"), id)
        assertEquals(now, walletUsed(bank))
        assertEquals(5L, walletUsed(cash))
        assertEquals(5L, categoryUsed(food))
    }

    @Test
    fun presetPickAndSaveUpdatesPresetLastUsedAt() = runBlocking {
        val cash = repo.wallet("Cash", 100_000)
        val food = repo.category("Food")
        val lunch = repo.presets.createPreset(
            PresetInput(
                "Lunch", TransactionType.EXPENSE, cash, amount = 500,
                splits = listOf(SplitDraft(food, 500)),
            ),
        ).value()
        val coffee = repo.presets.createPreset(
            PresetInput(
                "Coffee", TransactionType.EXPENSE, cash, amount = 100,
                splits = listOf(SplitDraft(food, 100)),
            ),
        ).value()
        assertNull(presetUsed(lunch))

        // Saving a transaction that was started from the preset marks it...
        repo.transactions.save(TransactionInput(draft = repo.draft(cash, food, 500), presetId = lunch)).value()

        assertEquals(now, presetUsed(lunch))
        // ...and no other preset.
        assertNull(presetUsed(coffee))
    }

    @Test
    fun presetIsNotMarkedWhenTheTransactionIsNotSaved() = runBlocking {
        val cash = repo.wallet("Cash")
        val food = repo.category("Food")
        val lunch = repo.presets.createPreset(
            PresetInput(
                "Lunch", TransactionType.EXPENSE, cash, amount = 500,
                splits = listOf(SplitDraft(food, 500)),
            ),
        ).value()
        // A transaction that fails validation changes nothing.
        val failed = repo.transactions.save(
            TransactionInput(draft = repo.draft(cash, food, 0), presetId = lunch),
        )
        assertEquals(true, failed is com.pesobudget.app.domain.model.Outcome.Failure)
        assertNull(presetUsed(lunch))
        assertNull(walletUsed(cash))
    }

    @Test
    fun pickersOrderByRecencyThenNameAlphabetical() = runBlocking {
        val zeta = repo.wallet("zeta")
        repo.wallet("Alpha")
        val mid = repo.wallet("Mid")
        repo.wallet("beta")
        repo.db.walletDao().markUsed(listOf(mid), 100)
        repo.db.walletDao().markUsed(listOf(zeta), 300)
        val state = state(TransactionType.EXPENSE)

        // Most recent first, then never used by name without regard to case.
        assertEquals(
            listOf("zeta", "Mid", "Alpha", "beta"),
            state.walletChoices(null).map { it.wallet.name },
        )

        val food = repo.category("food")
        repo.category("Bills")
        repo.category("Aaa")
        repo.db.categoryDao().markUsed(listOf(food), 50)
        assertEquals(
            listOf("food", "Aaa", "Bills"),
            state(TransactionType.EXPENSE).categoryChoices(null).map { it.category.name },
        )

        // Tags and presets use the same rule.
        val tagged = repo.categories.addTag(food, "b").value()
        val other = repo.categories.addTag(food, "A").value()
        val third = repo.categories.addTag(food, "c").value()
        repo.db.tagDao().markUsed(listOf(third), 9)
        val tags = repo.categories.observeAll().first().first { c -> c.category.id == food }.tags
        assertEquals(
            listOf("c", "A", "b"),
            Recency.order(tags, { it.lastUsedAt }, { it.name }).map { it.name },
        )
        assertEquals(listOf(tagged, other, third).toSet(), tags.map { it.id }.toSet())
    }

    @Test
    fun selectedItemStaysInRecencyPosition() = runBlocking {
        val a = repo.wallet("Alpha")
        val b = repo.wallet("Bravo")
        val c = repo.wallet("Charlie")
        repo.db.walletDao().markUsed(listOf(c), 10)
        val state = state(TransactionType.EXPENSE)

        val plain = state.walletChoices(null).map { it.wallet.id }
        // Selecting Bravo (never used) leaves the order as it was: no pinning to the top.
        assertEquals(plain, state.walletChoices(b).map { it.wallet.id })
        assertEquals(listOf(c, a, b), plain)
    }

    @Test
    fun noUseAtAllIsPlainAlphabeticalOrder() {
        val names = listOf("pear", "Apple", "banana")
        assertEquals(
            listOf("Apple", "banana", "pear"),
            Recency.order(names, { null }, { it }),
        )
    }

    private suspend fun state(type: TransactionType) = AddEditUiState(
        form = TransactionForm(type = type, dateTime = repo.at("2026-11-28T09:00")),
        isEditing = false,
        wallets = repo.wallets.getAll(),
        categories = repo.categories.observeAll().first(),
        original = null,
        flags = AddEditFlags(),
    )
}
