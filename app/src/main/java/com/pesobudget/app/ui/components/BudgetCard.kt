package com.pesobudget.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Card
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import com.pesobudget.app.data.repository.BudgetStatus
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.usecase.BudgetLevel
import com.pesobudget.app.ui.theme.LocalStatusColors
import com.pesobudget.app.ui.theme.StatusColors
import com.pesobudget.app.ui.theme.tabularFigures

/** The one mapping from budget level to color, used wherever a budget appears. */
fun StatusColors.of(level: BudgetLevel): Color = when (level) {
    BudgetLevel.NORMAL -> positive
    BudgetLevel.WARNING -> warning
    BudgetLevel.OVER -> negative
}

/** A budget's progress in its current period. [trailing] holds an optional menu. */
@Composable
fun BudgetCard(
    status: BudgetStatus,
    modifier: Modifier = Modifier,
    trailing: @Composable () -> Unit = {},
) {
    val progress = status.progress
    val color = LocalStatusColors.current.of(progress.level)
    val formats = rememberFormats()
    val inactive = !status.budget.isActive
    Card(modifier.fillMaxWidth()) {
        Column(
            Modifier.padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                IconBadge(IconCatalog.icon(status.category.icon), status.category.color)
                Column(Modifier.weight(1f)) {
                    Text(status.category.name, style = MaterialTheme.typography.titleMedium)
                    Text(
                        (if (inactive) "Inactive · " else "") + formats.range(status.period),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    "${progress.percent}%",
                    style = MaterialTheme.typography.titleMedium.tabularFigures(),
                    color = color,
                )
                trailing()
            }
            Column(
                Modifier.padding(end = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                // The bar repeats the percentage, so screen readers skip it.
                LinearProgressIndicator(
                    progress = { progress.percent.coerceIn(0, 100).toInt() / 100f },
                    color = color,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    gapSize = 0.dp,
                    drawStopIndicator = {},
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clearAndSetSemantics {},
                )
                Text(
                    "Spent ${Money.format(progress.spent)} of ${Money.format(progress.amount)}",
                    style = MaterialTheme.typography.bodyMedium.tabularFigures(),
                )
                Text(
                    if (progress.remaining >= 0) {
                        "${Money.format(progress.remaining)} left"
                    } else {
                        "${Money.format(-progress.remaining)} over budget"
                    },
                    style = MaterialTheme.typography.bodyMedium.tabularFigures(),
                    color = if (progress.remaining < 0) color else Color.Unspecified,
                )
            }
        }
    }
}
