package com.pesobudget.app.domain.model

data class SplitDraft(
    val categoryId: Long? = null,
    val amount: Long? = null,
    val note: String? = null,
    val tagIds: Set<Long> = emptySet(),
    /** Left out of Statistics totals and charts; budgets and balances still count it. */
    val excludedFromStatistics: Boolean = false,
    /** This split's wallet; null means the draft's own [TransactionDraft.walletId]. */
    val walletId: Long? = null,
)

/**
 * Unsaved state of the Add/Edit screen. A null amount means missing or unreadable input.
 * [walletId] is a transfer's source. For an expense or income it is the wallet of every split
 * that does not name its own.
 */
data class TransactionDraft(
    val type: TransactionType,
    val dateTime: Long,
    val walletId: Long? = null,
    val toWalletId: Long? = null,
    val amount: Long? = null,
    val fee: Long? = 0,
    val feePayer: FeePayer = FeePayer.SOURCE,
    val note: String? = null,
    val splits: List<SplitDraft> = emptyList(),
)

/**
 * Only expenses and income have splits, and so only they can have something hidden from
 * Statistics. A transfer has none, so its fee is always counted.
 */
/** The wallet of [split]: its own, or else the draft's. */
fun TransactionDraft.walletOf(split: SplitDraft): Long? = split.walletId ?: walletId

val TransactionType.canBeHidden: Boolean get() = this != TransactionType.TRANSFER
