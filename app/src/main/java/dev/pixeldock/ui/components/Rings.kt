package dev.pixeldock.ui.components

import android.graphics.BlurMaskFilter
import androidx.compose.foundation.Canvas
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Progress ring with a sweep gradient, soft glow and a luminous head — the focus timer and the
 * gauges. [progress] is read in the draw phase so a per-frame timer never recomposes.
 */
@Composable
fun ProgressRing(
    progress: () -> Float,
    colors: List<Color>,
    modifier: Modifier = Modifier,
    stroke: Dp = 14.dp,
    track: Color = Color.White.copy(alpha = 0.07f),
    glow: Boolean = true,
    head: Boolean = true,
) {
    Canvas(modifier) {
        val p = progress().coerceIn(0f, 1f)
        val sw = stroke.toPx()
        val d = min(size.width, size.height) - sw * 2.2f
        val tl = Offset((size.width - d) / 2, (size.height - d) / 2)
        val arc = Size(d, d)
        drawArc(track, 0f, 360f, false, tl, arc, style = Stroke(sw, cap = StrokeCap.Round))
        if (p <= 0.0005f) return@Canvas
        val sweep = 360f * p
        val brush = Brush.sweepGradient(colors + colors.first(), center)
        rotate(-90f) {
            if (glow) glowArc(colors.last(), tl, arc, sweep, sw)
            drawArc(brush, 0f, sweep, false, tl, arc, style = Stroke(sw, cap = StrokeCap.Round))
        }
        if (head) {
            val a = Math.toRadians((sweep - 90f).toDouble())
            val r = d / 2
            val c = Offset(center.x + (r * cos(a)).toFloat(), center.y + (r * sin(a)).toFloat())
            glowDot(colors.last(), c, sw * 1.4f)
            drawCircle(Color.White, sw * 0.32f, c)
        }
    }
}

private fun DrawScope.glowArc(color: Color, tl: Offset, arc: Size, sweep: Float, sw: Float) {
    drawIntoCanvas { canvas ->
        val paint = Paint().asFrameworkPaint().apply {
            isAntiAlias = true
            style = android.graphics.Paint.Style.STROKE
            strokeWidth = sw * 1.6f
            strokeCap = android.graphics.Paint.Cap.ROUND
            this.color = color.copy(alpha = 0.45f).toArgb()
            maskFilter = BlurMaskFilter(sw * 1.4f, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.nativeCanvas.drawArc(tl.x, tl.y, tl.x + arc.width, tl.y + arc.height, 0f, sweep, false, paint)
    }
}

fun DrawScope.glowDot(color: Color, c: Offset, radius: Float, alpha: Float = 0.8f) {
    drawIntoCanvas { canvas ->
        val paint = Paint().asFrameworkPaint().apply {
            isAntiAlias = true
            this.color = color.copy(alpha = alpha).toArgb()
            maskFilter = BlurMaskFilter(radius, BlurMaskFilter.Blur.NORMAL)
        }
        canvas.nativeCanvas.drawCircle(c.x, c.y, radius, paint)
    }
}

/** Small battery ring for the status cluster. */
@Composable
fun BatteryRing(percent: Int, charging: Boolean, modifier: Modifier = Modifier) {
    val color = when {
        charging -> Color(0xFF7DF0A6)
        percent <= 15 -> Color(0xFFFF6B6B)
        else -> Color.White.copy(alpha = 0.85f)
    }
    ProgressRing(
        progress = { percent / 100f },
        colors = listOf(color.copy(alpha = 0.7f), color),
        modifier = modifier,
        stroke = 3.dp,
        glow = false,
        head = false,
    )
}
