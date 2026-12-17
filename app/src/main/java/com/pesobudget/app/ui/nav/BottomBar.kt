package com.pesobudget.app.ui.nav

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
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

/**
 * Five fixed items. The middle one is an action, not a tab: a tap adds a transaction and a
 * long press opens the presets.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun BottomBar(
    selected: Tab,
    onSelect: (Tab) -> Unit,
    onAdd: () -> Unit,
    onAddLongPress: () -> Unit,
) {
    val haptics = LocalHapticFeedback.current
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
            Box(
                modifier = Modifier
                    .weight(1f)
                    // The bar's own item height; filling the height would take the whole screen.
                    .height(80.dp)
                    .combinedClickable(
                        onClickLabel = "Add transaction",
                        onLongClickLabel = "Presets",
                        role = Role.Button,
                        onClick = onAdd,
                        onLongClick = {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            onAddLongPress()
                        },
                    )
                    .semantics {
                        customActions = listOf(
                            CustomAccessibilityAction("Presets") {
                                onAddLongPress()
                                true
                            },
                        )
                    },
                contentAlignment = Alignment.Center,
            ) {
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
            }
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
