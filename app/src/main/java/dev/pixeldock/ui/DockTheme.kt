@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package dev.pixeldock.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import dev.pixeldock.R

// ---------------------------------------------------------------- type

private fun variable(res: Int, vararg weights: Int) = FontFamily(
    weights.map { w ->
        Font(res, FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
    },
)

/** Geometric display face for big numerals. */
val Sora = variable(R.font.sora_variable, 100, 200, 300, 400, 500, 600, 700, 800)

/** UI face. */
val Inter = variable(R.font.inter_variable, 300, 400, 500, 600, 700)

/** Live statistics — tabular by design. */
val Mono = variable(R.font.jetbrains_mono_variable, 300, 400, 500, 700)

// ---------------------------------------------------------------- colour

/** Neutral ink on a true-black OLED canvas. */
object Ink {
    val Black = Color(0xFF000000)
    val Text = Color(0xFFF4F4F8)
    val Secondary = Text.copy(alpha = 0.64f)
    val Tertiary = Text.copy(alpha = 0.40f)
    val Faint = Text.copy(alpha = 0.16f)
    val Hairline = Color.White.copy(alpha = 0.10f)
    val Fill = Color.White.copy(alpha = 0.07f)
    val FillStrong = Color.White.copy(alpha = 0.14f)
}

/**
 * A page's mood: the three aurora blobs plus one accent for the active control.
 * Moods are interpolated while the pager is being swiped, so backgrounds morph between pages.
 */
@Immutable
data class Mood(val a: Color, val b: Color, val c: Color, val accent: Color, val glow: Float = 1f) {
    companion object {
        fun lerp(x: Mood, y: Mood, t: Float) = Mood(
            lerp(x.a, y.a, t), lerp(x.b, y.b, t), lerp(x.c, y.c, t), lerp(x.accent, y.accent, t),
            x.glow + (y.glow - x.glow) * t,
        )
    }
}

object Moods {
    val Midnight = Mood(Color(0xFF3B2DB8), Color(0xFF7A2E9E), Color(0xFF0E5C7A), Color(0xFFA9B6FF), 0.85f)
    val Ember = Mood(Color(0xFFE2563B), Color(0xFFB8336A), Color(0xFFE59A2F), Color(0xFFFF9D6C))
    val Bloom = Mood(Color(0xFF1FAE8A), Color(0xFF2A7FC4), Color(0xFF7BD389), Color(0xFF7DF0C2))
    val Neon = Mood(Color(0xFF6B2BFF), Color(0xFF0FB6D6), Color(0xFFB0249A), Color(0xFF8FE9FF))
    val LampOff = Mood(Color(0xFF1C2333), Color(0xFF241C30), Color(0xFF132A2A), Color(0xFFB8C0D0), 0.5f)
    val Paused = Mood(Color(0xFF4B4F63), Color(0xFF5B4560), Color(0xFF3B5160), Color(0xFFD4D7E6), 0.7f)
}

/** Kelvin-ish white for Tuya temp 0 (warm) .. 1000 (cool). */
fun whiteFor(temp: Int): Color {
    val t = (temp / 1000f).coerceIn(0f, 1f)
    val warm = Color(0xFFFFA654)
    val neutral = Color(0xFFFFF1DE)
    val cool = Color(0xFFCFE2FF)
    return if (t < 0.5f) lerp(warm, neutral, t * 2) else lerp(neutral, cool, (t - 0.5f) * 2)
}

fun hsv(h: Float, s: Float, v: Float = 1f): Color = Color.hsv(h.mod(360f), s.coerceIn(0f, 1f), v.coerceIn(0f, 1f))

// ---------------------------------------------------------------- legacy names used by older code

val DockBlack = Ink.Black
val DockText = Ink.Text
val DockDim = Ink.Secondary

// ---------------------------------------------------------------- theme

private val DockColors = darkColorScheme(
    background = Ink.Black,
    surface = Color(0xFF0E0E12),
    onBackground = Ink.Text,
    onSurface = Ink.Text,
    primary = Color(0xFFA9B6FF),
    onPrimary = Ink.Black,
)

private val DockTypography = Typography(
    displayLarge = TextStyle(fontFamily = Sora, fontWeight = FontWeight.Light, fontSize = 96.sp),
    headlineMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 28.sp),
    titleMedium = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 20.sp),
    bodyLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 18.sp),
    labelLarge = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp),
)

@Composable
fun DockTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = DockColors, typography = DockTypography, content = content)
}

/** Text styles used across pages; values follow DockType. */
object Styles {
    val eyebrow = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 1.6.sp, color = Ink.Tertiary)
    val caption = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 15.sp, color = Ink.Secondary)
    val body = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Normal, fontSize = 18.sp, color = Ink.Secondary)
    val label = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, color = Ink.Text)
    val title = TextStyle(fontFamily = Inter, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, color = Ink.Text, letterSpacing = (-0.4).sp)
    val stat = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 22.sp, color = Ink.Text)

    /**
     * Pill labels. Compose's font padding is asymmetric with Inter, so a centred line box reads
     * low; with the padding off, the line box is ascent+descent and Inter's cap-height centre
     * lands exactly on it. Do not add a smaller `lineHeight` here — trimming it pulls the glyphs
     * ~9 dp high (measured on the Pixel 2).
     */
    val pillLabel = TextStyle(
        fontFamily = Inter,
        fontWeight = FontWeight.SemiBold,
        fontSize = 17.sp,
        color = Ink.Text,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
    )
}
