package com.huealarmsync.app

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

// Philips Hue-inspired dark & light palettes
private val HueBlueDark = Color(0xFF0A66FF)
private val HueBlueContainerDark = Color(0xFF102A54)
private val HueBgDark = Color(0xFF121316)
private val HueSurfaceDark = Color(0xFF1C1E22)
private val HueSurfaceHighDark = Color(0xFF282B32)
private val HueSurfaceHighestDark = Color(0xFF353942)
private val HueOutlineDark = Color(0xFF3A3E48)
private val HueOutlineVariantDark = Color(0xFF2B2E36)
private val HueOnSurfaceDark = Color(0xFFF3F4F6)
private val HueOnSurfaceVariantDark = Color(0xFF9EA4B0)

private val HueBlueLight = Color(0xFF0A5CE6)
private val HueBlueContainerLight = Color(0xFFDCE8FF)
private val HueBgLight = Color(0xFFF4F6FA)
private val HueSurfaceLight = Color(0xFFFFFFFF)
private val HueSurfaceHighLight = Color(0xFFECEFF5)
private val HueSurfaceHighestLight = Color(0xFFE1E5EE)
private val HueOutlineLight = Color(0xFFC5CBD6)
private val HueOutlineVariantLight = Color(0xFFDCE1EA)
private val HueOnSurfaceLight = Color(0xFF14161A)
private val HueOnSurfaceVariantLight = Color(0xFF5A6170)

val HueDarkColorScheme = darkColorScheme(
    primary = HueBlueDark,
    onPrimary = Color.White,
    primaryContainer = HueBlueContainerDark,
    onPrimaryContainer = Color(0xFFD6E5FF),
    secondary = Color(0xFF6BA5FF),
    onSecondary = Color(0xFF002A63),
    secondaryContainer = Color(0xFF1E2636),
    onSecondaryContainer = Color(0xFFDCE7FF),
    background = HueBgDark,
    onBackground = HueOnSurfaceDark,
    surface = HueSurfaceDark,
    onSurface = HueOnSurfaceDark,
    surfaceVariant = HueSurfaceHighDark,
    onSurfaceVariant = HueOnSurfaceVariantDark,
    surfaceContainerLowest = HueBgDark,
    surfaceContainerLow = HueSurfaceDark,
    surfaceContainer = HueSurfaceDark,
    surfaceContainerHigh = HueSurfaceHighDark,
    surfaceContainerHighest = HueSurfaceHighestDark,
    outline = HueOutlineDark,
    outlineVariant = HueOutlineVariantDark
)

val HueLightColorScheme = lightColorScheme(
    primary = HueBlueLight,
    onPrimary = Color.White,
    primaryContainer = HueBlueContainerLight,
    onPrimaryContainer = Color(0xFF002466),
    secondary = Color(0xFF2D6CDF),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE7EFFD),
    onSecondaryContainer = Color(0xFF122C5C),
    background = HueBgLight,
    onBackground = HueOnSurfaceLight,
    surface = HueSurfaceLight,
    onSurface = HueOnSurfaceLight,
    surfaceVariant = HueSurfaceHighLight,
    onSurfaceVariant = HueOnSurfaceVariantLight,
    surfaceContainerLowest = HueSurfaceLight,
    surfaceContainerLow = HueSurfaceLight,
    surfaceContainer = HueSurfaceHighLight,
    surfaceContainerHigh = HueSurfaceHighLight,
    surfaceContainerHighest = HueSurfaceHighestLight,
    outline = HueOutlineLight,
    outlineVariant = HueOutlineVariantLight
)

// Sunrise & Basic style swatch colors (semantic visual palette)
val SunriseGradientColors = listOf(
    Color(0xFF0C366B),
    Color(0xFF4F9EE3),
    Color(0xFFFEDBA8),
    Color(0xFFFFAC63),
    Color(0xFFF6D6AA)
)

val BasicGradientColors = listOf(
    Color(0xFFFFF8E6),
    Color(0xFFFFDF9E),
    Color(0xFFF5B85B)
)

@Composable
fun HueAlarmSyncTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit
) {
    MaterialTheme(
        colorScheme = if (darkTheme) HueDarkColorScheme else HueLightColorScheme,
        content = content
    )
}
