@file:OptIn(ExperimentalTextApi::class)

package io.github.sayururehan.wally.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.sayururehan.wally.R

// Wally's look. The rules behind it are in docs/design-system.md.

private val Light = lightColorScheme(
    primary = Color(0xFF0F5C52), onPrimary = Color.White,
    primaryContainer = Color(0xFF0F5C52), onPrimaryContainer = Color.White,
    secondaryContainer = Color(0xFFE9EDEB), onSecondaryContainer = Color(0xFF17201D),
    tertiary = Color(0xFF8A5200), error = Color(0xFFB3261E),
    background = Color(0xFFF5F7F6), onBackground = Color(0xFF17201D),
    surface = Color(0xFFF5F7F6), onSurface = Color(0xFF17201D),
    surfaceVariant = Color(0xFFE9EDEB), onSurfaceVariant = Color(0xFF56635E),
    surfaceContainerLowest = Color.White, surfaceContainerLow = Color.White, surfaceContainer = Color(0xFFF5F7F6),
    surfaceContainerHigh = Color(0xFFFFFFFF), surfaceContainerHighest = Color(0xFFE9EDEB),
    inverseSurface = Color(0xFF17201D), inverseOnSurface = Color(0xFFF5F7F6), inversePrimary = Color(0xFF7FD1C2),
    outline = Color(0xFF87958F), outlineVariant = Color(0xFFD9DFDC),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF7FD1C2), onPrimary = Color(0xFF04332C),
    primaryContainer = Color(0xFF7FD1C2), onPrimaryContainer = Color(0xFF04332C),
    secondaryContainer = Color(0xFF35403C), onSecondaryContainer = Color(0xFFE7ECEA),
    tertiary = Color(0xFFE8B25C), error = Color(0xFFF2B8B5),
    background = Color(0xFF101513), onBackground = Color(0xFFE7ECEA),
    surface = Color(0xFF101513), onSurface = Color(0xFFE7ECEA),
    surfaceVariant = Color(0xFF35403C), onSurfaceVariant = Color(0xFFAAB6B1),
    surfaceContainerLowest = Color(0xFF101513), surfaceContainerLow = Color(0xFF232C29), surfaceContainer = Color(0xFF101513),
    surfaceContainerHigh = Color(0xFF232C29), surfaceContainerHighest = Color(0xFF35403C),
    inverseSurface = Color(0xFFE7ECEA), inverseOnSurface = Color(0xFF17201D), inversePrimary = Color(0xFF0F5C52),
    outline = Color(0xFF74827D), outlineVariant = Color(0xFF35403C),
)

private val LocalDark = staticCompositionLocalOf { false }

/** The page behind everything, also used before the first screen is drawn. */
fun pageColor(dark: Boolean) = (if (dark) Dark else Light).background

/** The neutral bars in a chart. The accent is for the one bar being talked about. */
val barColor: Color @Composable get() = if (LocalDark.current) Color(0xFF74827D) else Color(0xFF87958F)
/** Close to a limit, or worth checking. */
val warnColor: Color @Composable get() = MaterialTheme.colorScheme.tertiary
val muted: Color @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

// All digits in this font have the same width, so amounts line up.
private fun font(w: Int) = Font(R.font.hanken_grotesk, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
private val Hanken = FontFamily(font(400), font(500), font(600))
private fun style(size: Int, line: Int, weight: Int = 400, spacing: Double = 0.0) =
    TextStyle(fontFamily = Hanken, fontWeight = FontWeight(weight), fontSize = size.sp, lineHeight = line.sp, letterSpacing = spacing.sp)

private val figure = style(44, 50, 600, -1.2)
private val screenTitle = style(28, 34, 600, -0.4)
private val title = style(18, 24, 600)
private val label = style(16, 22, 500)
private val body = style(16, 23)
private val small = style(14, 20)
private val tiny = style(13, 18, 500)

private val Type = Typography(
    displayLarge = figure, displayMedium = figure, displaySmall = figure,
    headlineLarge = screenTitle, headlineMedium = screenTitle, headlineSmall = style(22, 28, 600),
    titleLarge = style(20, 26, 600), titleMedium = title, titleSmall = style(15, 20, 600),
    bodyLarge = body, bodyMedium = small, bodySmall = tiny.copy(fontWeight = FontWeight.Normal),
    labelLarge = label.copy(fontSize = 15.sp), labelMedium = tiny, labelSmall = tiny,
)
private val Rounded = Shapes(
    extraSmall = RoundedCornerShape(8.dp), small = RoundedCornerShape(8.dp), medium = RoundedCornerShape(12.dp),
    large = RoundedCornerShape(16.dp), extraLarge = RoundedCornerShape(20.dp),
)

@Composable
fun WallyTheme(dark: Boolean, content: @Composable () -> Unit) = CompositionLocalProvider(LocalDark provides dark) {
    MaterialTheme(colorScheme = if (dark) Dark else Light, typography = Type, shapes = Rounded, content = content)
}
