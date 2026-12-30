package com.pesobudget.app.ui.screens.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ArrowDropDown
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.InputChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.data.repository.TagBreakdown
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.money.MoneyExpression
import com.pesobudget.app.ui.components.Formats
import com.pesobudget.app.ui.components.MoneyField
import com.pesobudget.app.ui.components.MoneyRule
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.domain.model.StatsTypeFilter
import com.pesobudget.app.ui.components.AmountText
import com.pesobudget.app.ui.components.CappedFontScale
import com.pesobudget.app.ui.theme.LocalStatusColors
import com.pesobudget.app.ui.theme.tabularFigures

/**
 * The totals of what the filters let through, at the top of Statistics while any is set.
 * Everything here follows the same filters and hidden splits as the charts below it.
 */
@Composable
internal fun FilteredTotalCard(data: StatisticsUiState, onClear: () -> Unit) {
    val totals = data.statistics.totals
    val colors = LocalStatusColors.current
    val plain = MaterialTheme.colorScheme.onSurface
    ChartCard("Filtered total") {
        @Composable
        fun line(label: String, content: @Composable () -> Unit) {
            FlowRow(
                modifier = Modifier
                    .fillMaxWidth()
                    .semantics(mergeDescendants = true) {},
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(label)
                content()
            }
        }
        line("Total income") {
            AmountText(totals.income, Modifier.testTag("filtered_income"), color = colors.positive)
        }
        line("Total expense") {
            AmountText(totals.expense, Modifier.testTag("filtered_expense"), color = colors.negative)
        }
        line("Net") {
            AmountText(
                totals.net,
                Modifier.testTag("filtered_net"),
                color = if (totals.net < 0) colors.negative else plain,
            )
        }
        line("Matching splits") {
            Text(data.filteredSplitCount.toString(), Modifier.testTag("filtered_count"))
        }
        line("Hidden splits") {
            Text(data.statistics.hiddenSplitCount.toString(), Modifier.testTag("filtered_hidden"))
        }
        val muted = MaterialTheme.colorScheme.onSurfaceVariant
        val excluded = data.statistics.excluded
        Text(
            "Excluded by filter",
            style = MaterialTheme.typography.labelLarge,
            color = muted,
            modifier = Modifier.padding(top = 8.dp).semantics { heading() }.testTag("excluded_title"),
        )
        line("Income") {
            AmountText(excluded.income, Modifier.testTag("excluded_income"), color = muted)
        }
        line("Expense") {
            AmountText(excluded.expense, Modifier.testTag("excluded_expense"), color = muted)
        }
        line("Net") {
            AmountText(excluded.net, Modifier.testTag("excluded_net"), color = muted)
        }
        line("Splits") {
            Text(excluded.count.toString(), Modifier.testTag("excluded_count"), color = muted)
        }
        data.statistics.tagBreakdown?.let { TagBreakdownSection(it, muted) }
        TextButton(
            onClick = onClear,
            modifier = Modifier.heightIn(min = 48.dp).testTag("clear_filters_card"),
        ) { Text("Clear filters") }
    }
}

/** Per tag, for the splits the filters let through; shown only while a category filter is on. */
@Composable
private fun TagBreakdownSection(breakdown: TagBreakdown, muted: Color) {
    Text(
        "By tag",
        style = MaterialTheme.typography.labelLarge,
        color = muted,
        modifier = Modifier.padding(top = 8.dp).semantics { heading() }.testTag("by_tag_title"),
    )
    if (!breakdown.hasTags) {
        Text(
            "No tags in this view",
            style = MaterialTheme.typography.bodyMedium,
            color = muted,
            modifier = Modifier.testTag("by_tag_empty"),
        )
    }
    breakdown.lines.forEach { line ->
        Text(
            if (line.tagId == null) {
                "${TagBreakdown.UNTAGGED}: ${Money.format(line.total)}"
            } else {
                "Tag ${line.name}: ${Money.format(line.total)}"
            },
            style = MaterialTheme.typography.bodyMedium.tabularFigures(),
            modifier = Modifier
                .fillMaxWidth()
                .testTag(if (line.tagId == null) "by_tag_untagged" else "by_tag_${line.tagId}"),
        )
    }
}
