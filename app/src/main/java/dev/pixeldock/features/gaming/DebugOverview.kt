package dev.pixeldock.features.gaming

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pixeldock.AppGraph
import dev.pixeldock.ui.Ink
import dev.pixeldock.ui.Mono
import dev.pixeldock.ui.Mood
import dev.pixeldock.ui.PageEnv
import dev.pixeldock.ui.Sora
import dev.pixeldock.ui.Styles
import dev.pixeldock.ui.components.RollingText
import dev.pixeldock.ui.components.glass

private val FrameBlue = Color(0xFF4FA3FF)
private val HitchRed = Color(0xFFFF4D5E)
private val Amber = Color(0xFFFFC66B)
private val Good = Color(0xFF7DF0A6)

/**
 * Replays each second's frames at their own pacing, so a graph fed once a second still scrolls
 * like a live frame-time trace (about a second behind the game).
 */
internal class FramePlayback(private val capacity: Int = 240) {
    private val ft = FloatArray(capacity)
    private val gt = FloatArray(capacity)
    private var head = 0
    var count = 0
        private set
    private val queue = ArrayDeque<Pair<Float, Float>>()
    private var queuedMs = 0f
    private var budget = 0f
    var latestMs = 0f
        private set

    fun enqueue(batch: FrameBatch) {
        batch.frameTimes.forEachIndexed { i, f ->
            queue.addLast(f to (batch.gpuTimes.getOrNull(i) ?: 0f))
            queuedMs += f
        }
    }

    /** Advances by [dtMs] of wall time; returns true if new frames were revealed. */
    fun advance(dtMs: Float): Boolean {
        var changed = false
        // If we fell behind (page was hidden, a burst arrived), skip ahead to ~1 s of backlog.
        while (queuedMs > 2_500f && queue.isNotEmpty()) { push(queue.removeFirst()); changed = true }
        budget += dtMs
        while (queue.isNotEmpty() && budget >= queue.first().first) {
            val f = queue.removeFirst()
            budget -= f.first
            push(f)
            changed = true
        }
        if (queue.isEmpty()) budget = budget.coerceAtMost(50f)
        return changed
    }

    private fun push(f: Pair<Float, Float>) {
        queuedMs -= f.first
        ft[head] = f.first
        gt[head] = f.second
        head = (head + 1) % capacity
        if (count < capacity) count++
        latestMs = f.first
    }

    /** i = 0 is the oldest visible frame. */
    fun frame(i: Int) = ft[(head - count + i + capacity) % capacity]
    fun gpu(i: Int) = gt[(head - count + i + capacity) % capacity]
}

@Composable
internal fun DebugOverview(graph: AppGraph, stats: GameStats, mood: Mood, env: PageEnv) {
    val window by graph.collector.frameWindow.collectAsState()
    val fpsHistory by graph.collector.fpsHistory.collectAsState()
    val summary = remember(window) { FrameMath.stats(window) }
    val paused = stats.paused
    val dim by animateFloatAsState(if (paused) 0.5f else 1f, tween(600), label = "dbgDim")
    val bottom by androidx.compose.animation.core.animateDpAsState(if (env.chrome) 64.dp else 20.dp, label = "dbgBottom")
    val art = rememberArtFor(stats)

    Row(Modifier.fillMaxSize().padding(start = 28.dp, end = 28.dp, top = 20.dp, bottom = bottom)) {
        // ---------------------------------------------------------------- left: identity + metrics
        Column(Modifier.width(214.dp).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.alpha(0.4f + 0.6f * dim)) { Art(art, 60.dp, null, corner = 16.dp) }
                Spacer(Modifier.width(12.dp))
                Column {
                    Text(stats.game, style = Styles.label.copy(fontSize = 17.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        LiveDot(if (paused) Amber else Good, pulse = !paused)
                        Text(
                            "${if (paused) "Paused" else "Live"} · ${clock(stats.sessionSeconds)}",
                            style = Styles.caption.copy(fontSize = 13.sp, color = if (paused) Amber else Ink.Secondary),
                        )
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            val tiles = listOf(
                Metric("GPU", stats.gpu?.let { "%.0f".format(it) }, "%", load(stats.gpu)),
                Metric("CPU", stats.cpu?.let { "%.0f".format(it) }, "%", load(stats.cpu)),
                Metric("GPU TIME", stats.gpuFrameMs?.let { "%.1f".format(it) }, "ms", null),
                Metric("THERMAL", stats.thermal?.replaceFirstChar { it.uppercase() }, "", thermalColor(stats.thermal)),
                Metric("VRAM", stats.gpuMemMB?.let(::memory), "", null),
                Metric("RAM", stats.memMB?.let(::memory), "", null),
            )
            Column(Modifier.alpha(0.55f + 0.45f * dim), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                tiles.chunked(2).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { row.forEach { MetricTile(it) } }
                }
            }
        }
        Spacer(Modifier.width(16.dp))

        // ---------------------------------------------------------------- right: fps + frame time
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            Row(verticalAlignment = Alignment.Bottom) {
                Column {
                    Text(if (paused) "PAUSED" else "FPS", style = Styles.eyebrow.copy(color = if (paused) Amber else Ink.Tertiary))
                    Box(Modifier.alpha(0.5f + 0.5f * dim)) {
                        RollingText(
                            (stats.fps?.toFloat() ?: fpsHistory.lastOrNull() ?: summary?.avgFps)?.let { "%.0f".format(it) } ?: "—",
                            TextStyle(fontFamily = Sora, fontWeight = FontWeight.SemiBold, fontSize = 60.sp, lineHeight = 62.sp, brush = Brush.verticalGradient(listOf(Color.White, mood.accent))),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                Row(Modifier.alpha(0.55f + 0.45f * dim).padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    Low("AVG", summary?.avgFps, Ink.Text)
                    Low("1% LOW", summary?.low1, lowColor(summary?.low1, summary?.avgFps))
                    Low("0.1% LOW", summary?.low01, lowColor(summary?.low01, summary?.avgFps))
                }
            }
            Spacer(Modifier.height(10.dp))
            if (stats.frameTimes.isNotEmpty() || window.isNotEmpty()) {
                FrameTimeCard(graph, stats, summary, paused, env.active, Modifier.weight(1f).fillMaxWidth())
            } else {
                // Only the frame counter is available (no per-frame data): FPS over the last minute.
                Column(Modifier.weight(1f).fillMaxWidth().glass(RoundedCornerShape(22.dp)).padding(14.dp)) {
                    Text("FPS · LAST MINUTE", style = Styles.eyebrow.copy(fontSize = 11.sp))
                    Spacer(Modifier.height(8.dp))
                    FpsTrace(fpsHistory, Modifier.fillMaxSize())
                }
            }
        }
    }
}

@Composable
private fun FrameTimeCard(graph: AppGraph, stats: GameStats, summary: FrameStats?, paused: Boolean, active: Boolean, modifier: Modifier) {
    val playback = remember(stats.bundleId) { FramePlayback() }
    var version by remember { mutableIntStateOf(0) }
    var current by remember { mutableFloatStateOf(0f) }
    LaunchedEffect(playback) { graph.collector.frameBatches.collect { playback.enqueue(it) } }
    LaunchedEffect(playback, paused, active) {
        if (paused || !active) return@LaunchedEffect
        var last = 0L
        var lastLabel = 0L
        while (true) {
            withFrameNanos { now ->
                if (last != 0L && playback.advance((now - last) / 1_000_000f)) version++
                if (now - lastLabel > 250_000_000L) { current = playback.latestMs; lastLabel = now }
                last = now
            }
        }
    }
    val measurer = rememberTextMeasurer()
    val labelStyle = TextStyle(fontFamily = Mono, fontSize = 10.sp, color = Ink.Tertiary)

    Column(modifier.glass(RoundedCornerShape(22.dp)).padding(start = 14.dp, end = 14.dp, top = 12.dp, bottom = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("FRAME TIME", style = Styles.eyebrow.copy(fontSize = 11.sp))
            Spacer(Modifier.width(10.dp))
            Text(if (current > 0) "%.1f ms".format(current) else "—", style = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 14.sp, color = Ink.Text))
            Spacer(Modifier.weight(1f))
            summary?.let {
                Text(
                    if (it.stutters == 0) "smooth" else "${it.stutters} hitch${if (it.stutters == 1) "" else "es"}",
                    style = Styles.caption.copy(fontSize = 12.sp, color = if (it.stutters == 0) Good else HitchRed),
                )
                Spacer(Modifier.width(12.dp))
            }
            LegendDot(FrameBlue, "frame"); Spacer(Modifier.width(10.dp))
            LegendDot(HitchRed, "hitch"); Spacer(Modifier.width(10.dp))
            LegendDot(Color.White.copy(alpha = 0.4f), "GPU")
        }
        Spacer(Modifier.height(8.dp))
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_EXPRESSION") version // redraw when frames are revealed
            val n = playback.count
            val values = FloatArray(n) { playback.frame(it) }
            val median = if (n > 0) values.sorted()[n / 2] else 16.67f
            val threshold = FrameMath.stutterThreshold(median)
            val peak = values.maxOrNull() ?: 0f
            val yMax = when {
                peak <= 36f && median < 20f -> 40f
                peak <= 55f -> 60f
                else -> 100f
            }
            fun y(ms: Float) = size.height * (1f - (ms / yMax).coerceIn(0f, 1f))
            // Left gutter for the fps labels, so the trace never sits on top of them.
            val gutter = 44.dp.toPx()
            val dx = (size.width - gutter) / (240 - 1)
            val x0 = size.width - (n - 1) * dx

            // Guides at the 120 / 60 / 30 fps budgets.
            drawText(measurer, "fps", Offset(0f, 0f), labelStyle)
            listOf(8.33f to "120", 16.67f to "60", 33.33f to "30").filter { it.first < yMax }.forEach { (ms, label) ->
                val gy = y(ms)
                drawLine(Color.White.copy(alpha = 0.12f), Offset(gutter, gy), Offset(size.width, gy), 1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f)))
                drawText(measurer, label, Offset(0f, gy - 7.dp.toPx()), labelStyle)
            }
            if (n < 2) return@Canvas

            // GPU time: a faint trace under the frame line — where it nears the frame line, the GPU is the limit.
            if ((0 until n).any { playback.gpu(it) > 0f }) {
                val gpu = Path()
                for (i in 0 until n) { val gx = x0 + i * dx; val gy = y(playback.gpu(i)); if (i == 0) gpu.moveTo(gx, gy) else gpu.lineTo(gx, gy) }
                drawPath(gpu, Color.White.copy(alpha = 0.32f), style = Stroke(1.2.dp.toPx(), join = StrokeJoin.Round))
            }

            // Frame time: blue, filled; red segments where a frame is a hitch.
            val line = Path()
            for (i in 0 until n) { val fx = x0 + i * dx; val fy = y(values[i]); if (i == 0) line.moveTo(fx, fy) else line.lineTo(fx, fy) }
            val fill = Path().apply { addPath(line); lineTo(x0 + (n - 1) * dx, size.height); lineTo(x0, size.height); close() }
            drawPath(fill, Brush.verticalGradient(listOf(FrameBlue.copy(alpha = 0.22f), Color.Transparent)))
            drawPath(line, FrameBlue, style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            for (i in 1 until n) {
                if (values[i] > threshold || values[i - 1] > threshold) {
                    drawLine(HitchRed, Offset(x0 + (i - 1) * dx, y(values[i - 1])), Offset(x0 + i * dx, y(values[i])), 2.4.dp.toPx(), StrokeCap.Round)
                }
            }
        }
    }
}

@Composable
private fun FpsTrace(points: List<Float>, modifier: Modifier) {
    Canvas(modifier) {
        if (points.size < 2) return@Canvas
        val max = (points.maxOrNull() ?: 60f).coerceAtLeast(30f) * 1.15f
        val dx = size.width / 59f
        val off = (60 - points.size) * dx
        val p = Path()
        points.forEachIndexed { i, v -> val px = off + i * dx; val py = size.height * (1 - v / max); if (i == 0) p.moveTo(px, py) else p.lineTo(px, py) }
        drawPath(p, FrameBlue, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

private data class Metric(val label: String, val value: String?, val unit: String, val accent: Color?)

@Composable
private fun MetricTile(m: Metric) {
    Column(Modifier.width(103.dp).height(56.dp).glass(RoundedCornerShape(16.dp)).padding(horizontal = 11.dp, vertical = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (m.accent != null) { Box(Modifier.size(6.dp).clip(CircleShape).background(m.accent)); Spacer(Modifier.width(5.dp)) }
            Text(m.label, style = Styles.eyebrow.copy(fontSize = 9.5.sp, letterSpacing = 1.sp))
        }
        Row(verticalAlignment = Alignment.Bottom) {
            Text(m.value ?: "n/a", style = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 17.sp, color = if (m.value == null) Ink.Tertiary else Ink.Text), maxLines = 1)
            if (m.value != null && m.unit.isNotEmpty()) Text(" ${m.unit}", style = Styles.caption.copy(fontSize = 11.sp, color = Ink.Tertiary))
        }
    }
}

@Composable
private fun Low(label: String, fps: Float?, color: Color) {
    Column(horizontalAlignment = Alignment.End) {
        Text(label, style = Styles.eyebrow.copy(fontSize = 10.sp, letterSpacing = 1.sp))
        Text(fps?.let { "%.0f".format(it) } ?: "—", style = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 22.sp, color = if (fps == null) Ink.Tertiary else color))
    }
}

@Composable
private fun LegendDot(c: Color, label: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(width = 10.dp, height = 3.dp).clip(RoundedCornerShape(2.dp)).background(c))
        Spacer(Modifier.width(4.dp))
        Text(label, style = Styles.caption.copy(fontSize = 11.sp, color = Ink.Tertiary))
    }
}

private fun memory(mb: Double) = if (mb >= 1024) "%.1f GB".format(mb / 1024) else "%.0f MB".format(mb)

private fun load(pct: Double?) = when {
    pct == null -> null
    pct >= 90 -> HitchRed
    pct >= 70 -> Amber
    else -> Good
}

private fun thermalColor(t: String?) = when (t) {
    "nominal" -> Good
    "fair" -> Amber
    "serious", "critical" -> HitchRed
    else -> null
}

/** Lows close to the average are healthy; far below it means uneven pacing. */
private fun lowColor(low: Float?, avg: Float?) = when {
    low == null || avg == null -> Ink.Text
    low >= avg * 0.8f -> Good
    low >= avg * 0.5f -> Amber
    else -> HitchRed
}
