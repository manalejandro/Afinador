package com.manalejandro.afinador.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val DarkColorScheme = darkColorScheme(
    primary = AmberPrimary,
    onPrimary = BrownOnLight,
    primaryContainer = Color(0xFF5C4300),
    onPrimaryContainer = Color(0xFFFFDEA6),
    secondary = AmberDark,
    onSecondary = CreamOnDark,
    secondaryContainer = WalnutSurfaceVariant,
    onSecondaryContainer = CreamOnDark,
    tertiary = TunerGreen,
    tertiaryContainer = Color(0xFF1B5E20),
    onTertiaryContainer = Color(0xFFC8E6C9),
    background = WalnutBackground,
    onBackground = CreamOnDark,
    surface = WalnutSurface,
    onSurface = CreamOnDark,
    surfaceVariant = WalnutSurfaceVariant,
    onSurfaceVariant = MutedOnDark,
    surfaceContainerLow = Color(0xFF191410),
    surfaceContainer = Color(0xFF241D16),
    surfaceContainerHigh = Color(0xFF2E251C),
    outline = MutedOnDark,
    outlineVariant = Color(0xFF4A4034),
)

private val LightColorScheme = lightColorScheme(
    primary = AmberLightPrimary,
    onPrimary = CreamBackground,
    primaryContainer = Color(0xFFFFE0B2),
    onPrimaryContainer = Color(0xFF3E2C00),
    secondary = AmberDark,
    onSecondary = BrownOnLight,
    secondaryContainer = Color(0xFFF3E3C8),
    onSecondaryContainer = BrownOnLight,
    tertiary = TunerGreen,
    tertiaryContainer = Color(0xFFC8E6C9),
    onTertiaryContainer = Color(0xFF1B5E20),
    background = CreamBackground,
    onBackground = BrownOnLight,
    surface = CreamSurface,
    onSurface = BrownOnLight,
    surfaceVariant = CreamSurfaceVariant,
    onSurfaceVariant = MutedOnLight,
    surfaceContainerLow = Color(0xFFFFF4E4),
    surfaceContainer = Color(0xFFFBEED9),
    surfaceContainerHigh = Color(0xFFF5E6CE),
    outline = MutedOnLight,
    outlineVariant = Color(0xFFD8C8AC),
)

/**
 * Afinador brand theme. Dynamic color is intentionally disabled so the amber /
 * walnut identity stays consistent across devices.
 */
@Composable
fun AfinadorTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColorScheme else LightColorScheme,
        typography = Typography,
        content = content,
    )
}
