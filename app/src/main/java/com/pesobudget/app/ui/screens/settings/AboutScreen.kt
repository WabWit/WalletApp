package com.pesobudget.app.ui.screens.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.pesobudget.app.BuildConfig
import com.pesobudget.app.R
import com.pesobudget.app.ui.components.ScreenScaffold

@Composable
fun AboutScreen(onBack: () -> Unit) {
    ScreenScaffold("About", onBack = onBack) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.app_name), style = MaterialTheme.typography.headlineSmall)
            Text("Version ${BuildConfig.VERSION_NAME}")
            Text("All data stays on this device.", style = MaterialTheme.typography.titleMedium)
            Text(
                "The app has no internet permission, no accounts, no analytics and no ads. " +
                    "Nothing leaves this device unless you export or back up your data to a " +
                    "location you choose.",
            )
            Text(
                "Uninstalling the app deletes its data. Make a backup first if you want to " +
                    "keep it.",
            )
        }
    }
}
