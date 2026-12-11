package com.example.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp

private val GoogleWarmLightColors = lightColorScheme(
    primary = WarmGreenLight,
    onPrimary = WarmGreenOnLight,
    primaryContainer = WarmGreenContainerLight,
    onPrimaryContainer = WarmGreenOnContainerLight,
    secondary = WarmRedLight,
    onSecondary = WarmRedOnLight,
    secondaryContainer = WarmRedContainerLight,
    onSecondaryContainer = WarmRedOnContainerLight,
    tertiary = WarmOliveLight,
    onTertiary = WarmOliveOnLight,
    tertiaryContainer = WarmOliveContainerLight,
    onTertiaryContainer = WarmOliveOnContainerLight,
    background = LightBackground,
    onBackground = LightOnSurface,
    surface = LightSurface,
    onSurface = LightOnSurface,
    surfaceVariant = LightSurfaceVariant,
    onSurfaceVariant = LightOnSurfaceVariant,
    surfaceContainerLowest = LightSurfaceContainerLowest,
    surfaceContainerLow = LightSurfaceContainerLow,
    surfaceContainer = LightSurfaceContainer,
    surfaceContainerHigh = LightSurfaceContainerHigh,
    surfaceContainerHighest = LightSurfaceContainerHighest,
    outline = LightOutline,
    outlineVariant = LightOutlineVariant,
    error = ErrorLight,
    onError = WarmRedOnLight,
    errorContainer = ErrorContainerLight,
    onErrorContainer = WarmRedOnContainerLight
)

private val GoogleWarmDarkColors = darkColorScheme(
    primary = WarmGreenDark,
    onPrimary = WarmGreenOnDark,
    primaryContainer = WarmGreenContainerDark,
    onPrimaryContainer = WarmGreenOnContainerDark,
    secondary = WarmRedDark,
    onSecondary = WarmRedOnDark,
    secondaryContainer = WarmRedContainerDark,
    onSecondaryContainer = WarmRedOnContainerDark,
    tertiary = WarmOliveDark,
    onTertiary = WarmOliveOnDark,
    tertiaryContainer = WarmOliveContainerDark,
    onTertiaryContainer = WarmOliveOnContainerDark,
    background = DarkBackground,
    onBackground = DarkOnSurface,
    surface = DarkSurface,
    onSurface = DarkOnSurface,
    surfaceVariant = DarkSurfaceVariant,
    onSurfaceVariant = DarkOnSurfaceVariant,
    surfaceContainerLowest = DarkSurfaceContainerLowest,
    surfaceContainerLow = DarkSurfaceContainerLow,
    surfaceContainer = DarkSurfaceContainer,
    surfaceContainerHigh = DarkSurfaceContainerHigh,
    surfaceContainerHighest = DarkSurfaceContainerHighest,
    outline = DarkOutline,
    outlineVariant = DarkOutlineVariant,
    error = ErrorDark,
    onError = WarmRedOnDark,
    errorContainer = ErrorContainerDark,
    onErrorContainer = WarmRedOnContainerDark
)

// Clean Material 3 Expressive shape scale (consistent with Google first-party Android 16 apps)
val ExpressiveShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(14.dp),
    medium = RoundedCornerShape(20.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

@Composable
fun PromptLensTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    dynamicColor: Boolean = true,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val colorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (darkTheme) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        darkTheme -> GoogleWarmDarkColors
        else -> GoogleWarmLightColors
    }

    MaterialTheme(
        colorScheme = colorScheme,
        typography = PromptLensTypography,
        shapes = ExpressiveShapes,
        content = content
    )
}
