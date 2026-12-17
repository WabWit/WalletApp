package com.pesobudget.app.ui.screens.presets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.DragHandle
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pesobudget.app.ui.components.ConfirmDialog
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.LoadStateContent
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.appViewModel

/** Settings → Presets: the saved presets, in the order the Add button's sheet shows them. */
@Composable
fun PresetsScreen(onBack: () -> Unit, onEdit: (Long) -> Unit, onAdd: () -> Unit) {
    val viewModel = appViewModel { c, _ -> PresetsViewModel(c.presets, c.wallets, c.categories) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }

    ScreenScaffold(
        title = "Presets",
        onBack = onBack,
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) {
                Icon(Icons.Outlined.Add, contentDescription = "Add preset")
            }
        },
    ) { padding ->
        LoadStateContent(state, viewModel::retry, Modifier.padding(padding)) { data ->
            if (data.items.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.BookmarkBorder,
                    title = "No presets yet",
                    message = "Save a transaction as a preset from the Add screen or History, " +
                        "or create one here. Long-press the Add button to use them.",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    actionLabel = "Create preset",
                    onAction = onAdd,
                )
            } else {
                PresetList(
                    items = data.items,
                    onEdit = onEdit,
                    onReorder = viewModel::reorder,
                    onDelete = { deleting = it },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                )
            }
            deleting?.let { id ->
                val item = data.items.firstOrNull { it.id == id }
                if (item == null) {
                    deleting = null
                } else {
                    ConfirmDialog(
                        title = "Delete preset?",
                        message = "“${item.name}” will be removed. Transactions made from it " +
                            "are not affected.",
                        confirmLabel = "Delete",
                        destructive = true,
                        onConfirm = {
                            viewModel.delete(id)
                            deleting = null
                        },
                        onDismiss = { deleting = null },
                    )
                }
            }
        }
    }
}

/**
 * The presets in their saved order. A row can be dragged by its handle, and the order is saved
 * when the finger lifts. Move up and Move down in each row's menu do the same without dragging.
 */
@Composable
private fun PresetList(
    items: List<PresetItem>,
    onEdit: (Long) -> Unit,
    onReorder: (List<Long>) -> Unit,
    onDelete: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val saved = items.map { it.id }
    // The order while dragging, until the saved order catches up.
    var pending by remember { mutableStateOf<List<Long>?>(null) }
    var dragId by remember { mutableStateOf<Long?>(null) }
    var dragOffset by remember { mutableFloatStateOf(0f) }
    var rowHeight by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(saved) { if (dragId == null) pending = null }

    val shown = pending ?: saved
    val byId = items.associateBy { it.id }

    fun swap(list: List<Long>, a: Int, b: Int): List<Long> =
        list.toMutableList().also { it[a] = list[b]; it[b] = list[a] }

    fun startDrag(id: Long) {
        dragId = id
        dragOffset = 0f
        pending = shown
    }

    fun drag(dy: Float) {
        val id = dragId ?: return
        dragOffset += dy
        val order = pending ?: saved
        val index = order.indexOf(id)
        if (rowHeight <= 0f || index < 0) return
        if (dragOffset > rowHeight / 2 && index < order.lastIndex) {
            pending = swap(order, index, index + 1)
            dragOffset -= rowHeight
        } else if (dragOffset < -rowHeight / 2 && index > 0) {
            pending = swap(order, index, index - 1)
            dragOffset += rowHeight
        }
    }

    fun endDrag() {
        dragId = null
        dragOffset = 0f
        val order = pending
        if (order != null && order != saved) onReorder(order)
    }

    fun move(id: Long, up: Boolean) {
        val index = saved.indexOf(id)
        val other = if (up) index - 1 else index + 1
        if (index >= 0 && other in saved.indices) onReorder(swap(saved, index, other))
    }

    Column(
        modifier
            .verticalScroll(rememberScrollState())
            .padding(PaddingValues(bottom = 96.dp)),
    ) {
        for ((index, id) in shown.withIndex()) {
            val item = byId[id] ?: continue
            key(id) {
                PresetRow(
                    item = item,
                    dragging = dragId == id,
                    dragOffset = if (dragId == id) dragOffset else 0f,
                    canMoveUp = index > 0,
                    canMoveDown = index < shown.lastIndex,
                    onHeight = { rowHeight = it },
                    onEdit = { onEdit(id) },
                    onMove = { up -> move(id, up) },
                    onDelete = { onDelete(id) },
                    onDragStart = { startDrag(id) },
                    onDrag = { drag(it) },
                    onDragEnd = { endDrag() },
                )
            }
        }
    }
}

@Composable
private fun PresetRow(
    item: PresetItem,
    dragging: Boolean,
    dragOffset: Float,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onHeight: (Float) -> Unit,
    onEdit: () -> Unit,
    onMove: (up: Boolean) -> Unit,
    onDelete: () -> Unit,
    onDragStart: () -> Unit,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val start by rememberUpdatedState(onDragStart)
    val drag by rememberUpdatedState(onDrag)
    val end by rememberUpdatedState(onDragEnd)
    Column(
        Modifier
            .onSizeChanged { onHeight(it.height.toFloat()) }
            .zIndex(if (dragging) 1f else 0f)
            .graphicsLayer { translationY = dragOffset },
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("preset_row_${item.id}")
                .clickable(onClickLabel = "Edit preset", onClick = onEdit)
                .padding(start = 4.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .pointerInput(item.id) {
                        detectDragGestures(
                            onDragStart = { start() },
                            onDrag = { change, amount ->
                                change.consume()
                                drag(amount.y)
                            },
                            onDragEnd = { end() },
                            onDragCancel = { end() },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Outlined.DragHandle,
                    contentDescription = "Reorder ${item.name}",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                item.type.presetIcon(),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(item.name, style = MaterialTheme.typography.bodyLarge)
                Text(
                    item.summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Outlined.MoreVert, contentDescription = "Options for ${item.name}")
                }
                DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                    @Composable
                    fun option(text: String, enabled: Boolean = true, action: () -> Unit) {
                        DropdownMenuItem(
                            text = { Text(text) },
                            enabled = enabled,
                            onClick = {
                                menu = false
                                action()
                            },
                        )
                    }
                    option("Edit", action = onEdit)
                    option("Move up", canMoveUp) { onMove(true) }
                    option("Move down", canMoveDown) { onMove(false) }
                    option("Delete", action = onDelete)
                }
            }
        }
        HorizontalDivider()
    }
}
