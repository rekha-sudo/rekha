package com.diaryofad.app.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Omnitrix-inspired palette: near-black panels, a neon green primary, and one hot orange used
 * sparingly for alerts and reminders. Card accents are six saturated hues spread around the wheel.
 */
object Ben {
    val Green = Color(0xFF4DFF3A)
    val GreenDeep = Color(0xFF0A7D1A)
    val Black = Color(0xFF070A08)
    val Panel = Color(0xFF0E1410)
    val Orange = Color(0xFFFF8A1F)
    val Cyan = Color(0xFF2EC4FF)
}

private val DarkScheme = darkColorScheme(
    primary = Ben.Green, onPrimary = Color(0xFF021004),
    primaryContainer = Color(0xFF123A1A), onPrimaryContainer = Color(0xFFC4FFC2),
    secondary = Ben.Orange, onSecondary = Color(0xFF2B1400),
    secondaryContainer = Color(0xFF4A2A08), onSecondaryContainer = Color(0xFFFFDDB8),
    tertiary = Ben.Cyan, onTertiary = Color(0xFF00212D),
    background = Ben.Black, onBackground = Color(0xFFE6FFE8),
    surface = Ben.Panel, onSurface = Color(0xFFE6FFE8),
    surfaceVariant = Color(0xFF18221B), onSurfaceVariant = Color(0xFF9BB5A0),
    surfaceContainer = Color(0xFF121A15), surfaceContainerHigh = Color(0xFF1A251E),
    outline = Color(0xFF3C5442), outlineVariant = Color(0xFF243126),
    error = Color(0xFFFF5C5C),
)

private val LightScheme = lightColorScheme(
    primary = Ben.GreenDeep, onPrimary = Color.White,
    primaryContainer = Color(0xFFC9F7C4), onPrimaryContainer = Color(0xFF04380C),
    secondary = Color(0xFFD9730D), onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE2C2), onSecondaryContainer = Color(0xFF3B1D00),
    tertiary = Color(0xFF0A7FA8), onTertiary = Color.White,
    background = Color(0xFFEEF5EE), onBackground = Color(0xFF0C150E),
    surface = Color.White, onSurface = Color(0xFF0C150E),
    surfaceVariant = Color(0xFFE1ECE2), onSurfaceVariant = Color(0xFF4A5E4F),
    surfaceContainer = Color(0xFFE8F1E8), surfaceContainerHigh = Color(0xFFDDEADF),
    outline = Color(0xFF8AA48F), outlineVariant = Color(0xFFC5D6C7),
    error = Color(0xFFB3261E),
)

private val DarkAccents = listOf(
    Color(0xFF39FF14), Color(0xFFFF8A1F), Color(0xFF2EC4FF),
    Color(0xFFFF4D5E), Color(0xFFB565FF), Color(0xFFFFD60A),
)
private val LightAccents = listOf(
    Color(0xFF1FB10A), Color(0xFFE5740B), Color(0xFF0A8FC4),
    Color(0xFFE02F44), Color(0xFF8E3DE0), Color(0xFFD9A400),
)

class DiaryExtras(val dark: Boolean) {
    fun accent(id: String): Color {
        val list = if (dark) DarkAccents else LightAccents
        return list[(id.hashCode() and Int.MAX_VALUE) % list.size]
    }

    fun cardBg(id: String): Color =
        if (dark) lerp(Color(0xFF111812), accent(id), 0.14f) else lerp(Color.White, accent(id), 0.14f)

    val glow: Color get() = if (dark) Ben.Green else Color(0xFF1FB10A)
    val pageLine: Color get() = if (dark) Color(0x3339FF14) else Color(0x551FB10A)
    val marginLine: Color get() = if (dark) Color(0x77FF8A1F) else Color(0x88E5740B)
    val page: Color get() = if (dark) Color(0xFF0F1611) else Color(0xFFFDFFFD)
}

val LocalExtras = staticCompositionLocalOf { DiaryExtras(true) }

/** True when the user turned system animations off; skips decorative entrance animations. */
val LocalReduceMotion = staticCompositionLocalOf { false }

private val AppTypography = Typography().let { base ->
    fun TextStyle.punch() = copy(fontFamily = FontFamily.SansSerif, fontWeight = FontWeight.Black, letterSpacing = 0.4.sp)
    base.copy(
        displaySmall = base.displaySmall.punch(),
        headlineMedium = base.headlineMedium.punch(),
        headlineSmall = base.headlineSmall.punch(),
        titleLarge = base.titleLarge.punch(),
        titleMedium = base.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
        labelSmall = base.labelSmall.copy(letterSpacing = 0.3.sp),
    )
}

val EditorTextStyle = TextStyle(fontFamily = FontFamily.Serif, fontSize = 18.sp, lineHeight = 32.sp)

@Composable
fun DiaryTheme(dark: Boolean = true, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalExtras provides DiaryExtras(dark)) {
        MaterialTheme(
            colorScheme = if (dark) DarkScheme else LightScheme,
            typography = AppTypography,
        ) {
            CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides MaterialTheme.colorScheme.onBackground, content = content)
        }
    }
}
