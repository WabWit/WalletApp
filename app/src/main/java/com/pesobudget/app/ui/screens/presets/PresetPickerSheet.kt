package com.pesobudget.app.ui.screens.presets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.RemoveCircleOutline
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.usecase.Recency
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.LocalAppContainer

fun TransactionType.presetIcon() = when (this) {
    TransactionType.EXPENSE -> Icons.Outlined.RemoveCircleOutline
    TransactionType.INCOME -> Icons.Outlined.AddCircleOutline
    TransactionType.TRANSFER -> Icons.Outlined.SwapHoriz
}

/**
 * The presets, in their saved order, to start a transaction from. Opened by a long press on
 * the Add button and by "Load preset…" on the Add screen.
 */
@Composable
fun PresetPickerSheet(
    onPick: (presetId: Long) -> Unit,
    onCreate: () -> Unit,
    onDismiss: () -> Unit,
) {
    val container = LocalAppContainer.current
    val flow = remember(container) {
        presetItemsFlow(container.presets, container.wallets, container.categories)
    }
    val items by flow.collectAsStateWithLifecycle(initialValue = null)
    // Read here, not only inside the sheet: its content is composed in a window of its own, and
    // reading the state in this function makes the whole sheet recompose when the list arrives.
    val list = items

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(
            Modifier
                .navigationBarsPadding()
                .testTag("preset_sheet"),
        ) {
            Text(
                "Presets",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier
                    .padding(start = 16.dp, end = 16.dp, bottom = 8.dp)
                    .semantics { heading() },
            )
            when {
                list == null -> Unit
                list.isEmpty() -> EmptyState(
                    icon = Icons.Outlined.BookmarkBorder,
                    title = "No presets yet",
                    message = "Save one from the Add screen, or create it in Settings → Presets",
                    actionLabel = "Create preset",
                    onAction = onCreate,
                )
                else -> LazyColumn {
                    // Recently used first here; Settings → Presets keeps the order set by hand.
                    items(Recency.order(list, { it.lastUsedAt }, { it.name }), key = { it.id }) { item ->
                        ListItem(
                            headlineContent = { Text(item.name) },
                            supportingContent = { Text(item.summary) },
                            leadingContent = {
                                Icon(item.type.presetIcon(), contentDescription = null)
                            },
                            modifier = Modifier
                                .testTag("preset_${item.id}")
                                .clickable { onPick(item.id) },
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}
