package com.kindred.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

// Palette from docs/DESIGN.md: warm paper / plum-black, coral from the app icon, amber for story moments.
private val Light = lightColorScheme(
    primary = Color(0xFFB8482F), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDBD1), onPrimaryContainer = Color(0xFF3D0F05),
    secondary = Color(0xFF775750), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFDAD2), onSecondaryContainer = Color(0xFF2C1510),
    tertiary = Color(0xFF8A5A00), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDDB0), onTertiaryContainer = Color(0xFF2C1800),
    background = Color(0xFFFBF6F3), onBackground = Color(0xFF2A1420),
    surface = Color(0xFFFBF6F3), onSurface = Color(0xFF2A1420),
    surfaceVariant = Color(0xFFF3E8E4), onSurfaceVariant = Color(0xFF6C5860),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color(0xFFF8F0EC),
    surfaceContainer = Color(0xFFF3E8E4), surfaceContainerHigh = Color(0xFFEDE1DC), surfaceContainerHighest = Color(0xFFE7DAD5),
    outline = Color(0xFFA08C90), outlineVariant = Color(0xFFDCCBC5),
    error = Color(0xFFB3261E), onError = Color.White,
)

private val Dark = darkColorScheme(
    primary = Color(0xFFF2856C), onPrimary = Color(0xFF3D0F05),
    primaryContainer = Color(0xFF6E2A1A), onPrimaryContainer = Color(0xFFFFDBD1),
    secondary = Color(0xFFE7BDB3), onSecondary = Color(0xFF442A24),
    secondaryContainer = Color(0xFF5D3F39), onSecondaryContainer = Color(0xFFFFDAD2),
    tertiary = Color(0xFFF0C46E), onTertiary = Color(0xFF462B00),
    tertiaryContainer = Color(0xFF643F00), onTertiaryContainer = Color(0xFFFFDDB0),
    background = Color(0xFF170A10), onBackground = Color(0xFFF6ECE8),
    surface = Color(0xFF170A10), onSurface = Color(0xFFF6ECE8),
    surfaceVariant = Color(0xFF311E27), onSurfaceVariant = Color(0xFFBCA6AD),
    surfaceContainerLowest = Color(0xFF12070C), surfaceContainerLow = Color(0xFF1E1016),
    surfaceContainer = Color(0xFF22121A), surfaceContainerHigh = Color(0xFF2C1A23), surfaceContainerHighest = Color(0xFF37242D),
    outline = Color(0xFF8C767D), outlineVariant = Color(0xFF4B323C),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
)

private val Serif = FontFamily.Serif
private val base = Typography()

/** Serif for headlines and names (the story feel), system sans for everything else. */
val KindredTypography = Typography(
    displaySmall = base.displaySmall.copy(fontFamily = Serif, fontWeight = FontWeight.SemiBold),
    headlineLarge = base.headlineLarge.copy(fontFamily = Serif, fontWeight = FontWeight.SemiBold),
    headlineMedium = base.headlineMedium.copy(fontFamily = Serif, fontWeight = FontWeight.SemiBold),
    headlineSmall = base.headlineSmall.copy(fontFamily = Serif, fontWeight = FontWeight.SemiBold),
    titleLarge = base.titleLarge.copy(fontFamily = Serif, fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(lineHeight = 24.sp),
    bodyMedium = base.bodyMedium.copy(lineHeight = 21.sp),
)

/** Narration (the scene lines in a story). */
val SceneStyle = TextStyle(fontFamily = Serif, fontStyle = androidx.compose.ui.text.font.FontStyle.Italic, fontSize = 16.sp, lineHeight = 24.sp)

@Composable
fun KindredTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) Dark else Light, typography = KindredTypography, content = content)
}
