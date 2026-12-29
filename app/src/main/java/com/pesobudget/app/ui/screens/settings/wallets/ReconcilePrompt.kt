package com.pesobudget.app.ui.screens.settings.wallets

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pesobudget.app.ui.components.MoneyField
import com.pesobudget.app.ui.components.MoneyRule

/**
 * Asks what the wallet really holds, like an alert dialog but drawn inside the screen (see
 * NamePrompt). The typed amount is a plain money field, so it is never masked while typing.
 */
@Composable
fun ReconcilePrompt(
    walletName: String,
    currentBalance: String,
    isDebt: Boolean,
    error: String?,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val title = "Enter your actual balance for $walletName"
    var actual by rememberSaveable { mutableStateOf("") }
    BackHandler(onBack = onDismiss)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.4f))
            .pointerInput(Unit) { detectTapGestures(onTap = { onDismiss() }) }
            .imePadding()
            .padding(24.dp)
            .semantics { paneTitle = title },
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            tonalElevation = 6.dp,
            modifier = Modifier
                .widthIn(max = 560.dp)
                .fillMaxWidth()
                .testTag("reconcile_prompt")
                // A tap on the card itself is not a tap outside it.
                .pointerInput(Unit) { detectTapGestures { } },
        ) {
            Column(
                Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineSmall,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    "The app currently shows $currentBalance. The difference is recorded " +
                        "as an Adjustment, dated today, that Statistics leave out.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                MoneyField(
                    value = actual,
                    onValueChange = { actual = it },
                    label = "Actual balance",
                    error = error,
                    supportingText = if (isDebt) "Money you owe is negative." else null,
                    rule = MoneyRule.ANY,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("reconcile_actual"),
                )
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                ) {
                    TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = 48.dp)) {
                        Text("Cancel")
                    }
                    TextButton(
                        onClick = { onConfirm(actual) },
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text("Adjust balance") }
                }
            }
        }
    }
}
