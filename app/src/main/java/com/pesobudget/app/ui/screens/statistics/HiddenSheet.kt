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
import com.pesobudget.app.data.entity.TransactionWithDetails
import com.pesobudget.app.data.entity.orderedSplits
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.ui.components.AmountText
import com.pesobudget.app.ui.components.Formats
import com.pesobudget.app.ui.components.IconBadge
import com.pesobudget.app.ui.components.IconCatalog
import com.pesobudget.app.ui.theme.LocalStatusColors

/** The period's hidden transactions, each of which can be shown again or opened to edit. */
@Composable
fun HiddenSheet(
    items: List<TransactionWithDetails>,
    formats: Formats,
    onShow: (Long) -> Unit,
    onEdit: (Long) -> Unit,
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
            items(items, key = { it.transaction.id }) { item ->
                HiddenTransaction(item, formats, onShow, onEdit)
                HorizontalDivider()
            }
        }
    }
}

@Composable
private fun HiddenTransaction(
    item: TransactionWithDetails,
    formats: Formats,
    onShow: (Long) -> Unit,
    onEdit: (Long) -> Unit,
) {
    val transaction = item.transaction
    val splits = item.orderedSplits()
    val categories = splits.map { it.category.name }.distinct().joinToString()
    val note = transaction.note?.takeIf { it.isNotBlank() }
    val wallet = item.wallet.name + if (item.wallet.isArchived) " (archived)" else ""
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    val small = MaterialTheme.typography.bodySmall

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
    ) {
        Row(
            modifier = Modifier.semantics(mergeDescendants = true) {},
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            splits.firstOrNull()?.category?.let {
                IconBadge(IconCatalog.icon(it.icon), it.color)
            }
            Column(Modifier.weight(1f)) {
                Text(note ?: categories)
                // Without a note the categories are already the title.
                if (note != null) Text(categories, style = small, color = muted)
                Text(wallet, style = small, color = muted)
                Text(formats.dateOf(transaction.dateTime), style = small, color = muted)
                val colors = LocalStatusColors.current
                if (transaction.type == TransactionType.INCOME) {
                    AmountText(transaction.amount, color = colors.positive, showPlus = true)
                } else {
                    AmountText(-transaction.amount, color = colors.negative)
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
                onClick = { onShow(transaction.id) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text("Show in statistics") }
        }
    }
}
