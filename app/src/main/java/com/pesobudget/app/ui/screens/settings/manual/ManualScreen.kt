package com.pesobudget.app.ui.screens.settings.manual

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.pesobudget.app.ui.components.ScreenScaffold

/** The Instruction manual: plain text from [ManualContent], read offline. */
@Composable
fun ManualScreen(
    onBack: () -> Unit,
    sections: List<ManualSection> = ManualContent.sections,
) {
    ScreenScaffold("Instruction manual", onBack = onBack) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            sections.forEachIndexed { index, section ->
                Text(
                    section.title,
                    style = MaterialTheme.typography.titleLarge,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .padding(top = if (index == 0) 8.dp else 20.dp)
                        .semantics { heading() }
                        .testTag("manual_title_$index"),
                )
                for (block in section.blocks) Block(block)
            }
            Text(
                "This manual describes every feature in the app and works without a connection.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 24.dp),
            )
        }
    }
}

@Composable
private fun Block(block: ManualBlock) {
    when (block) {
        is ManualBlock.Paragraph -> Text(block.text, style = MaterialTheme.typography.bodyLarge)
        is ManualBlock.Subheading -> Text(
            block.text,
            style = MaterialTheme.typography.titleMedium,
            modifier = Modifier
                .padding(top = 8.dp)
                .semantics { heading() },
        )
        is ManualBlock.Bullet -> Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("•", style = MaterialTheme.typography.bodyLarge)
            Text(
                block.text,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f),
            )
        }
    }
}
