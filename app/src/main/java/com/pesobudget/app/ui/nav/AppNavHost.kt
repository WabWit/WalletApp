package com.pesobudget.app.ui.nav

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.pesobudget.app.domain.model.CategoryType
import com.pesobudget.app.domain.model.TransactionType
import com.pesobudget.app.domain.money.ZeroingTransfer
import com.pesobudget.app.ui.screens.addedit.AddEditScreen
import com.pesobudget.app.ui.screens.dashboard.DashboardActions
import com.pesobudget.app.ui.screens.dashboard.DashboardScreen
import com.pesobudget.app.ui.screens.history.HistoryScreen
import com.pesobudget.app.ui.screens.onboarding.OnboardingScreen
import com.pesobudget.app.ui.screens.presets.PresetEditScreen
import com.pesobudget.app.ui.screens.presets.PresetsScreen
import com.pesobudget.app.ui.screens.settings.AboutScreen
import com.pesobudget.app.ui.screens.settings.manual.ManualScreen
import com.pesobudget.app.ui.screens.settings.AppearanceScreen
import com.pesobudget.app.ui.screens.settings.SettingsScreen
import com.pesobudget.app.ui.screens.settings.budgets.BudgetEditScreen
import com.pesobudget.app.ui.screens.settings.budgets.BudgetsScreen
import com.pesobudget.app.ui.screens.settings.categories.CategoriesScreen
import com.pesobudget.app.ui.screens.settings.categories.CategoryEditScreen
import com.pesobudget.app.ui.screens.settings.data.DataScreen
import com.pesobudget.app.ui.screens.settings.totals.CustomTotalEditScreen
import com.pesobudget.app.ui.screens.settings.totals.CustomTotalsScreen
import com.pesobudget.app.ui.screens.settings.wallets.WalletEditScreen
import com.pesobudget.app.ui.screens.settings.wallets.WalletsScreen
import com.pesobudget.app.ui.screens.statistics.StatisticsScreen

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
        composable(Routes.TRANSACTIONS) {
            HistoryScreen(
                onEdit = { navController.navigate(Routes.add(id = it)) },
                onAdd = { navController.navigate(Routes.add()) },
            )
        }
        composable(Routes.DASHBOARD) {
            DashboardScreen(
                DashboardActions(
                    setUp = { navController.navigate(Routes.ONBOARDING) },
                    addTransaction = { navController.navigate(Routes.add()) },
                    editTransaction = { navController.navigate(Routes.add(id = it)) },
                    seeAllTransactions = { navController.openTab(Tab.TRANSACTIONS) },
                    createBudget = { navController.navigate(Routes.budgetEdit()) },
                    editBudget = { navController.navigate(Routes.budgetEdit(it)) },
                    manageBudgets = { navController.navigate(Routes.BUDGETS) },
                    openWallet = { navController.navigate(Routes.walletEdit(it)) },
                    openWallets = { navController.navigate(Routes.WALLETS) },
                    manageCustomTotals = { navController.navigate(Routes.CUSTOM_TOTALS) },
                ),
            )
        }
        composable(Routes.STATISTICS) {
            StatisticsScreen(onEdit = { navController.navigate(Routes.add(id = it)) })
        }
        composable(
            Routes.ADD,
            arguments = listOf(
                longArgument("id"),
                stringArgument("type", TransactionType.EXPENSE.name),
                longArgument("from"),
                longArgument("to"),
                longArgument("amount", default = 0),
                longArgument("preset"),
            ),
        ) {
            AddEditScreen(
                onBack = { navController.goBack() },
                onCreateWallet = { navController.navigate(Routes.walletEdit()) },
                onCreateCategory = { navController.navigate(Routes.categoryEdit(type = it)) },
                onOpenPresets = { navController.navigate(Routes.PRESETS) },
            )
        }
        composable(Routes.CATEGORIES) {
            CategoriesScreen(
                onBack = { navController.goBack() },
                onEdit = { navController.navigate(Routes.categoryEdit(it)) },
                onAdd = { navController.navigate(Routes.categoryEdit(type = it)) },
            )
        }
        composable(
            Routes.CATEGORY_EDIT,
            arguments = listOf(
                longArgument("id"),
                stringArgument("type", CategoryType.EXPENSE.name),
            ),
        ) {
            CategoryEditScreen(onBack = { navController.goBack() })
        }
        composable(Routes.BUDGETS) {
            BudgetsScreen(
                onBack = { navController.goBack() },
                onEdit = { navController.navigate(Routes.budgetEdit(it)) },
                onAdd = { navController.navigate(Routes.budgetEdit()) },
            )
        }
        composable(Routes.BUDGET_EDIT, arguments = listOf(longArgument("id"))) {
            BudgetEditScreen(
                onBack = { navController.goBack() },
                onEditExisting = {
                    navController.navigate(Routes.budgetEdit(it)) {
                        popUpTo(Routes.BUDGET_EDIT) { inclusive = true }
                    }
                },
                onCreateCategory = {
                    navController.navigate(Routes.categoryEdit(type = CategoryType.EXPENSE))
                },
            )
        }
        composable(Routes.CUSTOM_TOTALS) {
            CustomTotalsScreen(
                onBack = { navController.goBack() },
                onEdit = { navController.navigate(Routes.customTotalEdit(it)) },
                onAdd = { navController.navigate(Routes.customTotalEdit()) },
            )
        }
        composable(Routes.CUSTOM_TOTAL_EDIT, arguments = listOf(longArgument("id"))) {
            CustomTotalEditScreen(onBack = { navController.goBack() })
        }
        composable(Routes.PRESETS) {
            PresetsScreen(
                onBack = { navController.goBack() },
                onEdit = { navController.navigate(Routes.presetEdit(it)) },
                onAdd = { navController.navigate(Routes.presetEdit()) },
            )
        }
        composable(Routes.PRESET_EDIT, arguments = listOf(longArgument("id"))) {
            PresetEditScreen(
                onBack = { navController.goBack() },
                onCreateWallet = { navController.navigate(Routes.walletEdit()) },
                onCreateCategory = { navController.navigate(Routes.categoryEdit(type = it)) },
            )
        }
        composable(Routes.APPEARANCE) {
            AppearanceScreen(onBack = { navController.goBack() })
        }
        composable(Routes.DATA) {
            DataScreen(onBack = { navController.goBack() })
        }
        composable(Routes.MANUAL) {
            ManualScreen(onBack = { navController.goBack() })
        }
        composable(Routes.ABOUT) {
            AboutScreen(onBack = { navController.goBack() })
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

private fun stringArgument(name: String, default: String) = navArgument(name) {
    type = NavType.StringType
    defaultValue = default
}

/** The pre-filled transfer that empties a wallet before it is archived. */
private fun ZeroingTransfer.toRoute() = Routes.add(
    type = TransactionType.TRANSFER,
    from = fromWalletId ?: -1,
    to = toWalletId ?: -1,
    amount = amount,
)
