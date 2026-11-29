package com.pesobudget.app.ui.screens.settings.categories

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.pesobudget.app.data.entity.CategoryWithTags
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.ui.components.ConfirmDialog
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.IconBadge
import com.pesobudget.app.ui.components.IconCatalog
import com.pesobudget.app.ui.components.LoadState
import com.pesobudget.app.ui.components.LoadStateContent
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.collectImmediately

@Composable
fun CategoriesScreen(
    onBack: () -> Unit,
    onEdit: (Long) -> Unit,
    onAdd: (CategoryType) -> Unit,
) {
    val viewModel = appViewModel { c, handle -> CategoriesViewModel(handle, c.categories) }
    val state by viewModel.state.collectImmediately()
    val currentType = (state as? LoadState.Ready)?.data?.type ?: CategoryType.EXPENSE

    ScreenScaffold(
        title = "Categories",
        onBack = onBack,
        floatingActionButton = {
            FloatingActionButton(onClick = { onAdd(currentType) }) {
                Icon(Icons.Outlined.Add, contentDescription = "Add category")
            }
        },
    ) { padding ->
        LoadStateContent(state, viewModel::retry, Modifier.padding(padding)) { data ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .consumeWindowInsets(padding)
                    .imePadding(),
            ) {
                TabRow(selectedTabIndex = data.type.ordinal) {
                    for (type in CategoryType.entries) {
                        Tab(
                            selected = data.type == type,
                            onClick = { viewModel.setType(type) },
                            text = {
                                Text(if (type == CategoryType.EXPENSE) "Expense" else "Income")
                            },
                        )
                    }
                }
                if (data.categories.isEmpty() && data.archivedCount == 0) {
                    EmptyState(
                        icon = Icons.Outlined.Category,
                        title = "No categories yet",
                        message = "Categories group your transactions and hold their tags.",
                        modifier = Modifier.fillMaxSize(),
                        actionLabel = "Add category",
                        onAction = { onAdd(data.type) },
                    )
                } else {
                    LazyColumn(contentPadding = PaddingValues(bottom = 96.dp)) {
                        if (data.archivedCount > 0) {
                            item {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .toggleable(data.showArchived, role = Role.Switch) {
                                            viewModel.setShowArchived(it)
                                        }
                                        .padding(horizontal = 16.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text("Show archived (${data.archivedCount})")
                                    Switch(data.showArchived, onCheckedChange = null)
                                }
                            }
                        }
                        itemsIndexed(data.categories, key = { _, c -> c.category.id }) { i, item ->
                            CategoryRow(
                                item = item,
                                data = data,
                                index = i,
                                viewModel = viewModel,
                                onEdit = { onEdit(item.category.id) },
                            )
                            HorizontalDivider()
                        }
                    }
                }
            }
            data.dialog?.let { Dialogs(it, viewModel) }
        }
    }
}

@Composable
private fun CategoryRow(
    item: CategoryWithTags,
    data: CategoriesUiState,
    index: Int,
    viewModel: CategoriesViewModel,
    onEdit: () -> Unit,
) {
    val category = item.category
    val expanded = data.expandedId == category.id
    var menu by remember { mutableStateOf(false) }
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = "Show tags") { viewModel.toggleExpanded(category.id) }
                .padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            IconBadge(IconCatalog.icon(category.icon), category.color)
            Column(Modifier.weight(1f)) {
                Text(category.name)
                val tags = if (item.tags.size == 1) "1 tag" else "${item.tags.size} tags"
                Text(
                    tags + if (category.isArchived) " · Archived" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            IconButton(onClick = { viewModel.toggleExpanded(category.id) }) {
                Icon(
                    if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                    contentDescription = if (expanded) {
                        "Hide tags of ${category.name}"
                    } else {
                        "Show tags of ${category.name}"
                    },
                )
            }
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(Icons.Outlined.MoreVert, "Options for ${category.name}")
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
                    option("Move up", index > 0) {
                        viewModel.move(data.categories, category.id, true)
                    }
                    option("Move down", index < data.categories.lastIndex) {
                        viewModel.move(data.categories, category.id, false)
                    }
                    option(if (category.isArchived) "Unarchive" else "Archive") {
                        viewModel.setArchived(category.id, !category.isArchived)
                    }
                    option("Delete") { viewModel.requestDelete(category) }
                }
            }
        }
        if (expanded) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 12.dp)) {
                for (tag in item.tags) {
                    // Rows keep renaming and deleting as two separate, full-size targets.
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            tag.name,
                            modifier = Modifier
                                .weight(1f)
                                .clickable(onClickLabel = "Rename tag") {
                                    viewModel.show(CategoryDialog.RenameTag(tag))
                                }
                                .heightIn(min = 48.dp)
                                .wrapContentHeight()
                                .padding(horizontal = 8.dp),
                        )
                        IconButton(
                            onClick = { viewModel.show(CategoryDialog.DeleteTag(tag)) },
                        ) {
                            Icon(Icons.Outlined.Close, "Delete tag ${tag.name}")
                        }
                    }
                }
                OutlinedTextField(
                    value = data.tagEntry.text,
                    onValueChange = viewModel::setTagText,
                    label = { Text("New tag") },
                    singleLine = true,
                    isError = data.tagEntry.error != null,
                    supportingText = data.tagEntry.error?.let { { Text(it) } },
                    trailingIcon = {
                        IconButton(onClick = { viewModel.addTag(category.id) }) {
                            Icon(Icons.Outlined.Add, contentDescription = "Add tag")
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun Dialogs(dialog: CategoryDialog, viewModel: CategoriesViewModel) {
    val dismiss = { viewModel.show(null) }
    when (dialog) {
        is CategoryDialog.Delete -> ConfirmDialog(
            title = "Delete category?",
            message = "“${dialog.category.name}”, its tags and any budget for it will be removed.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { viewModel.delete(dialog.category) },
            onDismiss = dismiss,
        )
        is CategoryDialog.InUse -> if (dialog.category.isArchived) {
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text("Category is in use") },
                text = { Text("It has transactions, so it stays archived and cannot be deleted.") },
                confirmButton = { TextButton(onClick = dismiss) { Text("OK") } },
            )
        } else {
            ConfirmDialog(
                title = "Category is in use",
                message = "“${dialog.category.name}” has transactions, so it cannot be deleted. " +
                    "Archive it to hide it from pickers.",
                confirmLabel = "Archive",
                onConfirm = { viewModel.setArchived(dialog.category.id, true) },
                onDismiss = dismiss,
            )
        }
        is CategoryDialog.RenameTag -> {
            var name by rememberSaveable(dialog.tag.id) { mutableStateOf(dialog.tag.name) }
            AlertDialog(
                onDismissRequest = dismiss,
                title = { Text("Rename tag") },
                text = {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Tag name") },
                        singleLine = true,
                        isError = dialog.error != null,
                        supportingText = dialog.error?.let { { Text(it) } },
                    )
                },
                confirmButton = {
                    TextButton(onClick = { viewModel.renameTag(dialog.tag, name) }) {
                        Text("Save")
                    }
                },
                dismissButton = { TextButton(onClick = dismiss) { Text("Cancel") } },
            )
        }
        is CategoryDialog.DeleteTag -> ConfirmDialog(
            title = "Delete tag?",
            message = "“${dialog.tag.name}” will be removed from every transaction that uses it.",
            confirmLabel = "Delete",
            destructive = true,
            onConfirm = { viewModel.deleteTag(dialog.tag) },
            onDismiss = dismiss,
        )
    }
}
