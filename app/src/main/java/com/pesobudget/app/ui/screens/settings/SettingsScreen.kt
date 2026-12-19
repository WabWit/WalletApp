package com.pesobudget.app.ui.screens.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Functions
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Storage
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.pesobudget.app.ui.components.ScreenScaffold
import com.pesobudget.app.ui.nav.Routes

private data class SettingsEntry(
    val route: String,
    val title: String,
    val description: String,
    val icon: ImageVector,
)

private val entries = listOf(
    SettingsEntry(
        Routes.WALLETS, "Wallets", "Balances, order and archiving",
        Icons.Outlined.AccountBalanceWallet,
    ),
    SettingsEntry(
        Routes.CATEGORIES, "Categories", "Expense and income categories and their tags",
        Icons.Outlined.Category,
    ),
    SettingsEntry(
        Routes.BUDGETS, "Budgets", "Spending limits per expense category",
        Icons.Outlined.PieChart,
    ),
    SettingsEntry(
        Routes.PRESETS, "Presets", "Saved starting points for new transactions",
        Icons.Outlined.BookmarkBorder,
    ),
    SettingsEntry(
        Routes.CUSTOM_TOTALS, "Custom totals", "Named sums of wallets, by type or one by one",
        Icons.Outlined.Functions,
    ),
    SettingsEntry(
        Routes.APPEARANCE, "Appearance", "Theme and compact dashboard",
        Icons.Outlined.DarkMode,
    ),
    SettingsEntry(
        Routes.DATA, "Data", "CSV export and import, backup and restore",
        Icons.Outlined.Storage,
    ),
    SettingsEntry(
        Routes.MANUAL, "Instruction manual", "How every part of the app works",
        Icons.AutoMirrored.Outlined.MenuBook,
    ),
    SettingsEntry(
        Routes.ABOUT, "About", "Version and privacy",
        Icons.Outlined.Info,
    ),
)

@Composable
fun SettingsScreen(onOpen: (route: String) -> Unit) {
    ScreenScaffold("Settings") { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            for (entry in entries) {
                ListItem(
                    headlineContent = { Text(entry.title) },
                    supportingContent = { Text(entry.description) },
                    leadingContent = { Icon(entry.icon, contentDescription = null) },
                    modifier = Modifier.clickable { onOpen(entry.route) },
                )
                HorizontalDivider()
            }
        }
    }
}
