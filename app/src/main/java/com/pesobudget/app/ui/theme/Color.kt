package com.pesobudget.app.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color

internal val DarkColors = darkColorScheme(
    primary = Color(0xFF6FDBB0),
    onPrimary = Color(0xFF003827),
    primaryContainer = Color(0xFF00513A),
    onPrimaryContainer = Color(0xFF8CF8CB),
    secondary = Color(0xFFB3CCBE),
    onSecondary = Color(0xFF1F352B),
    secondaryContainer = Color(0xFF354B41),
    onSecondaryContainer = Color(0xFFCFE9DA),
    tertiary = Color(0xFFA5CCDF),
    onTertiary = Color(0xFF083544),
    tertiaryContainer = Color(0xFF244C5B),
    onTertiaryContainer = Color(0xFFC1E8FC),
    background = Color(0xFF101412),
    onBackground = Color(0xFFDFE4DF),
    surface = Color(0xFF101412),
    onSurface = Color(0xFFDFE4DF),
    surfaceVariant = Color(0xFF404944),
    onSurfaceVariant = Color(0xFFC0C9C2),
    surfaceContainerLowest = Color(0xFF0B0F0D),
    surfaceContainerLow = Color(0xFF181D1A),
    surfaceContainer = Color(0xFF1C211E),
    surfaceContainerHigh = Color(0xFF262B28),
    surfaceContainerHighest = Color(0xFF313633),
    outline = Color(0xFF8A938C),
    outlineVariant = Color(0xFF404944),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6),
)

internal val LightColors = lightColorScheme(
    primary = Color(0xFF006C4E),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFF8CF8CB),
    onPrimaryContainer = Color(0xFF002115),
    secondary = Color(0xFF4C6358),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFCFE9DA),
    onSecondaryContainer = Color(0xFF092017),
    tertiary = Color(0xFF3D6374),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFC1E8FC),
    onTertiaryContainer = Color(0xFF001F29),
    background = Color(0xFFF6FBF6),
    onBackground = Color(0xFF171D1A),
    surface = Color(0xFFF6FBF6),
    onSurface = Color(0xFF171D1A),
    surfaceVariant = Color(0xFFDBE5DD),
    onSurfaceVariant = Color(0xFF404944),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F5F0),
    surfaceContainer = Color(0xFFEAEFEA),
    surfaceContainerHigh = Color(0xFFE4EAE5),
    surfaceContainerHighest = Color(0xFFDFE4DF),
    outline = Color(0xFF707973),
    outlineVariant = Color(0xFFBFC9C1),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF410002),
)

/** Colors with a fixed meaning that Material's scheme has no slot for. */
@Immutable
data class StatusColors(
    val positive: Color,
    val warning: Color,
    val negative: Color,
    /** Money owed: a muted red, quieter than [negative]. */
    val liability: Color,
)

internal val DarkStatusColors = StatusColors(
    positive = Color(0xFF6FD98C),
    warning = Color(0xFFFFC24B),
    negative = Color(0xFFFF897D),
    liability = Color(0xFFD9A09C),
)

internal val LightStatusColors = StatusColors(
    positive = Color(0xFF146C2E),
    warning = Color(0xFF8A5300),
    negative = Color(0xFFBA1A1A),
    liability = Color(0xFF8E4A46),
)

val LocalStatusColors = staticCompositionLocalOf { DarkStatusColors }
