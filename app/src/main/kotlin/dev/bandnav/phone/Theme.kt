package dev.bandnav.phone

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/** Deep pine, warm paper, and trail yellow for the one thing to do next. */
class Hues(
    val dark: Boolean,
    val ground: Color, val card: Color, val sunk: Color, val line: Color,
    val ink: Color, val muted: Color, val tint: Color, val alert: Color,
    val pine: Color, val pineFar: Color, val pineNear: Color,
    /** Behind the band and the newest route, and the bar at the bottom. */
    val hero: Color, val raised: Color,
) {
    val accent = Color(0xFFFFC800)
    val onAccent = Color(0xFF14241B)
    val onPine = Color(0xFFFBF6EA)
    val onPineMuted = Color(0xFFB9CBBD)
}

private val Light = Hues(
    dark = false, ground = Color(0xFFF4EEE1), card = Color(0xFFFFFCF5), sunk = Color(0xFFEAE3D2), line = Color(0xFFDDD4C0),
    ink = Color(0xFF16241C), muted = Color(0xFF55645A), tint = Color(0xFF1C5A41), alert = Color(0xFFA83A1B),
    pine = Color(0xFF173D2E), pineFar = Color(0xFF245A44), pineNear = Color(0xFF102C21),
    hero = Color(0xFFCFE3D3), raised = Color(0xFFD5E6D8),
)
private val Dark = Hues(
    dark = true, ground = Color(0xFF0B1510), card = Color(0xFF16251D), sunk = Color(0xFF203229), line = Color(0xFF2D4136),
    ink = Color(0xFFF2EDDF), muted = Color(0xFFA9B8AC), tint = Color(0xFF9FD3B4), alert = Color(0xFFFF9D7A),
    pine = Color(0xFF12291F), pineFar = Color(0xFF1B3F2F), pineNear = Color(0xFF0C1C15),
    hero = Color(0xFF1C4433), raised = Color(0xFF2B4738),
)

val LocalHues = staticCompositionLocalOf { Light }
val hues: Hues @Composable get() = LocalHues.current

private val Barlow = FontFamily(Font(R.font.barlow_medium, FontWeight.Medium), Font(R.font.barlow_semibold, FontWeight.SemiBold))
private val Narrow = FontFamily(Font(R.font.barlow_semi_condensed_semibold, FontWeight.SemiBold), Font(R.font.barlow_semi_condensed_bold, FontWeight.Bold))

object Type {
    private fun style(family: FontFamily, weight: FontWeight, size: TextUnit, line: TextUnit) =
        TextStyle(fontFamily = family, fontWeight = weight, fontSize = size, lineHeight = line, fontFeatureSettings = "tnum")

    val screen = style(Narrow, FontWeight.Bold, 36.sp, 40.sp)
    val title = style(Narrow, FontWeight.Bold, 24.sp, 29.sp)
    val heading = style(Narrow, FontWeight.SemiBold, 21.sp, 26.sp)
    val figure = style(Narrow, FontWeight.Bold, 32.sp, 36.sp)
    val body = style(Barlow, FontWeight.Medium, 17.sp, 24.sp)
    val strong = style(Barlow, FontWeight.SemiBold, 17.sp, 23.sp)
    val small = style(Barlow, FontWeight.Medium, 15.sp, 20.sp)
    val label = style(Narrow, FontWeight.SemiBold, 16.sp, 20.sp)
    val button = style(Barlow, FontWeight.SemiBold, 19.sp, 24.sp)
}

@Composable
fun BandNavTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val h = if (dark) Dark else Light
    val colours = (if (dark) darkColorScheme() else lightColorScheme()).copy(
        primary = h.tint, onPrimary = if (dark) h.pineNear else h.onPine, primaryContainer = h.sunk, onPrimaryContainer = h.ink,
        secondary = h.tint, secondaryContainer = h.sunk, onSecondaryContainer = h.ink, background = h.ground, onBackground = h.ink,
        surface = h.card, onSurface = h.ink, surfaceVariant = h.sunk, onSurfaceVariant = h.muted, surfaceTint = h.card,
        surfaceContainer = h.card, surfaceContainerLow = h.card, surfaceContainerLowest = h.card, surfaceContainerHigh = h.card, surfaceContainerHighest = h.sunk,
        outline = h.muted, outlineVariant = h.line, error = h.alert,
    )
    val type = Typography(
        bodyLarge = Type.body, bodyMedium = Type.body, bodySmall = Type.small, labelLarge = Type.strong, labelMedium = Type.small, labelSmall = Type.small,
        titleLarge = Type.title, titleMedium = Type.heading, titleSmall = Type.strong, headlineSmall = Type.title,
    )
    MaterialTheme(colours, typography = type) {
        CompositionLocalProvider(LocalHues provides h, LocalContentColor provides h.ink, content = content)
    }
}
