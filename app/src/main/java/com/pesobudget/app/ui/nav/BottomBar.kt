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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.pesobudget.app.ui.components.CappedFontScale

enum class Tab(val route: String, val label: String, val icon: ImageVector) {
    DASHBOARD(Routes.DASHBOARD, "Dashboard", Icons.Outlined.Dashboard),
    TRANSACTIONS(Routes.TRANSACTIONS, "History", Icons.AutoMirrored.Outlined.ReceiptLong),
    STATISTICS(Routes.STATISTICS, "Statistics", Icons.Outlined.PieChart),
    SETTINGS(Routes.SETTINGS, "Settings", Icons.Outlined.Settings),
}

/** Five fixed items. The middle one is an action, not a tab. */
@Composable
fun BottomBar(selected: Tab, onSelect: (Tab) -> Unit, onAdd: () -> Unit) {
    // Bar labels stop growing early, because five items share the width.
    CappedFontScale(MAX_LABEL_SCALE) {
        NavigationBar {
            @Composable
            fun item(tab: Tab) {
                NavigationBarItem(
                    selected = tab == selected,
                    onClick = { onSelect(tab) },
                    icon = { Icon(tab.icon, contentDescription = null) },
                    label = { BarLabel(tab.label) },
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

/** A one-line label that shrinks, rather than cuts off, when its slot is narrow. */
@Composable
private fun BarLabel(text: String) {
    var scale by remember { mutableFloatStateOf(1f) }
    Text(
        text,
        maxLines = 1,
        softWrap = false,
        fontSize = MaterialTheme.typography.labelMedium.fontSize * scale,
        letterSpacing = 0.sp,
        onTextLayout = {
            if (it.didOverflowWidth && scale > MIN_LABEL_FIT) scale *= 0.95f
        },
    )
}

private const val MAX_LABEL_SCALE = 1.15f
private const val MIN_LABEL_FIT = 0.7f
