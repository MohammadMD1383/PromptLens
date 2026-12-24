package com.example.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp
import com.example.R

val VazirmatnFamily = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
    Font(R.font.vazirmatn_semibold, FontWeight.SemiBold),
    Font(R.font.vazirmatn_bold, FontWeight.Bold)
)

/** For file names, image tokens and prompt text only. It has no Persian glyphs. */
val JetBrainsMonoFamily = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium),
    Font(R.font.jetbrains_mono, FontWeight.Bold)
)

// Letter spacing stays at zero in every style: any other value breaks the joins between
// Persian letters.
private fun style(size: TextUnit, line: TextUnit, weight: FontWeight) = TextStyle(
    fontFamily = VazirmatnFamily,
    fontWeight = weight,
    fontSize = size,
    lineHeight = line,
    letterSpacing = 0.sp
)

/** Material 3 type scale, with taller lines for Persian ascenders and dots. */
val PromptLensTypography = Typography(
    displayLarge = style(57.sp, 76.sp, FontWeight.Normal),
    displayMedium = style(45.sp, 62.sp, FontWeight.Normal),
    displaySmall = style(36.sp, 52.sp, FontWeight.Normal),
    headlineLarge = style(32.sp, 46.sp, FontWeight.Medium),
    headlineMedium = style(28.sp, 42.sp, FontWeight.Medium),
    headlineSmall = style(24.sp, 36.sp, FontWeight.Medium),
    titleLarge = style(22.sp, 34.sp, FontWeight.Medium),
    titleMedium = style(16.sp, 26.sp, FontWeight.Medium),
    titleSmall = style(14.sp, 22.sp, FontWeight.Medium),
    bodyLarge = style(16.sp, 28.sp, FontWeight.Normal),
    bodyMedium = style(14.sp, 24.sp, FontWeight.Normal),
    bodySmall = style(12.sp, 20.sp, FontWeight.Normal),
    labelLarge = style(14.sp, 20.sp, FontWeight.Medium),
    labelMedium = style(12.sp, 18.sp, FontWeight.Medium),
    labelSmall = style(11.sp, 16.sp, FontWeight.Medium),
    displayLargeEmphasized = style(57.sp, 76.sp, FontWeight.Medium),
    displayMediumEmphasized = style(45.sp, 62.sp, FontWeight.Medium),
    displaySmallEmphasized = style(36.sp, 52.sp, FontWeight.Medium),
    headlineLargeEmphasized = style(32.sp, 46.sp, FontWeight.Bold),
    headlineMediumEmphasized = style(28.sp, 42.sp, FontWeight.Bold),
    headlineSmallEmphasized = style(24.sp, 36.sp, FontWeight.Bold),
    titleLargeEmphasized = style(22.sp, 34.sp, FontWeight.Bold),
    titleMediumEmphasized = style(16.sp, 26.sp, FontWeight.Bold),
    titleSmallEmphasized = style(14.sp, 22.sp, FontWeight.Bold),
    bodyLargeEmphasized = style(16.sp, 28.sp, FontWeight.Medium),
    bodyMediumEmphasized = style(14.sp, 24.sp, FontWeight.Medium),
    bodySmallEmphasized = style(12.sp, 20.sp, FontWeight.Medium),
    labelLargeEmphasized = style(14.sp, 20.sp, FontWeight.Bold),
    labelMediumEmphasized = style(12.sp, 18.sp, FontWeight.Bold),
    labelSmallEmphasized = style(11.sp, 16.sp, FontWeight.Bold)
)
