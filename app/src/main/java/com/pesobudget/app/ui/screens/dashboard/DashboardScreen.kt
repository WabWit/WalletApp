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
import androidx.compose.material.icons.outlined.UnfoldLess
import androidx.compose.material.icons.outlined.UnfoldMore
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pesobudget.app.ui.components.LocalAppContainer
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
    val manageCustomTotals: () -> Unit,
)

@Composable
fun DashboardScreen(actions: DashboardActions) {
    val viewModel = appViewModel { c, _ ->
        DashboardViewModel(c.wallets, c.budgets, c.transactions, c.preferences, c.customTotals)
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var openTotal by rememberSaveable { mutableStateOf<Long?>(null) }

    ScreenScaffold(
        title = "Dashboard",
        actions = {
            HideBalancesToggle()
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
                    item(key = "balances") { Available(data) }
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

                if (!data.compact) {
                    myTotals(data, actions, onOpen = { openTotal = it })
                    budgets(data, actions)
                }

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
            openTotal?.let { id ->
                val item = data.customTotals.firstOrNull { it.id == id }
                if (item == null) openTotal = null else TotalSheet(item) { openTotal = null }
            }
        }
    }
}

/** The custom totals that are switched on; nothing at all when there are none. */
private fun LazyListScope.myTotals(
    data: DashboardUiState,
    actions: DashboardActions,
    onOpen: (Long) -> Unit,
) {
    if (data.customTotals.isEmpty()) return
    item(key = "totals_header") {
        SectionTitle("My totals", action = "Manage", onAction = actions.manageCustomTotals)
    }
    items(data.customTotals, key = { "t${it.id}" }) { item ->
        TotalCard(item, onOpen = { onOpen(item.id) })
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
private fun HideBalancesToggle() {
    val balances = LocalAppContainer.current.balances
    IconButton(onClick = balances::toggle) {
        Icon(
            if (balances.hidden) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
            contentDescription = if (balances.hidden) "Show balances" else "Hide balances",
        )
    }
}

@Composable
private fun CompactToggle(compact: Boolean, onChange: (Boolean) -> Unit) {
    IconButton(onClick = { onChange(!compact) }) {
        Icon(
            // Not an eye: the eye next to it hides balances.
            if (compact) Icons.Outlined.UnfoldMore else Icons.Outlined.UnfoldLess,
            contentDescription = if (compact) {
                "Show dashboard details"
            } else {
                "Hide dashboard details"
            },
        )
    }
}

/** What is to hand: the available balance. */
@Composable
private fun Available(data: DashboardUiState) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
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

/** The totals behind the available balance. */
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
