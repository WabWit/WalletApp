package com.pesobudget.app.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.domain.money.Earmark
import com.pesobudget.app.domain.money.Money

/**
 * How a wallet reads in a picker: `Bank · ₱10,000.00 available of ₱20,000.00` when savings
 * buckets set part of it aside, and `Bank · ₱20,000.00` otherwise.
 */
@Composable
fun walletChoiceStyled(item: WalletWithBalance): AnnotatedString {
    val wallet = item.wallet
    val balance = walletBalanceStyled(wallet.type, item.balance)
    return buildAnnotatedString {
        append("${wallet.name} · ")
        if (item.earmarked > 0 && Earmark.mayHold(wallet.type)) {
            append(Money.format(Earmark.available(wallet.type, item.balance, item.earmarked)))
            append(" available of ")
        }
        append(balance)
    }
}
