package com.pendant.mcp

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * "Sunrise" look: warm orange-to-yellow skies, soft beige cards, rounded type and a bright blue
 * call-to-action, with semantic colours for status and for each connected app.
 */
@Immutable
data class PendantColors(
    val ok: Color, val warn: Color, val bad: Color, val muted: Color,
    val calendar: Color, val task: Color, val note: Color, val expense: Color, val meal: Color,
    val card: Color, val cardAlt: Color, val outline: Color,
    val sunTop: Color, val sunBottom: Color, val ink: Color, val pendant: Color,
)

private val LightPalette = PendantColors(
    ok = Color(0xFF1F8A5B), warn = Color(0xFFB8620A), bad = Color(0xFFD23C3C), muted = Color(0xFF6E6A64),
    calendar = Color(0xFF2E5BFF), task = Color(0xFF1F9D67), note = Color(0xFFD99A00), expense = Color(0xFF7B5CF0), meal = Color(0xFFF06A12),
    card = Color(0xFFF3EFE9), cardAlt = Color(0xFFE8E2D8), outline = Color(0xFFE2DCD2),
    sunTop = Color(0xFFFF8F1F), sunBottom = Color(0xFFFFC93A), ink = Color(0xFF2B2926), pendant = Color(0xFFF25A0C),
)

private val DarkPalette = PendantColors(
    ok = Color(0xFF52D39C), warn = Color(0xFFFFB454), bad = Color(0xFFFF7070), muted = Color(0xFFA9A39B),
    calendar = Color(0xFF7D9BFF), task = Color(0xFF52D39C), note = Color(0xFFFFCB5C), expense = Color(0xFFB59CFF), meal = Color(0xFFFF9A55),
    card = Color(0xFF25232B), cardAlt = Color(0xFF302D37), outline = Color(0xFF3A3641),
    sunTop = Color(0xFFD9681A), sunBottom = Color(0xFFE3A52A), ink = Color(0xFFF4EFE8), pendant = Color(0xFFFF7A2E),
)

val LocalPendantColors = staticCompositionLocalOf { LightPalette }

@OptIn(ExperimentalTextApi::class)
private fun nunito(weight: Int) = Font(R.font.nunito, FontWeight(weight), variationSettings = FontVariation.Settings(FontVariation.weight(weight)))

/** Nunito: a rounded, friendly open-source typeface (SIL OFL), bundled in res/font. */
val Nunito = FontFamily(nunito(400), nunito(500), nunito(600), nunito(700), nunito(800))

private val AppTypography = Typography(
    headlineMedium = TextStyle(fontFamily = Nunito, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = (-0.2).sp),
    titleLarge = TextStyle(fontFamily = Nunito, fontSize = 21.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontFamily = Nunito, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold),
    bodyLarge = TextStyle(fontFamily = Nunito, fontSize = 16.sp, lineHeight = 23.sp, fontWeight = FontWeight.Medium),
    bodyMedium = TextStyle(fontFamily = Nunito, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Medium),
    labelLarge = TextStyle(fontFamily = Nunito, fontSize = 16.sp, fontWeight = FontWeight.Bold),
    labelMedium = TextStyle(fontFamily = Nunito, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontFamily = Nunito, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp),
)

@Composable
fun PendantTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val scheme = if (dark) darkColorScheme(
        primary = Color(0xFF7D9BFF), onPrimary = Color(0xFF0B1433),
        primaryContainer = Color(0xFF4A2C14), onPrimaryContainer = Color(0xFFFFDDBF),
        background = Color(0xFF18171C), onBackground = Color(0xFFF4EFE8),
        surface = Color(0xFF18171C), onSurface = Color(0xFFF4EFE8),
        surfaceVariant = Color(0xFF302D37), onSurfaceVariant = Color(0xFFA9A39B),
        surfaceContainer = Color(0xFF1F1D24), error = Color(0xFFFF7070),
    ) else lightColorScheme(
        primary = Color(0xFF2350F5), onPrimary = Color.White,
        primaryContainer = Color(0xFFFFE6CC), onPrimaryContainer = Color(0xFF5A2A00),
        background = Color(0xFFFBF9F6), onBackground = Color(0xFF2B2926),
        surface = Color(0xFFFBF9F6), onSurface = Color(0xFF2B2926),
        surfaceVariant = Color(0xFFF0ECE5), onSurfaceVariant = Color(0xFF6E6A64),
        surfaceContainer = Color(0xFFFFFFFF), error = Color(0xFFD23C3C),
    )
    CompositionLocalProvider(LocalPendantColors provides if (dark) DarkPalette else LightPalette) {
        MaterialTheme(colorScheme = scheme, typography = AppTypography, content = content)
    }
}
