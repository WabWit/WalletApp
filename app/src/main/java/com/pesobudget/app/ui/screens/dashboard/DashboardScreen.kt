package com.pesobudget.app.ui.screens.dashboard

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pesobudget.app.data.repository.WalletWithBalance
import com.pesobudget.app.domain.money.BalanceSummary
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.ui.components.AmountText
import com.pesobudget.app.ui.components.BudgetCard
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.LoadState
import com.pesobudget.app.ui.components.LoadStateContent
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.TransactionRow
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.theme.LocalStatusColors

data class DashboardActions(
    val setUp: () -> Unit,
    val addTransaction: () -> Unit,
    val editTransaction: (Long) -> Unit,
    val seeAllTransactions: () -> Unit,
    val createBudget: () -> Unit,
    val editBudget: (Long) -> Unit,
    val manageBudgets: () -> Unit,
    val openWallet: (Long) -> Unit,
    val openWallets: () -> Unit,
)

@Composable
fun DashboardScreen(actions: DashboardActions) {
    val viewModel = appViewModel { c, _ ->
        DashboardViewModel(c.wallets, c.budgets, c.transactions, c.preferences)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()

    ScreenScaffold(
        title = "Dashboard",
        actions = {
            // Not shown until the setting has been read, so it never flashes the wrong way.
            (state as? LoadState.Ready)?.let {
                CompactToggle(it.data.compact, viewModel::setCompact)
            }
        },
    ) { padding ->
        LoadStateContent(state, viewModel::retry, Modifier.padding(padding)) { data ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .testTag("dashboard"),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (data.hasWallets) {
                    // The warning is part of this item: a separate one inserted above would
                    // leave the list scrolled past it. It shows however compact the
                    // dashboard is.
                    item(key = "balances") { Available(data, actions) }
                    item(key = "wallets") {
                        WalletStrip(data.wallets, actions.openWallet, actions.openWallets)
                    }
                    if (!data.compact) {
                        item(key = "figures") { Figures(data) }
                        item(key = "safe") { SafeToSpendCard(data) }
                    }
                } else {
                    item(key = "setup") {
                        PromptCard {
                            EmptyState(
                                icon = Icons.Outlined.AccountBalanceWallet,
                                title = "No wallets yet",
                                message = "Add a wallet to see your balances. " +
                                    "All data stays on this device.",
                                actionLabel = "Set up",
                                onAction = actions.setUp,
                            )
                        }
                    }
                }

                if (!data.compact) budgets(data, actions)

                item(key = "recent_header") {
                    SectionTitle(
                        "Recent transactions",
                        action = "See all".takeIf { data.recent.isNotEmpty() },
                        onAction = actions.seeAllTransactions,
                    )
                }
                item(key = "recent") {
                    PromptCard {
                        if (data.recent.isEmpty()) {
                            EmptyState(
                                icon = Icons.AutoMirrored.Outlined.ReceiptLong,
                                title = "No transactions yet",
                                message = "Your latest activity will appear here.",
                                actionLabel = "Add transaction",
                                onAction = actions.addTransaction,
                            )
                        } else {
                            Column {
                                for (details in data.recent) {
                                    TransactionRow(
                                        details,
                                        Modifier.clickable(onClickLabel = "Edit") {
                                            actions.editTransaction(details.transaction.id)
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun LazyListScope.budgets(data: DashboardUiState, actions: DashboardActions) {
    item(key = "budget_header") {
        SectionTitle(
            "Budgets",
            action = "Manage".takeIf { data.hasAnyBudget },
            onAction = actions.manageBudgets,
        )
    }
    if (data.activeBudgets.isEmpty()) {
        item(key = "no_budgets") {
            PromptCard {
                EmptyState(
                    icon = Icons.Outlined.PieChart,
                    title = if (data.hasAnyBudget) {
                        "No active budgets"
                    } else {
                        "No budgets yet"
                    },
                    message = "Limit spending in a category and track it here.",
                    actionLabel = if (data.hasAnyBudget) {
                        "Manage budgets"
                    } else {
                        "Create budget"
                    },
                    onAction = if (data.hasAnyBudget) {
                        actions.manageBudgets
                    } else {
                        actions.createBudget
                    },
                )
            }
        }
    } else {
        items(data.activeBudgets, key = { "b${it.budget.id}" }) { status ->
            BudgetCard(
                status,
                Modifier
                    .clip(CardDefaults.shape)
                    .clickable(onClickLabel = "Edit budget") {
                        actions.editBudget(status.budget.id)
                    },
            )
        }
    }
}

@Composable
private fun CompactToggle(compact: Boolean, onChange: (Boolean) -> Unit) {
    IconButton(onClick = { onChange(!compact) }) {
        Icon(
            if (compact) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            contentDescription = if (compact) {
                "Show dashboard details"
            } else {
                "Hide dashboard details"
            },
        )
    }
}

/** What is to hand: the warning about spent savings, if any, and the available balance. */
@Composable
private fun Available(data: DashboardUiState, actions: DashboardActions) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (data.overspent.isNotEmpty()) OverspentBanner(data.overspent, actions)
        Column(Modifier.semantics(mergeDescendants = true) {}) {
            Text("Available balance", style = MaterialTheme.typography.titleMedium)
            AmountText(
                data.balances.available,
                style = MaterialTheme.typography.displayMedium,
                modifier = Modifier.testTag("available"),
            )
        }
    }
}

/** The totals behind the available balance, and where the savings figure comes from. */
@Composable
private fun Figures(data: DashboardUiState) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Figure("Savings", data.balances.savings, "savings")
            if (data.balances.hasDebtWallet) {
                val debt = data.balances.totalDebt
                Figure(
                    "Total debt",
                    debt,
                    "total_debt",
                    color = if (debt > 0) LocalStatusColors.current.liability else Color.Unspecified,
                )
            }
            Figure("Net worth", data.balances.netWorth, "net_worth")
        }
        savingsBreakdown(data.balances)?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("savings_breakdown"),
            )
        }
    }
}

/**
 * Where the savings figure comes from: `₱500.00 in savings wallets · ₱300.00 earmarked in
 * wallets`. A part that is zero is left out, and so is the line when both are.
 */
internal fun savingsBreakdown(balances: BalanceSummary): String? =
    listOfNotNull(
        "${Money.format(balances.savingsWallets)} in savings wallets"
            .takeIf { balances.savingsWallets != 0L },
        "${Money.format(balances.earmarked)} earmarked in wallets"
            .takeIf { balances.earmarked != 0L },
    ).takeIf { it.isNotEmpty() }?.joinToString(" · ")

/** One warning for savings that have been spent; it opens the wallet, or the wallets. */
@Composable
private fun OverspentBanner(overspent: List<WalletWithBalance>, actions: DashboardActions) {
    val first = overspent.first()
    val message = if (overspent.size == 1) {
        "You have spent ${Money.format(first.overdrawn)} of the money earmarked in " +
            "${first.wallet.name}."
    } else {
        "You have spent money earmarked in ${first.wallet.name} and " +
            "${overspent.size - 1} other ${if (overspent.size == 2) "wallet" else "wallets"}."
    }
    val open: () -> Unit = if (overspent.size == 1) {
        { actions.openWallet(first.wallet.id) }
    } else {
        actions.openWallets
    }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            contentColor = MaterialTheme.colorScheme.onErrorContainer,
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(CardDefaults.shape)
            .testTag("overspent_banner")
            .clickable(
                onClickLabel = if (overspent.size == 1) "Open wallet" else "Open wallets",
                onClick = open,
            ),
    ) {
        Column(
            Modifier
                .heightIn(min = 48.dp)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Savings spent", style = MaterialTheme.typography.titleSmall)
            Text(message)
        }
    }
}

@Composable
private fun Figure(label: String, centavos: Long, tag: String, color: Color = Color.Unspecified) {
    Column(Modifier.semantics(mergeDescendants = true) {}) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        AmountText(
            centavos,
            style = MaterialTheme.typography.titleLarge,
            color = color,
            modifier = Modifier.testTag(tag),
        )
    }
}

@Composable
private fun SafeToSpendCard(data: DashboardUiState) {
    val negative = data.safeToSpend < 0
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        ),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .padding(16.dp)
                .semantics(mergeDescendants = true) {},
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text("Safe to spend", style = MaterialTheme.typography.titleMedium)
            AmountText(
                data.safeToSpend,
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.testTag("safe_to_spend"),
            )
            if (negative) {
                Text(
                    "Negative: your budgets still reserve more than you have available.",
                    color = MaterialTheme.colorScheme.error,
                )
            }
            Text(
                "Available balance minus what is still unspent in your active budgets " +
                    "for their current periods.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun SectionTitle(title: String, action: String?, onAction: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            title,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (action != null) TextButton(onClick = onAction) { Text(action) }
    }
}

@Composable
private fun PromptCard(content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) { content() }
}
