package com.pesobudget.app.ui.screens.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.ListItem
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.PreferencesRepository
import com.pesobudget.app.domain.model.ThemeMode
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.components.appViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class AppearanceViewModel(private val preferences: PreferencesRepository) : ViewModel() {
    /** Null until read, so no option flashes as selected. */
    val theme = preferences.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /** Null until read, so the switch cannot be flipped from a value it does not have. */
    val dashboardCompact = preferences.dashboardCompact
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    fun select(mode: ThemeMode) {
        viewModelScope.launch { preferences.setThemeMode(mode) }
    }

    fun setDashboardCompact(compact: Boolean) {
        viewModelScope.launch { preferences.setDashboardCompact(compact) }
    }
}

private fun ThemeMode.label() = when (this) {
    ThemeMode.DARK -> "Dark (default)"
    ThemeMode.LIGHT -> "Light"
    ThemeMode.SYSTEM -> "Follow system"
}

@Composable
fun AppearanceScreen(onBack: () -> Unit) {
    val viewModel = appViewModel { c, _ -> AppearanceViewModel(c.preferences) }
    val theme by viewModel.theme.collectAsStateWithLifecycle()
    val compact by viewModel.dashboardCompact.collectAsStateWithLifecycle()
    ScreenScaffold("Appearance", onBack = onBack) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            Column(Modifier.selectableGroup()) {
                for (mode in ThemeMode.entries) {
                    ListItem(
                        headlineContent = { Text(mode.label()) },
                        leadingContent = { RadioButton(selected = theme == mode, onClick = null) },
                        modifier = Modifier.selectable(
                            selected = theme == mode,
                            role = Role.RadioButton,
                            onClick = { viewModel.select(mode) },
                        ),
                    )
                }
            }
            HorizontalDivider()
            ListItem(
                headlineContent = { Text("Compact dashboard") },
                supportingContent = {
                    Text(
                        "Show only your available balance, wallets, and recent transactions.",
                    )
                },
                // The whole row is the switch.
                trailingContent = { Switch(checked = compact == true, onCheckedChange = null) },
                modifier = Modifier
                    .testTag("compact_dashboard")
                    .toggleable(
                        value = compact == true,
                        enabled = compact != null,
                        role = Role.Switch,
                        onValueChange = viewModel::setDashboardCompact,
                    ),
            )
        }
    }
}
