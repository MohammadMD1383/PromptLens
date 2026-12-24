package com.example.ui.theme

import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.ui.graphics.Color

// Roles used across the app:
//   primary    botanical green: main actions, feature requests, selection
//   secondary  quiet sage: selected toggles, tonal buttons
//   tertiary   terracotta: bug reports
//   error      deletion and failures only

internal val PromptLensLightColors = lightColorScheme(
    primary = Color(0xFF33623F),
    onPrimary = Color(0xFFFFFFFF),
    primaryContainer = Color(0xFFB9EFC1),
    onPrimaryContainer = Color(0xFF1A4928),
    inversePrimary = Color(0xFF9DD3A6),
    secondary = Color(0xFF516350),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFD3E8D0),
    onSecondaryContainer = Color(0xFF394B39),
    tertiary = Color(0xFF964835),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFFFDAD1),
    onTertiaryContainer = Color(0xFF773220),
    background = Color(0xFFFBF9F3),
    onBackground = Color(0xFF1B1C18),
    surface = Color(0xFFFBF9F3),
    onSurface = Color(0xFF1B1C18),
    surfaceVariant = Color(0xFFE2E3D8),
    onSurfaceVariant = Color(0xFF45483F),
    surfaceTint = Color(0xFF33623F),
    inverseSurface = Color(0xFF30312C),
    inverseOnSurface = Color(0xFFF3F1EA),
    outline = Color(0xFF75786E),
    outlineVariant = Color(0xFFC6C8BC),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFFFFFDF8),
    surfaceDim = Color(0xFFDCDAD3),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF6F3EC),
    surfaceContainer = Color(0xFFF0EEE7),
    surfaceContainerHigh = Color(0xFFEAE8E1),
    surfaceContainerHighest = Color(0xFFE4E2DB),
    error = Color(0xFFBA1A1A),
    onError = Color(0xFFFFFFFF),
    errorContainer = Color(0xFFFFDAD6),
    onErrorContainer = Color(0xFF93000A)
)

internal val PromptLensDarkColors = darkColorScheme(
    primary = Color(0xFF9DD3A6),
    onPrimary = Color(0xFF023917),
    primaryContainer = Color(0xFF1C4F2D),
    onPrimaryContainer = Color(0xFFB9EFC1),
    inversePrimary = Color(0xFF33623F),
    secondary = Color(0xFFB8CCB5),
    onSecondary = Color(0xFF243424),
    secondaryContainer = Color(0xFF3A4B39),
    onSecondaryContainer = Color(0xFFD3E8D0),
    tertiary = Color(0xFFFFB4A1),
    onTertiary = Color(0xFF5A1C0D),
    tertiaryContainer = Color(0xFF773220),
    onTertiaryContainer = Color(0xFFFFDAD1),
    background = Color(0xFF12140F),
    onBackground = Color(0xFFE3E3DB),
    surface = Color(0xFF12140F),
    onSurface = Color(0xFFE3E3DB),
    surfaceVariant = Color(0xFF45483F),
    onSurfaceVariant = Color(0xFFC6C8BC),
    surfaceTint = Color(0xFF9DD3A6),
    inverseSurface = Color(0xFFE3E3DB),
    inverseOnSurface = Color(0xFF30312C),
    outline = Color(0xFF8F9287),
    outlineVariant = Color(0xFF45483F),
    scrim = Color(0xFF000000),
    surfaceBright = Color(0xFF383A34),
    surfaceDim = Color(0xFF12140F),
    surfaceContainerLowest = Color(0xFF0D0F0A),
    surfaceContainerLow = Color(0xFF1B1C18),
    surfaceContainer = Color(0xFF1F201B),
    surfaceContainerHigh = Color(0xFF292B26),
    surfaceContainerHighest = Color(0xFF343630),
    error = Color(0xFFFFB4AB),
    onError = Color(0xFF690005),
    errorContainer = Color(0xFF93000A),
    onErrorContainer = Color(0xFFFFDAD6)
)

/** Recording is red whatever the wallpaper colors are, as in every camera and recorder app. */
val RecordingRed = Color(0xFFD33B2F)

/** Backs text and icons that sit on top of a photo or the live camera. */
val PhotoScrim = Color(0xA6101210)
