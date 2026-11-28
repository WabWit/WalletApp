package com.pesobudget.app.ui.nav

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.money.ZeroingTransfer
import com.pesobudget.app.ui.components.EmptyState
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.screens.onboarding.OnboardingScreen
import com.pesobudget.app.ui.screens.settings.SettingsScreen
import com.pesobudget.app.ui.screens.settings.wallets.WalletEditScreen
import com.pesobudget.app.ui.screens.settings.wallets.WalletsScreen

@Composable
fun AppNavHost(navController: NavHostController, modifier: Modifier = Modifier) {
    NavHost(navController, startDestination = Routes.DASHBOARD, modifier = modifier) {
        composable(Routes.SETTINGS) {
            SettingsScreen(onOpen = { navController.navigate(it) })
        }
        composable(Routes.WALLETS) {
            WalletsScreen(
                onBack = { navController.goBack() },
                onEdit = { navController.navigate(Routes.walletEdit(it)) },
                onAdd = { navController.navigate(Routes.walletEdit()) },
                onTransfer = { navController.navigate(it.toRoute()) },
            )
        }
        composable(Routes.WALLET_EDIT, arguments = listOf(longArgument("id"))) {
            WalletEditScreen(
                onBack = { navController.goBack() },
                onTransfer = { navController.navigate(it.toRoute()) },
            )
        }
        for (tab in Tab.entries.filter { it != Tab.SETTINGS }) {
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

private fun longArgument(name: String, default: Long = -1L) = navArgument(name) {
    type = NavType.LongType
    defaultValue = default
}

/** The pre-filled transfer that empties a wallet before it is archived. */
private fun ZeroingTransfer.toRoute() = Routes.add(
    type = TransactionType.TRANSFER,
    from = fromWalletId ?: -1,
    to = toWalletId ?: -1,
    amount = amount,
)
