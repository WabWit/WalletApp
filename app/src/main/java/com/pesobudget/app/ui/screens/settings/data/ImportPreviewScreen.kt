package com.pesobudget.app.ui.screens.settings.data

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectable
import androidx.compose.material3.Button
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.pesobudget.app.data.repository.CsvPreview
import com.pesobudget.app.data.repository.ImportMode
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.CsvTransaction
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.ui.components.ConfirmDialog
import com.pesobudget.app.ui.components.Formats
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.SectionHeader
import com.pesobudget.app.ui.components.rememberFormats

private const val MAX_ERRORS = 100
private const val SAMPLE_ROWS = 20

@Composable
fun ImportPreviewScreen(
    preview: CsvPreview,
    onImport: (ImportMode) -> Unit,
    onCancel: () -> Unit,
) {
    BackHandler(onBack = onCancel)
    // Nothing is preselected: the user has to choose how to import.
    var mode by rememberSaveable { mutableStateOf<ImportMode?>(null) }
    var confirmReplace by rememberSaveable { mutableStateOf(false) }
    val formats = rememberFormats()
    val transactions = preview.parsed.transactions

    ScreenScaffold("Import preview", onBack = onCancel) { padding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (!preview.parsed.isValid) {
                item {
                    Text(
                        "This file cannot be imported. Fix these rows and try again. " +
                            "Nothing has been changed.",
                        color = MaterialTheme.colorScheme.error,
                    )
                }
                items(preview.parsed.errors.take(MAX_ERRORS)) { error ->
                    Text("Line ${error.line}: ${error.message}")
                }
                val more = preview.parsed.errors.size - MAX_ERRORS
                if (more > 0) item { Text("…and $more more.") }
            } else if (transactions.isEmpty()) {
                item { Text("The file has no transactions. Nothing to import.") }
            } else {
                item { Overview(preview, formats) }
                item { SectionHeader("How should it be imported?") }
                item {
                    Choice(
                        selected = mode == ImportMode.MERGE,
                        title = "Merge",
                        description = "Add ${plural(preview.newCount, "transaction")}. " +
                            "${preview.duplicateCount} already here will be skipped.",
                        onClick = { mode = ImportMode.MERGE },
                    )
                }
                item {
                    Choice(
                        selected = mode == ImportMode.REPLACE,
                        title = "Replace",
                        description = "Delete all " +
                            "${plural(preview.existingCount, "transaction")} on this device " +
                            "and their receipts, then import " +
                            "${plural(transactions.size, "transaction")}. Wallets, " +
                            "categories and budgets are kept.",
                        onClick = { mode = ImportMode.REPLACE },
                    )
                }
                item {
                    Button(
                        onClick = {
                            val chosen = mode ?: return@Button
                            if (chosen == ImportMode.REPLACE) {
                                confirmReplace = true
                            } else {
                                onImport(chosen)
                            }
                        },
                        enabled = mode != null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp),
                    ) { Text("Import") }
                }
                item { SectionHeader("First rows") }
                items(transactions.take(SAMPLE_ROWS)) { Sample(it, formats) }
                val more = transactions.size - SAMPLE_ROWS
                if (more > 0) item { Text("…and $more more.") }
            }
            item {
                OutlinedButton(
                    onClick = onCancel,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp),
                ) { Text("Cancel") }
            }
        }
    }

    if (confirmReplace) {
        ConfirmDialog(
            title = "Replace all transactions?",
            message = "${plural(preview.existingCount, "transaction")} and their receipt " +
                "images will be permanently deleted.",
            confirmLabel = "Replace",
            destructive = true,
            onConfirm = {
                confirmReplace = false
                onImport(ImportMode.REPLACE)
            },
            onDismiss = { confirmReplace = false },
        )
    }
}

@Composable
private fun Overview(preview: CsvPreview, formats: Formats) {
    val transactions = preview.parsed.transactions
    val first = transactions.minOf { it.dateTime }.toLocalDate()
    val last = transactions.maxOf { it.dateTime }.toLocalDate()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            "${plural(transactions.size, "transaction")} from ${formats.date(first)} " +
                "to ${formats.date(last)}",
            style = MaterialTheme.typography.titleMedium,
        )
        val missing = preview.missing
        if (missing.wallets.isNotEmpty()) {
            Text(
                "New wallets will be created with a zero starting balance: " +
                    missing.wallets.joinToString(),
            )
        }
        if (missing.categories.isNotEmpty()) {
            Text(
                "New categories will be created: " + missing.categories.joinToString {
                    val kind = if (it.type == CategoryType.INCOME) "income" else "expense"
                    "${it.name} ($kind)"
                },
            )
        }
    }
}

@Composable
private fun Choice(selected: Boolean, title: String, description: String, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        leadingContent = { RadioButton(selected = selected, onClick = null) },
        modifier = Modifier.selectable(selected, role = Role.RadioButton, onClick = onClick),
    )
}

@Composable
private fun Sample(transaction: CsvTransaction, formats: Formats) {
    val what = if (transaction.type == TransactionType.TRANSFER) {
        "Transfer ${transaction.wallet} → ${transaction.toWallet}"
    } else {
        val kind = if (transaction.type == TransactionType.INCOME) "Income" else "Expense"
        "$kind · ${transaction.wallet} · " +
            transaction.splits.map { it.category }.distinct().joinToString()
    }
    Column(Modifier.fillMaxWidth()) {
        Text(
            "${formats.date(transaction.dateTime.toLocalDate())} · " +
                Money.format(transaction.amount),
        )
        Text(
            what,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
