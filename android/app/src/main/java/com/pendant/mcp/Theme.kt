package com.pendant.mcp

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/** Semantic colours on top of Material 3: status + one hue per connected app. */
@Immutable
data class PendantColors(
    val ok: Color, val warn: Color, val bad: Color, val muted: Color,
    val calendar: Color, val task: Color, val note: Color, val expense: Color, val meal: Color,
    val card: Color, val cardAlt: Color, val outline: Color,
)

private val LightPalette = PendantColors(
    ok = Color(0xFF1E8E5A), warn = Color(0xFFB86E00), bad = Color(0xFFD93A3A), muted = Color(0xFF6B7280),
    calendar = Color(0xFF2F6FEB), task = Color(0xFF1E8E5A), note = Color(0xFFC88A00), expense = Color(0xFF7C4DDB), meal = Color(0xFFE0601B),
    card = Color(0xFFFFFFFF), cardAlt = Color(0xFFF1F3F8), outline = Color(0xFFE3E6EE),
)

private val DarkPalette = PendantColors(
    ok = Color(0xFF4CD39A), warn = Color(0xFFFFB454), bad = Color(0xFFFF6B6B), muted = Color(0xFF98A0B0),
    calendar = Color(0xFF6EA2FF), task = Color(0xFF4CD39A), note = Color(0xFFFFCB5C), expense = Color(0xFFB394FF), meal = Color(0xFFFF9A5C),
    card = Color(0xFF1A1E27), cardAlt = Color(0xFF232836), outline = Color(0xFF2C3241),
)

val LocalPendantColors = staticCompositionLocalOf { LightPalette }

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontSize = 26.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.SemiBold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 22.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontSize = 12.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.6.sp),
)

@Composable
fun PendantTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (dark) darkColorScheme(
        primary = Color(0xFF8AB4FF), onPrimary = Color(0xFF0B1A33),
        primaryContainer = Color(0xFF233A66), onPrimaryContainer = Color(0xFFDCE6FF),
        background = Color(0xFF10131A), onBackground = Color(0xFFE8EAF0),
        surface = Color(0xFF10131A), onSurface = Color(0xFFE8EAF0),
        surfaceVariant = Color(0xFF232836), onSurfaceVariant = Color(0xFF98A0B0),
        surfaceContainer = Color(0xFF171B23), error = Color(0xFFFF6B6B),
    ) else lightColorScheme(
        primary = Color(0xFF2F5BD3), onPrimary = Color.White,
        primaryContainer = Color(0xFFDCE6FF), onPrimaryContainer = Color(0xFF0B1F57),
        background = Color(0xFFF6F7FB), onBackground = Color(0xFF151821),
        surface = Color(0xFFF6F7FB), onSurface = Color(0xFF151821),
        surfaceVariant = Color(0xFFEDEFF5), onSurfaceVariant = Color(0xFF6B7280),
        surfaceContainer = Color(0xFFFFFFFF), error = Color(0xFFD93A3A),
    )
    androidx.compose.runtime.CompositionLocalProvider(LocalPendantColors provides if (dark) DarkPalette else LightPalette) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}
