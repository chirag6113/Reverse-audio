package com.kindred.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.kindred.app.R

// Palette from docs/DESIGN.md: warm paper / plum-black, coral from the app icon, amber for story moments.
private val Light = lightColorScheme(
    primary = Color(0xFFB8482F), onPrimary = Color.White,
    primaryContainer = Color(0xFFFFD9DF), onPrimaryContainer = Color(0xFF3F0A12),
    secondary = Color(0xFF775750), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFD9E4), onSecondaryContainer = Color(0xFF3B0A20),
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
    // Rose-coral from the icon; containers are wine/rose instead of brown so selected states read as "Kindred", not mud.
    primary = Color(0xFFFF8F7E), onPrimary = Color(0xFF3F0A12),
    primaryContainer = Color(0xFF5C1F33), onPrimaryContainer = Color(0xFFFFD9DF),
    secondary = Color(0xFFF2A7C0), onSecondary = Color(0xFF4A1229),
    secondaryContainer = Color(0xFF4A2036), onSecondaryContainer = Color(0xFFFFD8E6),
    tertiary = Color(0xFFF0C46E), onTertiary = Color(0xFF462B00),
    tertiaryContainer = Color(0xFF4A3410), onTertiaryContainer = Color(0xFFFFE0A6),
    background = Color(0xFF150910), onBackground = Color(0xFFF7EDEF),
    surface = Color(0xFF150910), onSurface = Color(0xFFF7EDEF),
    surfaceVariant = Color(0xFF33202B), onSurfaceVariant = Color(0xFFC9B3BC),
    surfaceContainerLowest = Color(0xFF10060B), surfaceContainerLow = Color(0xFF1D0F17),
    surfaceContainer = Color(0xFF23131C), surfaceContainerHigh = Color(0xFF2D1A25), surfaceContainerHighest = Color(0xFF382430),
    outline = Color(0xFF8F7882), outlineVariant = Color(0xFF47303B),
    // Pop-up messages, in the app's own colours instead of the default grey.
    inverseSurface = Color(0xFF47303B), inverseOnSurface = Color(0xFFF7EDEF), inversePrimary = Color(0xFFFF8F7E),
    error = Color(0xFFFFB4AB), onError = Color(0xFF690005),
)

/** Playfair Display: headings, names and story narration. */
val Playfair = FontFamily(
    Font(R.font.playfair_600, FontWeight.SemiBold),
    Font(R.font.playfair_700, FontWeight.Bold),
    Font(R.font.playfair_500_italic, FontWeight.Medium, FontStyle.Italic),
)

/** Inter: everything else (body, labels, buttons). */
val Inter = FontFamily(
    Font(R.font.inter_400, FontWeight.Normal),
    Font(R.font.inter_500, FontWeight.Medium),
    Font(R.font.inter_600, FontWeight.SemiBold),
    Font(R.font.inter_700, FontWeight.Bold),
)

private val base = Typography()
private fun TextStyle.inter(weight: FontWeight? = null) = copy(fontFamily = Inter, fontWeight = weight ?: fontWeight)
private fun TextStyle.playfair(weight: FontWeight = FontWeight.Bold) = copy(fontFamily = Playfair, fontWeight = weight)

val KindredTypography = Typography(
    displayLarge = base.displayLarge.playfair(),
    displayMedium = base.displayMedium.playfair(),
    displaySmall = base.displaySmall.playfair().copy(letterSpacing = (-0.5).sp),
    headlineLarge = base.headlineLarge.playfair().copy(letterSpacing = (-0.5).sp),
    headlineMedium = base.headlineMedium.playfair().copy(letterSpacing = (-0.25).sp),
    headlineSmall = base.headlineSmall.playfair(),
    titleLarge = base.titleLarge.playfair(),
    titleMedium = base.titleMedium.inter(FontWeight.SemiBold),
    titleSmall = base.titleSmall.inter(FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.inter().copy(lineHeight = 24.sp),
    bodyMedium = base.bodyMedium.inter().copy(lineHeight = 21.sp),
    bodySmall = base.bodySmall.inter(),
    labelLarge = base.labelLarge.inter(FontWeight.SemiBold),
    labelMedium = base.labelMedium.inter(FontWeight.Medium),
    labelSmall = base.labelSmall.inter(FontWeight.SemiBold).copy(letterSpacing = 0.8.sp),
)

/** Narration (the scene lines in a story). */
val SceneStyle = TextStyle(fontFamily = Playfair, fontWeight = FontWeight.Medium, fontStyle = FontStyle.Italic, fontSize = 17.sp, lineHeight = 26.sp)

@Composable
fun KindredTheme(darkTheme: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (darkTheme) Dark else Light, typography = KindredTypography, content = content)
}
