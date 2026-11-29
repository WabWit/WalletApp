package com.pesobudget.app.ui.screens.settings.budgets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.BudgetRepository
import com.pesobudget.app.data.repository.BudgetStatus
import com.pesobudget.app.ui.components.BudgetCard
import com.pesobudget.app.ui.components.ConfirmDialog
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.LoadStateContent
import com.pesobudget.app.ui.components.Loader
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.SectionHeader
import com.pesobudget.app.ui.components.appViewModel
import kotlinx.coroutines.launch

class BudgetsViewModel(private val repository: BudgetRepository) : ViewModel() {
    private val loader = Loader(viewModelScope) { repository.observeStatuses() }
    val state = loader.state

    fun retry() = loader.retry()

    fun setActive(id: Long, active: Boolean) {
        viewModelScope.launch { repository.setActive(id, active) }
    }

    fun delete(id: Long) {
        viewModelScope.launch { repository.delete(id) }
    }
}

@Composable
fun BudgetsScreen(onBack: () -> Unit, onEdit: (Long) -> Unit, onAdd: () -> Unit) {
    val viewModel = appViewModel { c, _ -> BudgetsViewModel(c.budgets) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    var deleting by rememberSaveable { mutableStateOf<Long?>(null) }

    ScreenScaffold(
        title = "Budgets",
        onBack = onBack,
        floatingActionButton = {
            FloatingActionButton(onClick = onAdd) {
                Icon(Icons.Outlined.Add, contentDescription = "Add budget")
            }
        },
    ) { padding ->
        LoadStateContent(state, viewModel::retry, Modifier.padding(padding)) { budgets ->
            if (budgets.isEmpty()) {
                EmptyState(
                    icon = Icons.Outlined.PieChart,
                    title = "No budgets yet",
                    message = "Set a spending limit for a category and track it each period.",
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    actionLabel = "Create budget",
                    onAction = onAdd,
                )
            } else {
                val (active, inactive) = budgets.partition { it.budget.isActive }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(padding),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 96.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    for ((title, group) in listOf("Active" to active, "Inactive" to inactive)) {
                        if (group.isEmpty()) continue
                        item(key = title) { SectionHeader(title) }
                        items(group, key = { it.budget.id }) { status ->
                            BudgetItem(
                                status = status,
                                onEdit = { onEdit(status.budget.id) },
                                onToggle = {
                                    viewModel.setActive(status.budget.id, !status.budget.isActive)
                                },
                                onDelete = { deleting = status.budget.id },
                            )
                        }
                    }
                }
                val target = budgets.find { it.budget.id == deleting }
                if (target != null) {
                    ConfirmDialog(
                        title = "Delete budget?",
                        message = "The budget for “${target.category.name}” will be removed. " +
                            "Transactions are not affected.",
                        confirmLabel = "Delete",
                        destructive = true,
                        onConfirm = {
                            viewModel.delete(target.budget.id)
                            deleting = null
                        },
                        onDismiss = { deleting = null },
                    )
                }
            }
        }
    }
}

@Composable
private fun BudgetItem(
    status: BudgetStatus,
    onEdit: () -> Unit,
    onToggle: () -> Unit,
    onDelete: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    BudgetCard(
        status = status,
        modifier = Modifier
            .clip(CardDefaults.shape)
            .clickable(onClickLabel = "Edit", onClick = onEdit),
    ) {
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(Icons.Outlined.MoreVert, "Options for ${status.category.name} budget")
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                @Composable
                fun option(text: String, action: () -> Unit) {
                    DropdownMenuItem(
                        text = { Text(text) },
                        onClick = {
                            menu = false
                            action()
                        },
                    )
                }
                option("Edit", onEdit)
                option(if (status.budget.isActive) "Deactivate" else "Activate", onToggle)
                option("Delete", onDelete)
            }
        }
    }
}
