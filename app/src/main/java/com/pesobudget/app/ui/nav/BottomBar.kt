package com.pesobudget.app.ui.nav

import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.PieChart
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp

enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    DASHBOARD(Routes.DASHBOARD, "Dashboard", Icons.Outlined.Dashboard),
    TRANSACTIONS(Routes.TRANSACTIONS, "History", Icons.AutoMirrored.Outlined.ReceiptLong),
    STATISTICS(Routes.STATISTICS, "Statistics", Icons.Outlined.PieChart),
    SETTINGS(Routes.SETTINGS, "Settings", Icons.Outlined.Settings),
}

/** Five fixed items. The middle one is an action, not a tab. */
@Composable
fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit, onAdd: () -> Unit) {
    // Bar labels stop growing past a point so five items never clip one another.
    val density = LocalDensity.current
    val capped = Density(density.density, density.fontScale.coerceAtMost(MAX_LABEL_SCALE))
    CompositionLocalProvider(LocalDensity provides capped) {
        NavigationBar {
            @Composable
            fun item(tab: Tab) {
                NavigationBarItem(
                    selected = tab == selected,
                    onClick = { onSelect(tab) },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { Text(tab.label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                )
            }
            item(Tab.DASHBOARD)
            item(Tab.TRANSACTIONS)
            NavigationBarItem(
                selected = false,
                onClick = onAdd,
                icon = {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        shadowElevation = 8.dp,
                    ) {
                        Icon(
                            Icons.Outlined.Add,
                            contentDescription = "Add transaction",
                            modifier = Modifier
                                .padding(12.dp)
                                .size(32.dp),
                        )
                    }
                },
                colors = NavigationBarItemDefaults.colors(indicatorColor = Color.Transparent),
            )
            item(Tab.STATISTICS)
            item(Tab.SETTINGS)
        }
    }
}

private const val MAX_LABEL_SCALE = 1.15f
