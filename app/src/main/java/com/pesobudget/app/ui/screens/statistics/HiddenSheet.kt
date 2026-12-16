package com.pesobudget.app.ui.screens.statistics

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pesobudget.app.data.entity.SplitWithDetails
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.ui.components.AmountText
import com.pesobudget.app.ui.components.Formats
import com.pesobudget.app.ui.components.IconBadge
import com.pesobudget.app.ui.components.IconCatalog
import com.pesobudget.app.ui.theme.LocalStatusColors

/** One hidden split, with the transaction it belongs to. */
data class HiddenSplit(val transaction: TransactionWithDetails, val split: SplitWithDetails)

/** The hidden splits of these transactions, in the order the transactions come. */
fun List<TransactionWithDetails>.hiddenSplits(): List<HiddenSplit> = flatMap { item ->
    item.orderedSplits()
        .filter { it.split.excludedFromStatistics }
        .map { HiddenSplit(item, it) }
}

/**
 * The period's hidden splits, one row each, so two hidden splits of one transaction are two
 * rows. Each can be shown again on its own, or its transaction opened to edit.
 */
@Composable
fun HiddenSheet(
    items: List<HiddenSplit>,
    formats: Formats,
    onShow: (splitId: Long) -> Unit,
    onEdit: (transactionId: Long) -> Unit,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        LazyColumn(
            modifier = Modifier
                .navigationBarsPadding()
                .testTag("hidden_sheet"),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 16.dp),
        ) {
            item {
                Text(
                    "Hidden from statistics",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .padding(bottom = 8.dp)
                        .semantics { heading() },
                )
            }
            items(items, key = { it.split.split.id }) { item ->
                HiddenSplitRow(item, formats, onShow, onEdit)
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun HiddenSplitRow(
    item: HiddenSplit,
    formats: Formats,
    onShow: (Long) -> Unit,
    onEdit: (Long) -> Unit,
) {
    val transaction = item.transaction.transaction
    val split = item.split
    val category = split.category
    val note = split.split.note?.takeIf { it.isNotBlank() }
        ?: transaction.note?.takeIf { it.isNotBlank() }
    val wallet = item.transaction.wallet.name +
        if (item.transaction.wallet.isArchived) " (archived)" else ""
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp)
            .testTag("hidden_split_${split.split.id}"),
    ) {
        Row(
            modifier = Modifier.semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(IconCatalog.icon(category.icon), category.color)
            Column(Modifier.weight(1f)) {
                Text(note ?: category.name)
                // Without a note the category is already the title.
                if (note != null) Text(category.name, style = small, color = muted)
                Text(wallet, style = small, color = muted)
                Text(formats.dateOf(transaction.dateTime), style = small, color = muted)
                val colors = LocalStatusColors.current
                if (transaction.type == TransactionType.INCOME) {
                    AmountText(split.split.amount, color = colors.positive, showPlus = true)
                } else {
                    AmountText(-split.split.amount, color = colors.negative)
                }
            }
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(
                onClick = { onEdit(transaction.id) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Edit") }
            TextButton(
                onClick = { onShow(split.split.id) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Show in statistics") }
        }
    }
}
