package com.pesobudget.app.ui.nav

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.pesobudget.app.domain.model.Outcome
import com.pesobudget.app.ui.components.LocalAppContainer
import com.pesobudget.app.ui.components.LocalOfferUndo
import com.pesobudget.app.ui.components.LocalShowMessage
import com.pesobudget.app.ui.screens.presets.PresetPickerSheet
import kotlinx.coroutines.launch

@Composable
fun MainScreen() {
    val navController = rememberNavController()
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val showMessage: (String) -> Unit = remember {
        { message: String ->
            scope.launch { snackbar.showSnackbar(message, withDismissAction = true) }
            Unit
        }
    }

    val offerUndo: (String, suspend () -> Unit) -> Unit = remember {
        { message: String, undo: suspend () -> Unit ->
            scope.launch {
                val result = snackbar.showSnackbar(
                    message = message,
                    actionLabel = "Undo",
                    withDismissAction = true,
                    duration = SnackbarDuration.Long,
                )
                if (result == SnackbarResult.ActionPerformed) undo()
            }
            Unit
        }
    }

    // One place offers undo, whichever screen the deletion came from.
    val deletions = LocalAppContainer.current.deletions
    LaunchedEffect(deletions) {
        deletions.deletions.collect { deleted ->
            val result = snackbar.showSnackbar(
                message = "Transaction deleted",
                actionLabel = "Undo",
                withDismissAction = true,
                duration = SnackbarDuration.Long,
            )
            if (result == SnackbarResult.ActionPerformed) {
                val outcome = deletions.undo(deleted)
                if (outcome is Outcome.Failure) showMessage(outcome.error.message)
            } else {
                deletions.confirm(deleted)
            }
        }
    }

    var showPresets by rememberSaveable { mutableStateOf(false) }

    val entry by navController.currentBackStackEntryAsState()
    val route = entry?.destination?.route
    val tab = if (route == null) Tab.DASHBOARD else Tab.entries.find { it.route == route }

    CompositionLocalProvider(
        LocalShowMessage provides showMessage,
        LocalOfferUndo provides offerUndo,
    ) {
        Scaffold(
            // Each screen handles its own top insets; the bar handles the bottom ones.
            contentWindowInsets = WindowInsets(0, 0, 0, 0),
            snackbarHost = {
                SnackbarHost(
                    snackbar,
                    if (tab == null) Modifier.navigationBarsPadding().imePadding() else Modifier,
                )
            },
            bottomBar = {
                if (tab != null) {
                    BottomBar(
                        selected = tab,
                        onSelect = { navController.openTab(it) },
                        onAdd = { navController.navigate(Routes.add()) { launchSingleTop = true } },
                        onAddLongPress = { showPresets = true },
                    )
                }
            },
        ) { padding ->
            AppNavHost(
                navController,
                Modifier
                    .padding(padding)
                    .consumeWindowInsets(padding),
            )
        }
        if (showPresets) {
            PresetPickerSheet(
                onPick = { id ->
                    showPresets = false
                    navController.navigate(Routes.add(preset = id)) { launchSingleTop = true }
                },
                onCreate = {
                    showPresets = false
                    navController.navigate(Routes.PRESETS)
                },
                onDismiss = { showPresets = false },
            )
        }
    }
}

/** Switches tabs, keeping each tab's state. */
fun NavHostController.openTab(tab: Tab) {
    navigate(tab.route) {
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}

/** Goes back without ever popping the last screen, even on a double tap. */
fun NavHostController.goBack() {
    if (previousBackStackEntry != null) popBackStack()
}
