package io.github.sayururehan.wally.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

private val Light = lightColorScheme(
    primary = Color(0xFF0F5C52), onPrimary = Color.White,
    primaryContainer = Color(0xFFCFE8E2), onPrimaryContainer = Color(0xFF06302A),
    secondaryContainer = Color(0xFFDDEAE6), onSecondaryContainer = Color(0xFF16332D),
    tertiaryContainer = Color(0xFFFBE9C6), onTertiaryContainer = Color(0xFF4A3203),
    background = Color(0xFFF6F9F7), onBackground = Color(0xFF14201D),
    surface = Color(0xFFF6F9F7), onSurface = Color(0xFF14201D),
    surfaceVariant = Color(0xFFE3EBE8), onSurfaceVariant = Color(0xFF50605B),
    surfaceContainer = Color(0xFFECF2EF), surfaceContainerHigh = Color(0xFFE6EDEA),
    surfaceContainerHighest = Color(0xFFE0E8E5), surfaceContainerLow = Color.White,
    outline = Color(0xFF7A8984), outlineVariant = Color(0xFFD3DDD9),
)
private val Dark = darkColorScheme(
    primary = Color(0xFF86D5C8), onPrimary = Color(0xFF04332C),
    primaryContainer = Color(0xFF1B4B43), onPrimaryContainer = Color(0xFFCFEDE6),
    secondaryContainer = Color(0xFF2A3B37), onSecondaryContainer = Color(0xFFD7E6E1),
    tertiaryContainer = Color(0xFF4B3A14), onTertiaryContainer = Color(0xFFFBE3B0),
    background = Color(0xFF111816), onBackground = Color(0xFFE2EAE7),
    surface = Color(0xFF111816), onSurface = Color(0xFFE2EAE7),
    surfaceVariant = Color(0xFF2A3431), onSurfaceVariant = Color(0xFFA9B8B3),
    surfaceContainer = Color(0xFF1A2220), surfaceContainerHigh = Color(0xFF212B28),
    surfaceContainerHighest = Color(0xFF2A3431), surfaceContainerLow = Color(0xFF18201E),
    outline = Color(0xFF84938E), outlineVariant = Color(0xFF35413D),
)

/** Bars in charts. One colour, because each chart shows one thing. */
val chartColor: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFF2DB5A3) else Color(0xFF0D9488)

private val base = Typography()
private const val TABULAR = "tnum" // Digits line up in columns.
private val Type = base.copy(
    displayMedium = base.displayMedium.copy(fontSize = 44.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1).sp, fontFeatureSettings = TABULAR),
    titleMedium = base.titleMedium.copy(fontWeight = FontWeight.SemiBold),
    bodyLarge = base.bodyLarge.copy(letterSpacing = 0.sp, fontFeatureSettings = TABULAR),
    bodyMedium = base.bodyMedium.copy(letterSpacing = 0.sp, fontFeatureSettings = TABULAR),
)

@Composable
fun WallyTheme(content: @Composable () -> Unit) =
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) Dark else Light, typography = Type, content = content)
