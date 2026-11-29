package com.pesobudget.app.ui.screens.settings.categories

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.usecase.NameRules
import com.pesobudget.app.ui.components.CappedFontScale
import com.pesobudget.app.ui.components.ColorPicker
import com.pesobudget.app.ui.components.DelayedLoading
import com.pesobudget.app.ui.components.IconPicker
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.SectionHeader
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.collectImmediately

@Composable
fun CategoryEditScreen(onBack: () -> Unit) {
    val viewModel = appViewModel { c, handle -> CategoryEditViewModel(handle, c.categories) }
    val state by viewModel.state.collectImmediately()
    LaunchedEffect(state.done) { if (state.done) onBack() }

    ScreenScaffold(
        title = if (state.isEditing) "Edit category" else "New category",
        onBack = onBack,
    ) { padding ->
        if (state.loading) {
            DelayedLoading(Modifier.padding(padding))
            return@ScreenScaffold
        }
        val form = state.form
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .consumeWindowInsets(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!state.isEditing) {
                CappedFontScale {
                    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                        CategoryType.entries.forEachIndexed { index, type ->
                            SegmentedButton(
                                selected = form.type == type,
                                onClick = { viewModel.setForm(form.copy(type = type)) },
                                shape = SegmentedButtonDefaults.itemShape(
                                    index, CategoryType.entries.size,
                                ),
                            ) { Text(if (type == CategoryType.EXPENSE) "Expense" else "Income") }
                        }
                    }
                }
            }
            OutlinedTextField(
                value = form.name,
                onValueChange = {
                    viewModel.setForm(form.copy(name = it.take(NameRules.MAX_LENGTH)))
                },
                label = { Text("Category name") },
                singleLine = true,
                isError = state.error != null,
                supportingText = state.error?.let { { Text(it) } },
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words),
                modifier = Modifier.fillMaxWidth(),
            )
            SectionHeader("Color")
            ColorPicker(form.color, { viewModel.setForm(form.copy(color = it)) })
            SectionHeader("Icon")
            IconPicker(form.icon, { viewModel.setForm(form.copy(icon = it)) })
            Button(
                onClick = viewModel::save,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp),
            ) { Text("Save category") }
            if (!state.isEditing) {
                Text(
                    "Add tags from the category list after saving.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
