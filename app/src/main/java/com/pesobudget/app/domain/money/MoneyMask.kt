package com.pesobudget.app.domain.money

/**
 * Whether money is being kept out of sight. While it is, [Money.format] and [Money.formatAxis]
 * give [MASKED] instead of an amount. Only what is shown is masked: plain text for input, CSV and
 * backups ([Money.toPlain]) is never touched.
 *
 * The answer comes from the app's own state, which is read each time, so a screen that formats an
 * amount while composing redraws when it changes. Nothing is stored.
 */
object MoneyMask {
    /** What every hidden amount shows. */
    const val MASKED = "₱••••••"

    /** Set by the app container; nothing is hidden until then. */
    @Volatile
    var isHidden: () -> Boolean = { false }
}
