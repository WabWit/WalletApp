package com.pesobudget.app.ui.screens.settings.data

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.BackupRepository
import com.pesobudget.app.data.repository.CsvPreview
import com.pesobudget.app.data.repository.CsvRepository
import com.pesobudget.app.data.repository.Documents
import com.pesobudget.app.data.repository.ImportMode
import com.pesobudget.app.data.repository.ImportResult
import com.pesobudget.app.data.repository.PreparedRestore
import com.pesobudget.app.data.repository.TimeSource
import com.pesobudget.app.domain.model.Outcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DataMessage(val title: String, val text: String)

data class DataUiState(
    /** What is running; while set, nothing else can be started. */
    val busy: String? = null,
    /** A checked CSV file waiting for the Merge or Replace choice. */
    val preview: CsvPreview? = null,
    /** A checked backup waiting for confirmation. */
    val restore: PreparedRestore? = null,
    val message: DataMessage? = null,
)

class DataViewModel(
    private val csv: CsvRepository,
    private val backups: BackupRepository,
    private val documents: Documents,
    private val time: TimeSource,
) : ViewModel() {
    private val mutable = MutableStateFlow(DataUiState())
    val state = mutable.asStateFlow()

    fun suggestedName(prefix: String, extension: String) =
        "pesobudget-$prefix-${time.today().date}.$extension"

    fun exportCsv(uri: Uri) = run("Exporting…", "Export failed") {
        val count = withContext(Dispatchers.IO) { documents.write(uri).use { csv.export(it) } }
        show("Export complete", "${plural(count, "transaction")} written.")
    }

    fun previewCsv(uri: Uri) = run("Reading file…", "Could not read the file") {
        val preview = withContext(Dispatchers.IO) { documents.read(uri).use { csv.preview(it) } }
        mutable.update { it.copy(preview = preview) }
    }

    fun import(mode: ImportMode) {
        val preview = state.value.preview?.takeIf { it.canImport } ?: return
        run("Importing…", "Import failed. Nothing was changed") {
            val result = csv.import(preview.parsed.transactions, mode)
            mutable.update { it.copy(preview = null) }
            show("Import complete", describe(result))
        }
    }

    fun cancelImport() = mutable.update { it.copy(preview = null) }

    fun backUp(uri: Uri) = run("Backing up…", "Backup failed") {
        val summary = withContext(Dispatchers.IO) { documents.write(uri).use { backups.write(it) } }
        val missing = if (summary.missingReceipts > 0) {
            " ${plural(summary.missingReceipts, "receipt image")} could not be found."
        } else {
            ""
        }
        show(
            "Backup complete",
            "${plural(summary.transactions, "transaction")}, " +
                "${plural(summary.wallets, "wallet")} and " +
                "${plural(summary.receipts, "receipt image")} saved.$missing",
        )
    }

    fun prepareRestore(uri: Uri) = run("Checking backup…", "Could not read the backup") {
        val result = withContext(Dispatchers.IO) { documents.read(uri).use { backups.prepare(it) } }
        when (result) {
            is Outcome.Success -> mutable.update { it.copy(restore = result.value) }
            is Outcome.Failure -> show("Cannot restore", result.error.message)
        }
    }

    fun confirmRestore() {
        val prepared = state.value.restore ?: return
        mutable.update { it.copy(restore = null) }
        run("Restoring…", "Restore failed") {
            when (val result = backups.restore(prepared)) {
                is Outcome.Success ->
                    show("Restore complete", "Your data was replaced with the backup.")
                is Outcome.Failure -> show("Restore problem", result.error.message)
            }
        }
    }

    fun cancelRestore() {
        state.value.restore?.let(backups::discard)
        mutable.update { it.copy(restore = null) }
    }

    fun dismissMessage() = mutable.update { it.copy(message = null) }

    override fun onCleared() {
        state.value.restore?.let(backups::discard)
    }

    private fun show(title: String, text: String) =
        mutable.update { it.copy(message = DataMessage(title, text)) }

    private fun run(busy: String, failure: String, block: suspend () -> Unit) {
        if (state.value.busy != null) return
        mutable.update { it.copy(busy = busy) }
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                show(failure, e.message ?: "Unknown error")
            } finally {
                mutable.update { it.copy(busy = null) }
            }
        }
    }

    private fun describe(result: ImportResult): String = buildString {
        append("${plural(result.imported, "transaction")} imported.")
        if (result.removed > 0) append(" ${plural(result.removed, "transaction")} removed.")
        if (result.skipped > 0) append(" ${result.skipped} already present and skipped.")
        if (result.unarchivedWallets.isNotEmpty()) {
            append(" Restored from the archive because their balance is no longer zero: ")
            append(result.unarchivedWallets.joinToString())
            append(".")
        }
    }
}

internal fun plural(count: Int, noun: String) = "$count $noun${if (count == 1) "" else "s"}"
