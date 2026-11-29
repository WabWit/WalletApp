package com.pesobudget.app.ui.screens.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.SuggestedCategories
import com.pesobudget.app.ui.components.CappedFontScale
import com.pesobudget.app.ui.components.SectionHeader
import com.pesobudget.app.ui.components.WalletFormFields
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.components.collectImmediately

@Composable
fun OnboardingScreen(onDone: () -> Unit) {
    val viewModel = appViewModel { container, handle ->
        OnboardingViewModel(handle, container.setup, container.preferences)
    }
    val state by viewModel.state.collectImmediately()
    LaunchedEffect(state.finished) { if (state.finished) onDone() }
    BackHandler(enabled = state.step != OnboardingStep.WELCOME) { viewModel.back() }

    Scaffold(
        bottomBar = {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                TextButton(onClick = viewModel::skip, enabled = !state.saving) { Text("Skip") }
                Button(
                    onClick = {
                        when (state.step) {
                            OnboardingStep.WELCOME -> viewModel.start()
                            OnboardingStep.WALLET -> viewModel.confirmWallet()
                            OnboardingStep.CATEGORIES -> viewModel.finish()
                        }
                    },
                    enabled = !state.saving,
                    modifier = Modifier.heightIn(min = 48.dp),
                ) {
                    Text(
                        when (state.step) {
                            OnboardingStep.WELCOME -> "Get started"
                            OnboardingStep.WALLET -> "Next"
                            OnboardingStep.CATEGORIES -> "Finish"
                        },
                    )
                }
            }
        },
    ) { padding ->
        // A new key per step starts each page scrolled to the top.
        key(state.step) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                when (state.step) {
                    OnboardingStep.WELCOME -> Welcome()
                    OnboardingStep.WALLET -> {
                        Title("Create your first wallet")
                        WalletFormFields(state.wallet, viewModel::setWallet)
                    }
                    OnboardingStep.CATEGORIES -> Categories(state, viewModel)
                }
                state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        }
    }
}

@Composable
private fun Title(text: String) {
    Text(text, style = MaterialTheme.typography.headlineSmall)
}

@Composable
private fun Welcome() {
    Title("Know what you can spend")
    Text(
        "Track wallets, spending and budgets in Philippine pesos. See your available " +
            "balance and what is safe to spend after your budgets.",
        style = MaterialTheme.typography.bodyLarge,
    )
    Text(
        "Everything stays on this device. There are no accounts, no sync and no internet access.",
        style = MaterialTheme.typography.bodyLarge,
    )
    Text(
        "You can skip setup and do it later.",
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun Categories(state: OnboardingUiState, viewModel: OnboardingViewModel) {
    Title("Pick your categories")
    Text("Tap the ones you want, or add your own. Nothing is created until you tap Finish.")
    for (type in CategoryType.entries) {
        SectionHeader(if (type == CategoryType.EXPENSE) "Expense" else "Income")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (suggestion in SuggestedCategories.all.filter { it.type == type }) {
                val selected = suggestion.key() in state.selected
                FilterChip(
                    selected = selected,
                    onClick = { viewModel.toggle(suggestion) },
                    label = { Text(suggestion.name) },
                    leadingIcon = if (selected) {
                        { Icon(Icons.Outlined.Check, contentDescription = null) }
                    } else {
                        null
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
            for (custom in state.custom.filter { it.type == type }) {
                InputChip(
                    selected = true,
                    onClick = { viewModel.removeCustom(custom) },
                    label = { Text(custom.name) },
                    trailingIcon = {
                        Icon(Icons.Outlined.Close, contentDescription = "Remove ${custom.name}")
                    },
                    modifier = Modifier.heightIn(min = 48.dp),
                )
            }
        }
    }
    SectionHeader("Your own")
    CappedFontScale {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            CategoryType.entries.forEachIndexed { index, type ->
                SegmentedButton(
                    selected = state.customType == type,
                    onClick = { viewModel.setCustomType(type) },
                    shape = SegmentedButtonDefaults.itemShape(index, CategoryType.entries.size),
                ) {
                    Text(if (type == CategoryType.EXPENSE) "Expense" else "Income")
                }
            }
        }
    }
    OutlinedTextField(
        value = state.customName,
        onValueChange = viewModel::setCustomName,
        label = { Text("Category name") },
        singleLine = true,
        trailingIcon = {
            IconButton(onClick = viewModel::addCustom) {
                Icon(Icons.Outlined.Add, contentDescription = "Add category")
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}
