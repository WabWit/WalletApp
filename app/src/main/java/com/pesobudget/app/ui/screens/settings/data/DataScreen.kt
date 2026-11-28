package com.pesobudget.app.ui.screens.settings.data

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.outlined.FileUpload
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pesobudget.app.ui.components.ConfirmDialog
import com.pesobudget.app.ui.components.LocalShowMessage
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.rememberFormats

/** File types that providers commonly report for CSV files. */
private val CSV_TYPES = arrayOf(
    "text/*",
    "application/csv",
    "application/vnd.ms-excel",
    "application/octet-stream",
)
private val ZIP_TYPES = arrayOf(
    "application/zip",
    "application/x-zip-compressed",
    "application/octet-stream",
)

@Composable
fun DataScreen(onBack: () -> Unit) {
    val viewModel = appViewModel { c, _ -> DataViewModel(c.csv, c.backups, c.documents, c.time) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val showMessage = LocalShowMessage.current

    val exportCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri -> uri?.let(viewModel::exportCsv) }
    val importCsv = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::previewCsv) }
    val backUp = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/zip"),
    ) { uri -> uri?.let(viewModel::backUp) }
    val restore = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri -> uri?.let(viewModel::prepareRestore) }

    fun open(launch: () -> Unit) {
        try {
            launch()
        } catch (_: ActivityNotFoundException) {
            showMessage("No file manager is available on this device.")
        }
    }

    val preview = state.preview
    if (preview != null) {
        ImportPreviewScreen(preview, viewModel::import, viewModel::cancelImport)
    } else {
        ScreenScaffold("Data", onBack = onBack) { padding ->
            Column(
                Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState()),
            ) {
                Action(
                    "Export CSV",
                    "Write all transactions to a CSV file",
                    Icons.Outlined.FileUpload,
                ) { open { exportCsv.launch(viewModel.suggestedName("transactions", "csv")) } }
                Action(
                    "Import CSV",
                    "Preview a file, then merge or replace transactions",
                    Icons.Outlined.FileDownload,
                ) { open { importCsv.launch(CSV_TYPES) } }
                HorizontalDivider()
                Action(
                    "Back up",
                    "Save everything, including receipts, to one archive",
                    Icons.Outlined.Backup,
                ) { open { backUp.launch(viewModel.suggestedName("backup", "zip")) } }
                Action(
                    "Restore",
                    "Replace all data on this device with a backup",
                    Icons.Outlined.Restore,
                ) { open { restore.launch(ZIP_TYPES) } }
                Text(
                    "CSV holds transactions only: not starting balances, budgets or receipt " +
                        "images. Use a backup for a complete copy.",
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
    }

    state.restore?.let { prepared ->
        val summary = prepared.summary
        val missing = if (summary.missingReceipts > 0) {
            " ${plural(summary.missingReceipts, "receipt image")} are not in the backup."
        } else {
            ""
        }
        ConfirmDialog(
            title = "Replace all data?",
            message = "Backup from ${rememberFormats().dateOf(summary.createdAt)}: " +
                "${plural(summary.wallets, "wallet")}, " +
                "${summary.categories} categories, " +
                "${plural(summary.transactions, "transaction")}, " +
                "${plural(summary.budgets, "budget")} and " +
                "${plural(summary.receipts, "receipt image")}.$missing\n\n" +
                "Everything now on this device will be deleted. This cannot be undone.",
            confirmLabel = "Delete and restore",
            destructive = true,
            onConfirm = viewModel::confirmRestore,
            onDismiss = viewModel::cancelRestore,
        )
    }
    state.message?.let { message ->
        AlertDialog(
            onDismissRequest = viewModel::dismissMessage,
            title = { Text(message.title) },
            text = { Text(message.text, Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = { TextButton(onClick = viewModel::dismissMessage) { Text("OK") } },
        )
    }
    state.busy?.let { busy ->
        // Cannot be dismissed while data is being written.
        AlertDialog(
            onDismissRequest = {},
            properties = DialogProperties(
                dismissOnBackPress = false,
                dismissOnClickOutside = false,
            ),
            confirmButton = {},
            text = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    CircularProgressIndicator()
                    Text(busy)
                }
            },
        )
    }
}

@Composable
private fun Action(title: String, description: String, icon: ImageVector, onClick: () -> Unit) {
    ListItem(
        headlineContent = { Text(title) },
        supportingContent = { Text(description) },
        leadingContent = { Icon(icon, contentDescription = null) },
        modifier = Modifier.clickable(onClick = onClick),
    )
}
