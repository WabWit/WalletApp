package com.pesobudget.app.ui.nav

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.screens.onboarding.OnboardingScreen

@Composable
fun AppNavHost(navController: NavHostController, modifier: Modifier = Modifier) {
    NavHost(navController, startDestination = Routes.DASHBOARD, modifier = modifier) {
        for (tab in Tab.entries) {
            composable(tab.route) {
                ScreenScaffold(tab.label) { padding ->
                    EmptyState(
                        icon = Icons.Outlined.AccountBalanceWallet,
                        title = "Nothing here yet",
                        message = "All data stays on this device.",
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(padding),
                        actionLabel = "Set up",
                        onAction = { navController.navigate(Routes.ONBOARDING) },
                    )
                }
            }
        }
        composable(Routes.ADD) {
            ScreenScaffold("Add transaction", onBack = { navController.goBack() }) { padding ->
                EmptyState(
                    icon = Icons.Outlined.AccountBalanceWallet,
                    title = "Nothing here yet",
                    message = "All data stays on this device.",
                    modifier = Modifier.padding(padding),
                )
            }
        }
        composable(Routes.ONBOARDING) {
            OnboardingScreen(onDone = { navController.goBack() })
        }
    }
}
