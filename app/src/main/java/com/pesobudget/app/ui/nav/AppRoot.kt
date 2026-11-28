package com.pesobudget.app.ui.nav

import android.graphics.Color
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pesobudget.app.data.repository.PreferencesRepository
import com.pesobudget.app.domain.model.ThemeMode
import com.pesobudget.app.ui.components.appViewModel
import com.pesobudget.app.ui.screens.onboarding.OnboardingScreen
import com.pesobudget.app.ui.theme.PesoBudgetTheme
import com.pesobudget.app.ui.theme.isDark
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class RootUiState(val theme: ThemeMode, val onboardingDone: Boolean)

class RootViewModel(preferences: PreferencesRepository) : ViewModel() {
    /** Null until preferences have been read. */
    val state = combine(preferences.themeMode, preferences.onboardingDone, ::RootUiState)
        .stateIn(viewModelScope, SharingStarted.Eagerly, null)
}

@Composable
fun AppRoot() {
    val viewModel = appViewModel { container, _ -> RootViewModel(container.preferences) }
    val state by viewModel.state.collectAsStateWithLifecycle()
    val mode = state?.theme ?: ThemeMode.DARK
    SystemBars(dark = mode.isDark())
    PesoBudgetTheme(mode) {
        Surface(Modifier.fillMaxSize()) {
            val current = state
            when {
                current == null -> Unit
                !current.onboardingDone -> OnboardingScreen(onDone = {})
                else -> MainScreen()
            }
        }
    }
}

/** Keeps status and navigation bar icons legible in the chosen theme. */
@Composable
private fun SystemBars(dark: Boolean) {
    val activity = LocalContext.current as? ComponentActivity ?: return
    DisposableEffect(dark) {
        activity.enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark },
            navigationBarStyle = SystemBarStyle.auto(LIGHT_SCRIM, DARK_SCRIM) { dark },
        )
        onDispose {}
    }
}

private val LIGHT_SCRIM = Color.argb(0xe6, 0xFF, 0xFF, 0xFF)
private val DARK_SCRIM = Color.argb(0x80, 0x1b, 0x1b, 0x1b)
