package com.pesobudget.app.ui.screens.settings.wallets

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.pesobudget.app.data.entity.SavingsBucketEntity
import com.pesobudget.app.domain.money.Earmark
import com.pesobudget.app.domain.money.Money
import com.pesobudget.app.domain.usecase.BucketRules
import com.pesobudget.app.ui.components.AmountText
import com.pesobudget.app.ui.components.MoneyField
import com.pesobudget.app.ui.components.SectionHeader

/**
 * The wallet's savings buckets. A bucket only sets money aside: it stays in the wallet and
 * no transaction is made.
 */
@Composable
internal fun BucketSection(
    state: WalletEditUiState,
    onAdd: () -> Unit,
    onEdit: (SavingsBucketEntity) -> Unit,
) {
    if (!state.isEditing || state.isArchived) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionHeader("Savings buckets")
        if (!state.canHaveBuckets) {
            Text(
                "Savings and debt wallets can’t have savings buckets.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            return@Column
        }
        Text(
            "Set money aside inside this wallet. It stays in the wallet and nothing is recorded.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.buckets.isEmpty()) Text("No savings buckets yet.")
        for (bucket in state.buckets) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .clickable(onClickLabel = "Edit bucket") { onEdit(bucket) }
                    .padding(vertical = 4.dp),
            ) {
                Text(bucket.name, style = MaterialTheme.typography.bodyLarge)
                AmountText(bucket.amount, textAlign = TextAlign.Start)
            }
        }
        if (state.buckets.isNotEmpty()) {
            val available = Earmark.available(state.savedType, state.balance, state.earmarked)
            Text(
                "Available in this wallet: ${Money.format(available)} of " +
                    Money.format(state.balance),
                modifier = Modifier.testTag("bucket_available"),
            )
            val spent = Earmark.overdrawn(state.savedType, state.balance, state.earmarked)
            if (spent > 0) {
                Text(
                    "${Money.format(spent)} of your savings buckets is no longer covered by " +
                        "the balance.",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        OutlinedButton(
            onClick = onAdd,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp),
        ) { Text("Add bucket") }
    }
}

/** Adds or edits one bucket. The ceiling is shown above the amount it limits. */
@Composable
internal fun BucketEditorDialog(
    state: WalletEditUiState,
    editor: BucketEditor,
    onChange: (name: String, amount: String) -> Unit,
    onSave: () -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (editor.id == null) "Add bucket" else "Edit bucket") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "Wallet balance: ${Money.format(state.balance)}",
                    modifier = Modifier.testTag("bucket_balance"),
                )
                Text(
                    "Earmarked in total: ${Money.format(state.earmarked)}",
                    modifier = Modifier.testTag("bucket_earmarked"),
                )
                OutlinedTextField(
                    value = editor.name,
                    onValueChange = { onChange(it.take(MAX_NAME), editor.amount) },
                    label = { Text("Bucket name") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        capitalization = KeyboardCapitalization.Sentences,
                        imeAction = ImeAction.Next,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("bucket_name"),
                )
                MoneyField(
                    value = editor.amount,
                    onValueChange = { onChange(editor.name, it) },
                    label = "Amount",
                    modifier = Modifier.testTag("bucket_amount"),
                )
                editor.error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("bucket_error"),
                    )
                }
                if (editor.id != null) {
                    TextButton(onClick = onDelete, modifier = Modifier.align(Alignment.Start)) {
                        Text("Delete bucket", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onSave) { Text("Save bucket") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private const val MAX_NAME = BucketRules.MAX_NAME_LENGTH
