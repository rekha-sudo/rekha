package com.diaryofad.app.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Palette: a deep indigo ink against its complement, antique gold, on warm parchment. Card tints
 * are six muted hues spaced around the wheel at equal saturation so they sit together calmly.
 */
private val Parchment = Color(0xFFF7F1E5)
private val Paper = Color(0xFFFFFBF3)
private val Ink = Color(0xFF26283A)
private val Indigo = Color(0xFF2E3A59)
private val Gold = Color(0xFFC8962E)
private val Sage = Color(0xFF5F7F6B)

private val LightScheme = lightColorScheme(
    primary = Indigo, onPrimary = Color(0xFFFFF8E7),
    primaryContainer = Color(0xFFDCE2F2), onPrimaryContainer = Indigo,
    secondary = Gold, onSecondary = Color(0xFF2B2007),
    secondaryContainer = Color(0xFFF3E3B8), onSecondaryContainer = Color(0xFF3A2A06),
    tertiary = Sage, onTertiary = Color.White,
    background = Parchment, onBackground = Ink,
    surface = Paper, onSurface = Ink,
    surfaceVariant = Color(0xFFEDE5D3), onSurfaceVariant = Color(0xFF5B5A66),
    surfaceContainer = Color(0xFFF2EBDB), surfaceContainerHigh = Color(0xFFEDE5D3),
    outline = Color(0xFFB9AE95), outlineVariant = Color(0xFFDDD3BC),
    error = Color(0xFFA33A3A),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFE2B85C), onPrimary = Color(0xFF2B2007),
    primaryContainer = Color(0xFF3B3320), onPrimaryContainer = Color(0xFFF3E3B8),
    secondary = Color(0xFF9DB4E0), onSecondary = Color(0xFF10192E),
    secondaryContainer = Color(0xFF263250), onSecondaryContainer = Color(0xFFDCE2F2),
    tertiary = Color(0xFF9CC3A9), onTertiary = Color(0xFF10211A),
    background = Color(0xFF14151D), onBackground = Color(0xFFEDE6D6),
    surface = Color(0xFF1B1D29), onSurface = Color(0xFFEDE6D6),
    surfaceVariant = Color(0xFF262838), onSurfaceVariant = Color(0xFFB7B3A6),
    surfaceContainer = Color(0xFF202233), surfaceContainerHigh = Color(0xFF282A3C),
    outline = Color(0xFF6C6A63), outlineVariant = Color(0xFF3A3C4E),
    error = Color(0xFFE08A8A),
)

private val LightTints = listOf(
    Color(0xFFF3E3B8), Color(0xFFD5E3CF), Color(0xFFEFCFCB),
    Color(0xFFCFDDEB), Color(0xFFDDD3EA), Color(0xFFF4D9C0),
)
private val DarkTints = listOf(
    Color(0xFF3A3524), Color(0xFF2B3A2F), Color(0xFF44292B),
    Color(0xFF26364A), Color(0xFF342E47), Color(0xFF45331F),
)

class DiaryExtras(val dark: Boolean) {
    fun tint(id: String): Color {
        val list = if (dark) DarkTints else LightTints
        return list[(id.hashCode() and Int.MAX_VALUE) % list.size]
    }

    val pageLine: Color get() = if (dark) Color(0x33B7C4E8) else Color(0x40507AA8)
    val marginLine: Color get() = if (dark) Color(0x55C98A8A) else Color(0x66C0605A)
    val page: Color get() = if (dark) Color(0xFF1B1D29) else Color(0xFFFFFBF0)
}

val LocalExtras = staticCompositionLocalOf { DiaryExtras(false) }

object Fonts {
    val Serif = FontFamily.Serif
}

private val AppTypography = Typography().let { base ->
    base.copy(
        displaySmall = base.displaySmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
        headlineMedium = base.headlineMedium.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold),
        headlineSmall = base.headlineSmall.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold),
        titleLarge = base.titleLarge.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold),
        titleMedium = base.titleMedium.copy(fontFamily = FontFamily.Serif, fontWeight = FontWeight.SemiBold),
        labelSmall = base.labelSmall.copy(letterSpacing = 0.3.sp),
    )
}

val EditorTextStyle = TextStyle(fontFamily = FontFamily.Serif, fontSize = 18.sp, lineHeight = 32.sp)

@Composable
fun DiaryTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalExtras provides DiaryExtras(dark)) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = AppTypography,
            content = content,
        )
    }
}
