package com.pesobudget.app.ui.screens.statistics

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.padding
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.usecase.BudgetHealth
import com.pesobudget.app.domain.usecase.PeriodChange
import com.pesobudget.app.domain.usecase.StatsMath
import com.pesobudget.app.domain.usecase.Trend
import com.pesobudget.app.domain.usecase.TrendGranularity
import com.pesobudget.app.ui.components.Formats
import com.pesobudget.app.ui.theme.LocalStatusColors

/** U+2212, so that a negative rate reads "−12%" and not a hyphen followed by a number. */
private const val MINUS = "\u2212"

/** The share of income that was not spent, from the same totals as the Summary. */
@Composable
internal fun SavingsRateCard(data: StatisticsUiState) {
    val totals = data.statistics.totals
    val rate = StatsMath.savingsRate(totals.income, totals.expense)
    val status = LocalStatusColors.current
    val (text, color) = when {
        rate == null -> "\u2014" to MaterialTheme.colorScheme.onSurfaceVariant
        rate < 0 -> "$MINUS${-rate}%" to status.liability
        else -> "$rate%" to status.positive
    }
    ChartCard("Savings rate") {
        Text(
            text,
            style = MaterialTheme.typography.headlineMedium,
            color = color,
            modifier = Modifier.testTag("savings_rate_value"),
        )
        Text(
            "Income minus expense, as a share of income",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Income and expense against the window of the same length just before the range. */
@Composable
internal fun PreviousPeriodCard(data: StatisticsUiState, formats: Formats) {
    val stats = data.statistics
    val status = LocalStatusColors.current
    ChartCard("Compared with the previous period") {
        Text(
            "Previous: ${formats.range(StatsMath.previousRange(data.range))}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("change_previous_range"),
        )
        ChangeRow(
            label = "Income",
            key = "income",
            current = stats.totals.income,
            change = StatsMath.change(stats.totals.income, stats.previousTotals.income),
            color = status.positive,
        )
        ChangeRow(
            label = "Expense",
            key = "expense",
            current = stats.totals.expense,
            change = StatsMath.change(stats.totals.expense, stats.previousTotals.expense),
            color = status.negative,
        )
    }
}

@Composable
private fun ChangeRow(label: String, key: String, current: Long, change: PeriodChange, color: Color) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                Money.format(current),
                style = MaterialTheme.typography.titleMedium,
                color = color,
                modifier = Modifier.testTag("change_${key}_value"),
            )
            Text(
                change.label,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("change_$key"),
            )
        }
    }
}

/** Income minus expense in every bucket of the trend charts; the subtitle is the range's net. */
@Composable
internal fun NetCashFlowCard(data: StatisticsUiState, formats: Formats) {
    val trend = data.statistics.netTrend
    ChartCard("Net cash flow") {
        Text(
            "Net ${Money.format(data.statistics.totals.net)}",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.testTag("cashflow_net"),
        )
        if (trend.isEmpty) {
            ChartEmpty("Nothing to show for this range")
        } else {
            val daily = trend.granularity == TrendGranularity.DAY
            val labels = trend.points.map {
                if (daily) formats.shortDay(it.start) else formats.month(it.start)
            }
            val best = trend.points.indices.maxBy { trend.points[it].total }
            val worst = trend.points.indices.minBy { trend.points[it].total }
            val summary = "Best: ${Money.format(trend.points[best].total)} on ${labels[best]}. " +
                "Worst: ${Money.format(trend.points[worst].total)} on ${labels[worst]}"
            NetBarChart(trend, labels, "Net cash flow chart. $summary")
            Text(summary, style = MaterialTheme.typography.bodyMedium)
        }
    }
}

/**
 * Bars above the zero line for a surplus and below it for a deficit, in the colors of income and
 * expense. All bars share one scale, so their heights can be compared.
 */
@Composable
private fun NetBarChart(trend: Trend, labels: List<String>, description: String) {
    val status = LocalStatusColors.current
    val axis = MaterialTheme.colorScheme.outlineVariant
    val values = trend.points.map { it.total }
    val up = maxOf(0L, values.max())
    val down = maxOf(0L, -values.min())
    Column(Modifier.fillMaxWidth()) {
        Canvas(
            Modifier
                .fillMaxWidth()
                .height(160.dp)
                .semantics { contentDescription = description }
                .testTag("cashflow_chart"),
        ) {
            val span = (up + down).toFloat()
            val zeroY = size.height * up / span
            val slot = size.width / values.size
            val barWidth = (slot * 0.7f).coerceAtLeast(1f)
            values.forEachIndexed { i, v ->
                if (v == 0L) return@forEachIndexed
                val barHeight = (size.height * kotlin.math.abs(v) / span).coerceAtLeast(1f)
                val left = slot * i + (slot - barWidth) / 2
                if (v > 0) {
                    drawRect(status.positive, Offset(left, zeroY - barHeight), Size(barWidth, barHeight))
                } else {
                    drawRect(status.negative, Offset(left, zeroY), Size(barWidth, barHeight))
                }
            }
            drawLine(axis, Offset(0f, zeroY), Offset(size.width, zeroY), strokeWidth = 1.dp.toPx())
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 4.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            val picks = listOf(0, labels.lastIndex / 2, labels.lastIndex).distinct()
            for (i in picks) {
                Text(
                    labels[i],
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** How many active budgets are on track, near their limit and over it, in their own periods. */
@Composable
internal fun BudgetHealthCard(health: BudgetHealth) {
    val status = LocalStatusColors.current
    ChartCard("Budget health") {
        Text(
            "Each budget in its current period, not the range above",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            HealthChip("${health.onTrack} on track", "budget_health_ontrack", status.positive)
            HealthChip("${health.warning} warning", "budget_health_warning", status.warning)
            HealthChip("${health.over} over", "budget_health_over", status.negative)
        }
    }
}

/** Not a button: it only states a count. */
@Composable
private fun HealthChip(text: String, tag: String, color: Color) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Text(
            text,
            style = MaterialTheme.typography.labelLarge,
            color = color,
            modifier = Modifier
                .padding(horizontal = 12.dp, vertical = 8.dp)
                .testTag(tag),
        )
    }
}
