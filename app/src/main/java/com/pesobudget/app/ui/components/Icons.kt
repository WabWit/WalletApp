package com.pesobudget.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountBalance
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.Bolt
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Category
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.DirectionsBus
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Flight
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.LocalCafe
import androidx.compose.material.icons.outlined.MedicalServices
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Movie
import androidx.compose.material.icons.outlined.Payments
import androidx.compose.material.icons.outlined.Pets
import androidx.compose.material.icons.outlined.PhoneAndroid
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.School
import androidx.compose.material.icons.outlined.ShoppingBag
import androidx.compose.material.icons.outlined.ShoppingCart
import androidx.compose.material.icons.outlined.Storefront
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.Work
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.pesobudget.app.domain.model.WalletType

/** An outlined card with a down arrow, for money owed. */
private val CardWithDownArrow: ImageVector = ImageVector.Builder(
    name = "CardWithDownArrow",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).path(
    stroke = SolidColor(Color.Black),
    strokeLineWidth = 2f,
    strokeLineCap = StrokeCap.Round,
    strokeLineJoin = StrokeJoin.Round,
) {
    // The card and its stripe.
    moveTo(5f, 3f)
    horizontalLineTo(19f)
    quadTo(21f, 3f, 21f, 5f)
    verticalLineTo(11f)
    quadTo(21f, 13f, 19f, 13f)
    horizontalLineTo(5f)
    quadTo(3f, 13f, 3f, 11f)
    verticalLineTo(5f)
    quadTo(3f, 3f, 5f, 3f)
    close()
    moveTo(3f, 7f)
    horizontalLineTo(21f)
    // The arrow below it.
    moveTo(12f, 15.5f)
    verticalLineTo(21.5f)
    moveTo(9f, 18.5f)
    lineTo(12f, 21.5f)
    lineTo(15f, 18.5f)
}.build()

/** Icons the user can pick, stored by key so the database never depends on UI classes. */
object IconCatalog {
    val icons: Map<String, ImageVector> = linkedMapOf(
        "wallet" to Icons.Outlined.AccountBalanceWallet,
        "cash" to Icons.Outlined.Payments,
        "bank" to Icons.Outlined.AccountBalance,
        "phone" to Icons.Outlined.PhoneAndroid,
        "card" to Icons.Outlined.CreditCard,
        "debt" to CardWithDownArrow,
        "savings" to Icons.Outlined.Savings,
        "category" to Icons.Outlined.Category,
        "restaurant" to Icons.Outlined.Restaurant,
        "coffee" to Icons.Outlined.LocalCafe,
        "groceries" to Icons.Outlined.ShoppingCart,
        "transport" to Icons.Outlined.DirectionsBus,
        "travel" to Icons.Outlined.Flight,
        "utilities" to Icons.Outlined.Bolt,
        "water" to Icons.Outlined.WaterDrop,
        "internet" to Icons.Outlined.Wifi,
        "home" to Icons.Outlined.Home,
        "repair" to Icons.Outlined.Build,
        "health" to Icons.Outlined.MedicalServices,
        "fitness" to Icons.Outlined.FitnessCenter,
        "pet" to Icons.Outlined.Pets,
        "shopping" to Icons.Outlined.ShoppingBag,
        "entertainment" to Icons.Outlined.Movie,
        "education" to Icons.Outlined.School,
        "work" to Icons.Outlined.Work,
        "store" to Icons.Outlined.Storefront,
        "gift" to Icons.Outlined.CardGiftcard,
        "other" to Icons.Outlined.MoreHoriz,
    )

    val colors: List<Long> = listOf(
        0xFF66BB6A, 0xFF4DB6AC, 0xFF4FC3F7, 0xFF64B5F6, 0xFF9575CD, 0xFFBA68C8,
        0xFFF06292, 0xFFE57373, 0xFFFF8A65, 0xFFFFB74D, 0xFFFFD54F, 0xFF90A4AE,
    )

    fun icon(key: String): ImageVector = icons[key] ?: Icons.Outlined.Category

    fun defaultIcon(type: WalletType): String = when (type) {
        WalletType.CASH -> "cash"
        WalletType.BANK -> "bank"
        WalletType.E_WALLET -> "phone"
        WalletType.CREDIT -> "card"
        WalletType.SAVINGS -> "savings"
        WalletType.DEBT -> "debt"
        WalletType.OTHER -> "wallet"
    }
}

fun WalletType.label(): String = when (this) {
    WalletType.CASH -> "Cash"
    WalletType.BANK -> "Bank"
    WalletType.E_WALLET -> "E-wallet"
    WalletType.CREDIT -> "Credit"
    WalletType.SAVINGS -> "Savings"
    WalletType.DEBT -> "Debt"
    WalletType.OTHER -> "Other"
}

private fun contentColorOn(background: Color): Color =
    if (background.luminance() > 0.4f) Color(0xFF101412) else Color.White

/** An icon on a colored disc. Decorative: the row it sits in carries the name. */
@Composable
fun IconBadge(icon: ImageVector, color: Long, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val background = Color(color)
    Box(
        modifier = modifier
            .size(size)
            .background(background, CircleShape),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            icon,
            contentDescription = null,
            tint = contentColorOn(background),
            modifier = Modifier.size(size * 0.55f),
        )
    }
}

@Composable
fun ColorPicker(selected: Long, onSelect: (Long) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        IconCatalog.colors.forEachIndexed { index, color ->
            val isSelected = color == selected
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .selectable(isSelected, role = Role.RadioButton) { onSelect(color) }
                    .semantics { contentDescription = "Color ${index + 1}" },
                contentAlignment = Alignment.Center,
            ) {
                Box(
                    Modifier
                        .size(32.dp)
                        .background(Color(color), CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (isSelected) {
                        Icon(Icons.Outlined.Check, null, tint = contentColorOn(Color(color)))
                    }
                }
            }
        }
    }
}

@Composable
fun IconPicker(selected: String, onSelect: (String) -> Unit, modifier: Modifier = Modifier) {
    FlowRow(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        for ((key, icon) in IconCatalog.icons) {
            val isSelected = key == selected
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .border(
                        width = 2.dp,
                        color = if (isSelected) MaterialTheme.colorScheme.primary else Color.Transparent,
                        shape = CircleShape,
                    )
                    .selectable(isSelected, role = Role.RadioButton) { onSelect(key) }
                    .semantics { contentDescription = "Icon $key" },
                contentAlignment = Alignment.Center,
            ) {
                Icon(icon, contentDescription = null)
            }
        }
    }
}
