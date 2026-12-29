package com.pesobudget.app.ui.components

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Whether the person has chosen to hide money on screen. It lives in memory only: it is never
 * written to DataStore or saved state, so every cold start shows balances again. The app
 * container owns the one instance and points [com.pesobudget.app.domain.money.MoneyMask] at it.
 */
class BalanceVisibility {
    var hidden by mutableStateOf(false)
        private set

    fun toggle() {
        hidden = !hidden
    }
}
