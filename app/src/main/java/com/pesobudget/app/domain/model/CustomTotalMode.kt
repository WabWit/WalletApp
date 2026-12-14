package com.pesobudget.app.domain.model

/** How a custom total picks its wallets. Stored by name. */
enum class CustomTotalMode {
    /** Every wallet of the chosen types, including wallets created later. */
    BY_TYPE,

    /** Only the wallets that were chosen one by one. */
    BY_WALLET,
}
