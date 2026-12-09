package com.example.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp

enum class CorinAccentPreset(
    val key: String,
    val displayName: String,
    val darkPrimary: Color,
    val onDarkPrimary: Color,
    val darkContainer: Color,
    val onDarkContainer: Color,
    val lightPrimary: Color
) {
    CRIMSON(
        key = "CRIMSON",
        displayName = "Crimson",
        darkPrimary = CrimsonRed,
        onDarkPrimary = OnCrimsonRed,
        darkContainer = CrimsonRedContainer,
        onDarkContainer = RoseGoldBright,
        lightPrimary = CrimsonRedLight
    ),
    ROSEGOLD(
        key = "ROSEGOLD",
        displayName = "Rose-Gold",
        darkPrimary = RoseGold,
        onDarkPrimary = OnRoseGold,
        darkContainer = RoseGoldContainer,
        onDarkContainer = RoseGoldBright,
        lightPrimary = RoseGoldLight
    ),
    CORAL(
        key = "CORAL",
        displayName = "Ruby",
        darkPrimary = CrimsonRedBright,
        onDarkPrimary = Color.White,
        darkContainer = Color(0xFF4A131D),
        onDarkContainer = Color(0xFFFFD9DE),
        lightPrimary = Color(0xFFD62B3B)
    ),
    GOLD(
        key = "GOLD",
        displayName = "Gold",
        darkPrimary = Color(0xFFF5C451),
        onDarkPrimary = Color(0xFF1A1300),
        darkContainer = Color(0xFF362B12),
        onDarkContainer = Color(0xFFF9DC8C),
        lightPrimary = Color(0xFFA67200)
    ),
    LIME(
        key = "LIME",
        displayName = "Lime",
        darkPrimary = VoltLime,
        onDarkPrimary = OnVoltLime,
        darkContainer = VoltLimeContainer,
        onDarkContainer = VoltLimeBright,
        lightPrimary = VoltLimeLight
    );

    companion object {
        fun fromKey(raw: String?): CorinAccentPreset =
            entries.firstOrNull { it.key.equals(raw, ignoreCase = true) } ?: CRIMSON
    }
}

private fun buildDarkColorScheme(accent: CorinAccentPreset): ColorScheme = darkColorScheme(
    primary = accent.darkPrimary,
    onPrimary = accent.onDarkPrimary,
    primaryContainer = accent.darkContainer,
    onPrimaryContainer = accent.onDarkContainer,
    secondary = RoseGold,
    onSecondary = OnRoseGold,
    secondaryContainer = RoseGoldContainer,
    onSecondaryContainer = RoseGoldBright,
    tertiary = CrimsonRedBright,
    onTertiary = Color.White,
    tertiaryContainer = CrimsonRedContainer,
    onTertiaryContainer = RoseGoldBright,
    background = ObsidianCanvas,
    onBackground = TextPrimaryDark,
    surface = ObsidianSurface,
    onSurface = TextPrimaryDark,
    surfaceVariant = ObsidianSurfaceElevated,
    onSurfaceVariant = TextSecondaryDark,
    surfaceContainerLowest = ObsidianCanvas,
    surfaceContainerLow = ObsidianSurface,
    surfaceContainer = ObsidianSurfaceElevated,
    surfaceContainerHigh = ObsidianSurfaceHighest,
    outline = ObsidianOutline,
    outlineVariant = ObsidianOutlineSubtle,
    error = Color(0xFFFF6B6B),
    onError = Color(0xFF2B0000)
)

private fun buildLightColorScheme(accent: CorinAccentPreset): ColorScheme = lightColorScheme(
    primary = accent.lightPrimary,
    onPrimary = Color.White,
    primaryContainer = accent.darkPrimary.copy(alpha = 0.22f),
    onPrimaryContainer = TextPrimaryLight,
    secondary = RoseGoldLight,
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFF8E2D8),
    onSecondaryContainer = Color(0xFF2B1209),
    tertiary = CrimsonRedLight,
    onTertiary = Color.White,
    background = DaylightCanvas,
    onBackground = TextPrimaryLight,
    surface = DaylightSurface,
    onSurface = TextPrimaryLight,
    surfaceVariant = DaylightSurfaceElevated,
    onSurfaceVariant = TextSecondaryLight,
    outline = DaylightOutline
)

val CorinShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(10.dp),
    medium = RoundedCornerShape(14.dp),
    large = RoundedCornerShape(20.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun CorinTvTheme(
    darkTheme: Boolean = true,
    accentPreset: String = "CRIMSON",
    content: @Composable () -> Unit
) {
    val accent = CorinAccentPreset.fromKey(accentPreset)
    val colorScheme = if (darkTheme) buildDarkColorScheme(accent) else buildLightColorScheme(accent)
    MaterialTheme(
        colorScheme = colorScheme,
        typography = CorinTypography,
        shapes = CorinShapes,
        content = content
    )
}
