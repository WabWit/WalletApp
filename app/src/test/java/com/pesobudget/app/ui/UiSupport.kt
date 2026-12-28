package com.pesobudget.app.ui

import android.os.Looper
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.ComposeTestRule
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.pesobudget.app.AppContainer
import com.pesobudget.app.PesoBudgetApp
import com.pesobudget.app.data.entity.allSplitsHidden
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.data.repository.BudgetInput
import com.pesobudget.app.data.repository.CategoryInput
import com.pesobudget.app.data.repository.CustomTotalInput
import com.pesobudget.app.data.repository.PresetInput
import com.pesobudget.app.data.repository.TransactionInput
import com.pesobudget.app.data.repository.WalletInput
import com.pesobudget.app.data.value
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.CustomTotalMode
import com.pesobudget.app.domain.model.FeePayer
import com.pesobudget.app.domain.model.PeriodType
import com.pesobudget.app.domain.model.SplitDraft
import com.pesobudget.app.domain.model.TransactionDraft
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.model.WalletType
import com.pesobudget.app.ui.components.IconCatalog
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.robolectric.Shadows.shadowOf
import java.time.Duration
import java.time.LocalDate

/** A common small phone; layout problems show up here first. */
const val PHONE = "w360dp-h740dp-xhdpi"

private const val TIMEOUT_MILLIS = 20_000L

/** The running application's own container, so tests drive the real app. */
fun container(): AppContainer =
    ApplicationProvider.getApplicationContext<PesoBudgetApp>().container

/** Waits for the UI to catch up with database and preference work done off the main thread. */
fun ComposeTestRule.await(matcher: SemanticsMatcher, unmerged: Boolean = false) {
    try {
        waitUntil(TIMEOUT_MILLIS) {
            passTime()
            onAllNodes(matcher, unmerged).fetchSemanticsNodes().isNotEmpty()
        }
    } catch (e: Throwable) {
        throw AssertionError(
            "Never appeared: ${matcher.description}. On screen: ${textOnScreen()}",
            e,
        )
    }
}

fun ComposeTestRule.awaitGone(matcher: SemanticsMatcher, unmerged: Boolean = false) {
    waitUntil(TIMEOUT_MILLIS) {
        passTime()
        onAllNodes(matcher, unmerged).fetchSemanticsNodes().isEmpty()
    }
}

/** Robolectric's clock stands still unless told otherwise; delayed work needs it to move. */
private fun passTime() = shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(50))

fun ComposeTestRule.textOnScreen(): String =
    onAllNodes(SemanticsMatcher.keyIsDefined(SemanticsProperties.Text), useUnmergedTree = true)
        .fetchSemanticsNodes()
        .flatMap { it.config.getOrNull(SemanticsProperties.Text).orEmpty() }
        .joinToString(" | ") { it.text }

fun ComposeTestRule.awaitText(text: String) = await(hasText(text))

/** An amount identified by test tag; these sit inside merged rows. */
fun ComposeTestRule.awaitAmount(tag: String, text: String) =
    await(hasTestTag(tag) and hasText(text), unmerged = true)

fun button(text: String, substring: Boolean = false): SemanticsMatcher =
    hasText(text, substring = substring) and hasClickAction()

fun ComposeTestRule.tap(text: String) {
    await(button(text))
    onNode(button(text)).performClick()
}

fun ComposeTestRule.scrollAndTap(text: String) {
    await(button(text))
    onNode(button(text)).performScrollTo().performClick()
}

fun ComposeTestRule.tapDescribed(description: String, substring: Boolean = false) {
    val matcher = hasContentDescription(description, substring = substring)
    await(matcher)
    onNode(matcher).performClick()
}

fun ComposeTestRule.field(label: String) = onNode(hasSetTextAction() and hasText(label))

/** Opens a drop-down field and picks the option whose text starts with [option]. */
fun ComposeTestRule.choose(field: String, option: String) {
    scrollAndTap(field)
    await(button(option, substring = true))
    onNode(button(option, substring = true)).performClick()
}

/** Data created through the app's own repositories. */
object UiData {
    fun finishOnboarding() = runBlocking { container().preferences.setOnboardingDone(true) }

    fun wallet(name: String, initial: Long = 0, type: WalletType = WalletType.CASH): Long =
        runBlocking {
            container().wallets.create(
                WalletInput(name, type, initial, IconCatalog.colors.first(), "wallet"),
            ).value()
        }

    fun category(name: String, type: CategoryType = CategoryType.EXPENSE): Long = runBlocking {
        container().categories.create(
            CategoryInput(name, type, "category", IconCatalog.colors.last()),
        ).value()
    }

    fun tag(categoryId: Long, name: String): Long =
        runBlocking { container().categories.addTag(categoryId, name).value() }

    fun save(draft: TransactionDraft): Long =
        runBlocking { container().transactions.save(TransactionInput(draft = draft)).value() }

    fun expense(
        walletId: Long,
        categoryId: Long,
        amount: Long,
        note: String? = null,
        tagIds: Set<Long> = emptySet(),
        type: TransactionType = TransactionType.EXPENSE,
        hidden: Boolean = false,
        dateTime: Long = System.currentTimeMillis(),
    ): Long = save(
        TransactionDraft(
            type = type,
            dateTime = dateTime,
            walletId = walletId,
            amount = amount,
            note = note,
            splits = listOf(
                SplitDraft(categoryId, amount, tagIds = tagIds, excludedFromStatistics = hidden),
            ),
        ),
    )

    /** An expense or income split between categories; the amount is the sum of the splits. */
    fun splitTransaction(
        walletId: Long,
        type: TransactionType,
        note: String?,
        vararg splits: SplitDraft,
    ): Long = save(
        TransactionDraft(
            type = type,
            dateTime = System.currentTimeMillis(),
            walletId = walletId,
            amount = splits.sumOf { it.amount!! },
            note = note,
            splits = splits.toList(),
        ),
    )

    /** The ids of a transaction's splits, in the order entered. */
    fun splitIds(transactionId: Long): List<Long> = runBlocking {
        container().transactions.get(transactionId)!!.orderedSplits().map { it.split.id }
    }

    /** The hidden-from-statistics flag of each split, in the order entered. */
    fun splitFlags(transactionId: Long): List<Boolean> = runBlocking {
        container().transactions.get(transactionId)!!.orderedSplits()
            .map { it.split.excludedFromStatistics }
    }

    fun transfer(from: Long, to: Long, amount: Long, fee: Long = 0): Long = save(
        TransactionDraft(
            type = TransactionType.TRANSFER,
            dateTime = System.currentTimeMillis(),
            walletId = from,
            toWalletId = to,
            amount = amount,
            fee = fee,
        ),
    )

    fun customTotalByType(name: String, vararg types: WalletType): Long = runBlocking {
        container().customTotals.create(
            CustomTotalInput(name, CustomTotalMode.BY_TYPE, types = types.toSet()),
        ).value()
    }

    fun preset(
        name: String,
        type: TransactionType,
        walletId: Long,
        amount: Long,
        splits: List<SplitDraft> = emptyList(),
        toWalletId: Long? = null,
        fee: Long = 0,
        feePayer: FeePayer = FeePayer.SOURCE,
        note: String? = null,
    ): Long = runBlocking {
        container().presets.createPreset(
            PresetInput(
                name = name, type = type, walletId = walletId, toWalletId = toWalletId,
                amount = amount, feeAmount = fee, feePayer = feePayer, note = note,
                splits = splits,
            ),
        ).value()
    }

    /** A one-split expense preset. */
    fun simplePreset(name: String, walletId: Long, categoryId: Long, amount: Long = 100): Long =
        preset(
            name, TransactionType.EXPENSE, walletId, amount,
            splits = listOf(SplitDraft(categoryId, amount)),
        )

    fun presets() = runBlocking { container().presets.listPresets() }

    fun presetNames(): List<String> = presets().map { it.preset.name }

    fun archiveWallet(id: Long) = runBlocking { container().wallets.archive(id).value() }

    fun archiveCategory(id: Long) = runBlocking { container().categories.setArchived(id, true) }

    fun customTotalNames(): List<String> =
        runBlocking { container().customTotals.getAll().map { it.total.name } }

    fun monthlyBudget(categoryId: Long, amount: Long): Long = runBlocking {
        container().budgets.save(
            BudgetInput(
                categoryId = categoryId,
                amount = amount,
                periodType = PeriodType.MONTHLY,
                startDate = LocalDate.now().withDayOfMonth(1),
            ),
        ).value()
    }

    fun transactionCount(): Int = runBlocking { container().transactions.observeCount().first() }

    fun latest() = runBlocking { container().transactions.observeRecent(1).first().single() }

    /** Every split of the newest transaction is hidden from statistics. */
    fun latestHidden() = latest().allSplitsHidden

    fun walletNames(): List<String> =
        runBlocking { container().wallets.getAll().map { it.wallet.name } }

    fun balanceOf(walletId: Long): Long =
        runBlocking { container().wallets.get(walletId)!!.balance }

    fun categoryNames(): List<String> =
        runBlocking { container().categories.observeAll().first().map { it.category.name } }

    fun budgetCount(): Int = runBlocking { container().budgets.observeStatuses().first().size }
}
