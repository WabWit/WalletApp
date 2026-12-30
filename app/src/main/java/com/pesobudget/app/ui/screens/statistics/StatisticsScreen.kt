package com.pesobudget.app.ui.screens.statistics

import com.pesobudget.app.ui.components.filters.FilterChipsRow
import com.pesobudget.app.ui.components.filters.FilterChoices
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.FilterAltOff
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.period.PeriodLabels
import com.pesobudget.app.domain.period.RangePreset
import java.time.YearMonth
import java.util.Locale
import com.pesobudget.app.domain.usecase.SplitSummary
import com.pesobudget.app.domain.usecase.TrendGranularity
import com.pesobudget.app.ui.components.AmountText
import com.pesobudget.app.ui.components.DateButton
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.Formats
import com.pesobudget.app.ui.components.LoadStateContent
import com.pesobudget.app.ui.components.LocalShowMessage
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.WalletBalanceText
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.rememberFormats
import com.pesobudget.app.ui.components.walletBalanceLabel
import com.pesobudget.app.ui.theme.LocalStatusColors

/** The chips; every other option is under "More periods". */
private val PRESETS = listOf(
    RangePreset.THIS_WEEK,
    RangePreset.THIS_MONTH,
    RangePreset.LAST_MONTH,
    RangePreset.LAST_3_MONTHS,
    RangePreset.THIS_YEAR,
    RangePreset.CUSTOM,
)

@Composable
fun StatisticsScreen(onEdit: (Long) -> Unit) {
    val viewModel = appViewModel { c, _ ->
        StatisticsViewModel(
            c.stats, c.wallets, c.transactions, c.time, c.budgets, c.preferences, c.categories,
        )
    }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val formats = rememberFormats()
    var showHidden by rememberSaveable { mutableStateOf(false) }

    val showMessage = LocalShowMessage.current
    LaunchedEffect(message) {
        message?.let {
            showMessage(it)
            viewModel.messageShown()
        }
    }

    ScreenScaffold("Statistics") { padding ->
        LoadStateContent(state, viewModel::retry, Modifier.padding(padding)) { data ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .testTag("statistics")
                    .padding(start = 16.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                if (data.hasActiveFilter) {
                    FilteredTotalCard(data, onClear = viewModel::clearFilters)
                }
                Filters(data, viewModel, formats) { showHidden = true }
                StatsSection("Overview", "section_overview")
                if (data.statFilter.isActiveBesidesPeriod && data.filteredSplitCount == 0) {
                    NoMatches(onClear = viewModel::clearFilters)
                    Summary(data, periodTotals = false)
                } else if (data.statistics.everythingHidden) {
                    // Empty charts would look like a period with nothing recorded in it.
                    EverythingHidden { showHidden = true }
                    Summary(data, periodTotals = false)
                } else {
                    Summary(data)
                    SummaryMetrics(data)
                    SavingsRateCard(data)
                    PreviousPeriodCard(data, formats)
                    StatsSection("Cash flow", "section_cashflow")
                    NetCashFlowCard(data, formats)
                    StatsSection("Income", "section_income")
                    IncomeCategories(data)
                    IncomeTrend(data, formats)
                    StatsSection("Expense", "section_expense")
                    Categories(data)
                    SpendingTrend(data, formats)
                }
                data.budgetHealth?.let {
                    StatsSection("Budgets", "section_budgets")
                    BudgetHealthCard(it)
                }
                StatsSection("Wallet comparison", "section_wallets")
                Balances(data)
                StatsSection("Net worth", "section_networth")
                NetWorthCard(data, formats)
            }
            val hiddenSplits = data.hidden.hiddenSplits()
            if (showHidden && hiddenSplits.isNotEmpty()) {
                HiddenSheet(
                    items = hiddenSplits,
                    formats = formats,
                    onShow = { splitId ->
                        showHidden = false
                        viewModel.showSplitInStatistics(splitId)
                    },
                    onEdit = { id ->
                        showHidden = false
                        onEdit(id)
                    },
                    onDismiss = { showHidden = false },
                )
            }
        }
    }
}

@Composable
private fun Filters(
    data: StatisticsUiState,
    viewModel: StatisticsViewModel,
    formats: Formats,
    onShowHidden: () -> Unit,
) {
    var choosing by rememberSaveable { mutableStateOf(false) }
    var pickingMonth by rememberSaveable { mutableStateOf(false) }
    var pickingYear by rememberSaveable { mutableStateOf(false) }
    val selection = data.filter.selection()
    val onChip = data.filter.preset in PRESETS
    val anchored = data.anchor != null
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (preset in PRESETS) {
                FilterChip(
                    selected = !anchored && data.filter.preset == preset,
                    enabled = !anchored,
                    onClick = { viewModel.setPreset(preset) },
                    label = { Text(PeriodLabels.optionName(preset)) },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
            FilterChip(
                selected = !anchored && !onChip,
                enabled = !anchored,
                onClick = { choosing = true },
                label = {
                    Text(
                        if (onChip) "More periods"
                        else PeriodLabels.short(selection, data.today, Locale.getDefault()),
                    )
                },
                trailingIcon = { Icon(Icons.Outlined.ArrowDropDown, contentDescription = null) },
                modifier = Modifier.heightIn(min = 48.dp).testTag("more_periods"),
            )
        }
        if (data.filter.preset == RangePreset.CUSTOM && !anchored) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DateButton(
                    date = data.range.start,
                    onDateChange = viewModel::setCustomStart,
                    description = "Start date",
                    modifier = Modifier.weight(1f),
                )
                DateButton(
                    date = data.range.endInclusive,
                    onDateChange = viewModel::setCustomEnd,
                    description = "End date",
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            data.periodLabel,
            modifier = Modifier.testTag("period_label"),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (anchored) {
            Text(
                "Using anchor range — clear to change date",
                modifier = Modifier.testTag("anchor_hint"),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val hidden = data.statistics.hiddenSplitCount
        if (hidden > 0) {
            AssistChip(
                onClick = onShowHidden,
                label = { Text("$hidden hidden") },
                leadingIcon = {
                    Icon(Icons.Outlined.VisibilityOff, contentDescription = null)
                },
                modifier = Modifier.heightIn(min = 48.dp),
            )
        }
    }
    FilterChipsRow(
        filter = data.statFilter,
        onChange = viewModel::edit,
        choices = FilterChoices(data.walletChoices.map { it.wallet }, data.categories),
        formats = formats,
        showAnchor = true,
        showSearch = true,
        showAmountRange = true,
        hasActiveFilter = data.hasActiveFilter,
        onClear = viewModel::clearFilters,
        anchorLabel = data.anchor?.label,
        anchorRows = viewModel.pickerRows,
        onAnchorSearch = viewModel::searchPicker,
    )
    if (choosing) {
        PeriodChooserDialog(
            current = data.filter.preset,
            onPick = { preset ->
                choosing = false
                when (preset) {
                    RangePreset.MONTH_PICKER -> pickingMonth = true
                    RangePreset.YEAR_PICKER -> pickingYear = true
                    else -> viewModel.setPreset(preset)
                }
            },
            onDismiss = { choosing = false },
        )
    }
    if (pickingMonth) {
        val picked = selection.takeIf { it.preset == RangePreset.MONTH_PICKER }
        MonthPickerDialog(
            initial = YearMonth.from(picked?.customStart ?: data.today),
            thisYear = data.today.year,
            onPick = {
                pickingMonth = false
                viewModel.setMonth(it)
            },
            onDismiss = { pickingMonth = false },
        )
    }
    if (pickingYear) {
        val picked = selection.takeIf { it.preset == RangePreset.YEAR_PICKER }
        YearPickerDialog(
            initial = (picked?.customStart ?: data.today).year,
            thisYear = data.today.year,
            onPick = {
                pickingYear = false
                viewModel.setYear(it)
            },
            onDismiss = { pickingYear = false },
        )
    }
}

/** The filters leave no visible split in the period; charts of nothing would only mislead. */
@Composable
private fun NoMatches(onClear: () -> Unit) {
    Card(Modifier.fillMaxWidth().testTag("filters_empty")) {
        EmptyState(
            icon = Icons.Outlined.FilterAltOff,
            title = "No splits match these filters",
            message = "Nothing in this period passes every filter you have set.",
            actionLabel = "Clear filters",
            onAction = onClear,
        )
    }
}

@Composable
private fun EverythingHidden(onShowHidden: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        EmptyState(
            icon = Icons.Outlined.VisibilityOff,
            title = "Everything in this period is hidden",
            message = "All of its income and expenses are hidden from statistics, " +
                "so there is nothing to total or chart.",
            actionLabel = "Show hidden",
            onAction = onShowHidden,
        )
    }
}

/**
 * The period's totals. Without [periodTotals] only the figures hiding cannot remove are
 * listed, and the card is left out if there are none.
 */
@Composable
private fun Summary(data: StatisticsUiState, periodTotals: Boolean = true) {
    val totals = data.statistics.totals
    val fees = periodTotals || totals.fees > 0
    if (!fees && !data.balances.hasDebtWallet) return
    val colors = LocalStatusColors.current
    ChartCard("Summary") {
        @Composable
        fun line(label: String, value: Long, tag: String, color: Color) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(label)
                AmountText(value, color = color, modifier = Modifier.testTag(tag))
            }
        }
        val plain = MaterialTheme.colorScheme.onSurface
        if (periodTotals) {
            line("Income", totals.income, "income", colors.positive)
            line("Expense", totals.expense, "expense", colors.negative)
            line("Net", totals.net, "net", if (totals.net < 0) colors.negative else plain)
        }
        if (fees) line("Transfer fees", totals.fees, "fees", plain)
        if (data.balances.hasDebtWallet) {
            val debt = data.balances.totalDebt
            line("Total debt now", debt, "stats_debt", if (debt > 0) colors.liability else plain)
        }
        if (fees) {
            Text(
                "Transfer fees are tracked separately and are not part of expense or budgets.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** A heading that groups the cards below it; shown whether or not they have anything to chart. */
@Composable
internal fun StatsSection(title: String, tag: String) {
    Text(
        title,
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .semantics { heading() }
            .testTag(tag),
    )
}

/**
 * Average per day, largest split and number of splits, for income and for expenses. They are
 * counted over the splits that Statistics shows, so a hidden split is in none of them.
 */
@Composable
private fun SummaryMetrics(data: StatisticsUiState) {
    val stats = data.statistics
    ChartCard("Averages and extremes") {
        MetricsRow("Income", "income", stats.incomeSummary)
        MetricsRow("Expense", "expense", stats.expenseSummary)
    }
}

@Composable
private fun MetricsRow(label: String, key: String, summary: SplitSummary) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            MetricChip("Avg ${Money.format(summary.perDay)}/day", "stat_${key}_avg")
            MetricChip("Largest ${Money.format(summary.largest)}", "stat_${key}_largest")
            val noun = if (summary.count == 1) "transaction" else "transactions"
            MetricChip("${summary.count} $noun", "stat_${key}_count")
        }
    }
}

/** Not a button: it only states a figure. */
@Composable
private fun MetricChip(text: String, tag: String) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag(tag),
        )
    }
}

@Composable
private fun IncomeCategories(data: StatisticsUiState) {
    ChartCard("Income by category") {
        val categories = data.statistics.incomeCategories
        if (categories.isEmpty()) {
            ChartEmpty("No income in this range")
        } else {
            val status = LocalStatusColors.current
            val scheme = MaterialTheme.colorScheme
            val colors = remember(categories.size, status, scheme) {
                StatsPalette.incomeSlices(
                    categories.size, status.positive, scheme.tertiary, scheme.background,
                )
            }
            CategoryDonut(categories, colors)
        }
    }
}

@Composable
private fun IncomeTrend(data: StatisticsUiState, formats: Formats) {
    val trend = data.statistics.incomeTrend
    val daily = trend.granularity == TrendGranularity.DAY
    ChartCard("Income trend") {
        if (trend.isEmpty) {
            ChartEmpty("No income to chart in this range")
        } else {
            val labels = trend.points.map {
                if (daily) formats.shortDay(it.start) else formats.month(it.start)
            }
            val peak = trend.points.maxBy { it.total }
            val peakLabel = labels[trend.points.indexOf(peak)]
            val summary = "Highest: ${Money.format(peak.total)} on $peakLabel"
            AmountBarChart(
                values = trend.points.map { it.total },
                labels = labels,
                maxLabels = if (daily) 5 else 4,
                description = "Income chart. $summary",
                color = StatsPalette.incomeBar(MaterialTheme.colorScheme),
            )
            Text(summary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Categories(data: StatisticsUiState) {
    ChartCard("Expenses by category") {
        if (data.statistics.categories.isEmpty()) {
            ChartEmpty("No expenses in this period.")
        } else {
            CategoryDonut(data.statistics.categories)
        }
    }
}

@Composable
private fun SpendingTrend(data: StatisticsUiState, formats: Formats) {
    val trend = data.statistics.trend
    val daily = trend.granularity == TrendGranularity.DAY
    ChartCard(if (daily) "Daily spending" else "Monthly spending") {
        if (trend.isEmpty) {
            ChartEmpty("No spending to chart in this period.")
        } else {
            val labels = trend.points.map {
                if (daily) formats.shortDay(it.start) else formats.month(it.start)
            }
            val peak = trend.points.maxBy { it.total }
            val peakLabel = labels[trend.points.indexOf(peak)]
            val summary = "Highest: ${Money.format(peak.total)} on $peakLabel"
            AmountBarChart(
                values = trend.points.map { it.total },
                labels = labels,
                maxLabels = if (daily) 5 else 4,
                description = "Spending chart. $summary",
                color = StatsPalette.expenseBar(MaterialTheme.colorScheme),
            )
            Text(summary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun Balances(data: StatisticsUiState) {
    ChartCard("Current wallet balances") {
        val wallets = data.comparison
        if (wallets.isEmpty()) {
            ChartEmpty(
                if (data.wallets.isNotEmpty()) {
                    "Archived wallets are not compared."
                } else {
                    "Add a wallet to compare balances."
                },
            )
        } else {
            AmountBarChart(
                values = wallets.map { it.balance },
                labels = wallets.map { shorten(it.wallet.name) },
                maxLabels = 4,
                description = "Wallet balance chart. " +
                    wallets.joinToString {
                        "${it.wallet.name} ${walletBalanceLabel(it.wallet.type, it.balance)}"
                    },
            )
            for (item in wallets) {
                FlowRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics(mergeDescendants = true) {},
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(item.wallet.name)
                    WalletBalanceText(item.wallet.type, item.balance)
                }
            }
        }
    }
}

/**
 * Net worth at the end of each day or month of the period, over every wallet. Only the period
 * applies; the filters above leave it alone, and the subtitle says so.
 */
@Composable
private fun NetWorthCard(data: StatisticsUiState, formats: Formats) {
    val netWorth = data.netWorth
    val trend = netWorth.trend
    val daily = trend.granularity == TrendGranularity.DAY
    ChartCard("Net worth") {
        Text(
            "All wallets · range only",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("networth_subtitle"),
        )
        if (netWorth.isEmpty) {
            ChartEmpty("No data in this range")
        } else {
            val labels = trend.points.map {
                if (daily) formats.shortDay(it.start) else formats.month(it.start)
            }
            val last = trend.points.last()
            val summary = "${Money.format(last.total)} at the end of ${labels.last()}"
            AmountBarChart(
                values = trend.points.map { it.total },
                labels = labels,
                maxLabels = if (daily) 5 else 4,
                description = "Net worth chart. $summary",
            )
            Text(summary, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.testTag("networth_summary"))
        }
    }
}

private fun shorten(name: String): String =
    if (name.length <= 10) name else name.take(9).trimEnd() + "…"

@Composable
internal fun ChartCard(title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() },
            )
            content()
        }
    }
}

@Composable
internal fun ChartEmpty(message: String) {
    Text(
        message,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 24.dp),
    )
}
