package dev.pixeldock.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import dev.pixeldock.ui.Mood
import kotlinx.coroutines.delay
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

/**
 * A slow, low-cost clock for ambient motion. Ticks at [fps] (default 20) rather than every vsync,
 * because this screen is on 24/7 and slow drift does not need 60 fps.
 */
@Composable
fun rememberAmbientTime(running: Boolean = true, fps: Int = 20): State<Float> =
    produceState(initialValue = (System.currentTimeMillis() % 3_600_000L) / 1000f, running, fps) {
        val frame = 1000L / fps
        while (running) {
            value = (System.currentTimeMillis() % 3_600_000L) / 1000f
            delay(frame)
        }
    }

/**
 * The page background: three soft colour fields drifting on Lissajous paths over true black,
 * then a vignette so foreground text always sits on dark.
 *
 * [mood] is read inside the draw lambda, so swiping (which changes the mood every frame) only
 * re-draws, it never recomposes.
 */
@Composable
fun Aurora(
    mood: () -> Mood,
    modifier: Modifier = Modifier,
    running: Boolean = true,
    intensity: () -> Float = { 1f },
) {
    val time = rememberAmbientTime(running)
    Canvas(modifier.fillMaxSize()) {
        val t = time.value
        val m = mood()
        val k = (intensity() * m.glow).coerceIn(0f, 1.2f)
        blob(m.a, k * 0.55f, t, speed = 0.021f, phase = 0f, rx = 0.32f, ry = 0.30f, cx = 0.28f, cy = 0.38f, r = 0.62f)
        blob(m.b, k * 0.45f, t, speed = 0.017f, phase = 2.1f, rx = 0.30f, ry = 0.34f, cx = 0.74f, cy = 0.62f, r = 0.58f)
        blob(m.c, k * 0.40f, t, speed = 0.013f, phase = 4.2f, rx = 0.36f, ry = 0.26f, cx = 0.55f, cy = 0.20f, r = 0.50f)
        // Vignette: keeps the edges black (OLED-friendly) and the centre readable.
        drawRect(
            Brush.radialGradient(
                0f to Color.Transparent,
                0.55f to Color.Black.copy(alpha = 0.25f),
                1f to Color.Black.copy(alpha = 0.85f),
                center = center,
                radius = max(size.width, size.height) * 0.75f,
            ),
        )
    }
}

private fun DrawScope.blob(
    color: Color, alpha: Float, t: Float, speed: Float, phase: Float,
    rx: Float, ry: Float, cx: Float, cy: Float, r: Float,
) {
    val w = size.width
    val h = size.height
    val c = Offset(
        w * (cx + rx * 0.5f * sin(t * speed * 6.283f + phase)),
        h * (cy + ry * 0.5f * cos(t * speed * 4.4f + phase * 1.3f)),
    )
    val radius = max(w, h) * r * (1f + 0.08f * sin(t * speed * 3f + phase))
    drawCircle(
        Brush.radialGradient(
            0f to color.copy(alpha = alpha),
            0.45f to color.copy(alpha = alpha * 0.45f),
            1f to Color.Transparent,
            center = c,
            radius = radius,
        ),
        radius = radius,
        center = c,
    )
}
