package androidx.compose.material3

import androidx.compose.ui.graphics.Color

/**
 * dynamicDark/LightColorScheme (Android 12+) → palette ZAgent fixe sur desktop
 * construite avec les fabriques standard (mêmes tokens Material3).
 */
@androidx.compose.runtime.Composable
fun dynamicDarkColorScheme(context: android.content.Context): ColorScheme =
    darkColorScheme(
        primary = Color(0xFF22D3EE),
        onPrimary = Color(0xFF06121D),
        primaryContainer = Color(0xFF0E7490),
        onPrimaryContainer = Color(0xFFE9EEF8),
        secondary = Color(0xFF8B5CF6),
        onSecondary = Color(0xFF06121D),
        secondaryContainer = Color(0xFF5B21B6),
        onSecondaryContainer = Color(0xFFF3F5FB),
        tertiary = Color(0xFF34D399),
        onTertiary = Color(0xFF06121D),
        tertiaryContainer = Color(0xFF0D9769),
        onTertiaryContainer = Color(0xFFE9EEF8),
        background = Color(0xFF0B0F17),
        onBackground = Color(0xFFE9EEF8),
        surface = Color(0xFF0E1420),
        onSurface = Color(0xFFE9EEF8),
        surfaceVariant = Color(0xFF141B2B),
        onSurfaceVariant = Color(0xFF97A3BA),
        error = Color(0xFFF87171),
        onError = Color(0xFF0B0F17),
        errorContainer = Color(0xFF7F1D1D),
        onErrorContainer = Color(0xFFF87171),
        outline = Color(0xFF838DA2)
    )

@androidx.compose.runtime.Composable
fun dynamicLightColorScheme(context: android.content.Context): ColorScheme =
    lightColorScheme(
        primary = Color(0xFF0891B2),
        onPrimary = Color(0xFFFFFFFF),
        primaryContainer = Color(0xFF22D3EE),
        onPrimaryContainer = Color(0xFF0D1A30),
        secondary = Color(0xFF7C3AED),
        onSecondary = Color(0xFFFFFFFF),
        secondaryContainer = Color(0xFF8B5CF6),
        onSecondaryContainer = Color(0xFFFFFFFF),
        tertiary = Color(0xFF0D9769),
        onTertiary = Color(0xFFFFFFFF),
        tertiaryContainer = Color(0xFF34D399),
        onTertiaryContainer = Color(0xFF0D1A30),
        background = Color(0xFFF3F5FB),
        onBackground = Color(0xFF0D1A30),
        surface = Color(0xFFFFFFFF),
        onSurface = Color(0xFF0D1A30),
        surfaceVariant = Color(0xFFEAEEF6),
        onSurfaceVariant = Color(0xFF51607A),
        error = Color(0xFFDC2626),
        onError = Color(0xFFFFFFFF),
        errorContainer = Color(0xFFFEE2E2),
        onErrorContainer = Color(0xFFDC2626),
        outline = Color(0xFF606978)
    )
