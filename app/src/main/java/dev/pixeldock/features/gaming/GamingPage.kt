package dev.pixeldock.features.gaming

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.text.format.DateUtils
import android.util.Base64
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.palette.graphics.Palette
import dev.pixeldock.AppGraph
import dev.pixeldock.system.rememberNow
import dev.pixeldock.ui.Ink
import dev.pixeldock.ui.Mono
import dev.pixeldock.ui.Mood
import dev.pixeldock.ui.Moods
import dev.pixeldock.ui.PageEnv
import dev.pixeldock.ui.Sora
import dev.pixeldock.ui.Styles
import dev.pixeldock.ui.components.ProgressRing
import dev.pixeldock.ui.components.RollingText
import dev.pixeldock.ui.components.glowDot
import dev.pixeldock.ui.components.glass
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------------------- art + palette

@Composable
private fun rememberArt(bundleId: String?, base64: String?): ImageBitmap? {
    val context = LocalContext.current
    val known = GameLibrary.find(bundleId)
    return remember(bundleId, known, base64 != null) {
        val bmp: Bitmap? = when {
            known != null -> BitmapFactory.decodeResource(context.resources, known.art)
            base64 != null -> runCatching { Base64.decode(base64, Base64.DEFAULT).let { BitmapFactory.decodeByteArray(it, 0, it.size) } }.getOrNull()
            else -> null
        }
        bmp?.asImageBitmap()
    }
}

/** The Gaming aurora takes the live game's palette; Neon otherwise. */
@Composable
fun rememberGameMood(status: CollectorStatus): State<Mood> {
    val stats = (status as? CollectorStatus.Connected)?.stats
    val art = rememberArt(stats?.bundleId, stats?.iconPngBase64)
    val target by produceState(Moods.Neon, art) {
        value = if (art == null) Moods.Neon else withContext(Dispatchers.Default) {
            val p = Palette.from(art.asAndroidBitmap()).maximumColorCount(16).generate()
            fun c(sw: Palette.Swatch?, fallback: Color) = sw?.rgb?.let { Color(it) } ?: fallback
            Mood(
                a = c(p.vibrantSwatch ?: p.dominantSwatch, Moods.Neon.a),
                b = c(p.darkVibrantSwatch ?: p.mutedSwatch, Moods.Neon.b),
                c = c(p.lightVibrantSwatch ?: p.lightMutedSwatch, Moods.Neon.c),
                accent = c(p.lightVibrantSwatch ?: p.vibrantSwatch, Moods.Neon.accent),
                glow = 0.9f,
            )
        }
    }
    val spec = tween<Color>(1400)
    val a by animateColorAsState(target.a, spec, label = "ga")
    val b by animateColorAsState(target.b, spec, label = "gb")
    val c by animateColorAsState(target.c, spec, label = "gc")
    val accent by animateColorAsState(target.accent, spec, label = "gx")
    return rememberUpdatedState(Mood(a, b, c, accent, target.glow))
}

@Composable
internal fun rememberArtFor(stats: GameStats) = rememberArt(stats.bundleId, stats.iconPngBase64)

// ---------------------------------------------------------------------------- page

@Composable
fun GamingPage(graph: AppGraph, status: CollectorStatus, env: PageEnv) {
    val stats = (status as? CollectorStatus.Connected)?.stats
    val history by graph.collector.fpsHistory.collectAsState()
    val gpuHistory by graph.collector.gpuHistory.collectAsState()
    val frameWindow by graph.collector.frameWindow.collectAsState()
    val mood by rememberGameMood(status)

    AnimatedContent(
        targetState = stats?.bundleId,
        transitionSpec = { (fadeIn(tween(500)) + scaleIn(initialScale = 0.96f)) togetherWith fadeOut(tween(300)) },
        modifier = Modifier.fillMaxSize(),
        label = "game",
    ) { id ->
        if (id != null && stats != null) {
            // With FPS or frame times, the full debug overview; otherwise the calmer session view.
            // Once a game has given per-frame data it keeps the overview (frozen while paused,
            // when many games stop presenting frames).
            if (stats.fps != null || stats.frameTimes.isNotEmpty() || frameWindow.isNotEmpty() || history.isNotEmpty()) DebugOverview(graph, stats, mood, env)
            else Live(stats, history, gpuHistory, mood, env)
        }
        else Idle(graph, status, env)
    }
}

@Composable
private fun Live(stats: GameStats, history: List<Float>, gpuHistory: List<Float>, mood: Mood, env: PageEnv) {
    val art = rememberArt(stats.bundleId, stats.iconPngBase64)
    val paused = stats.paused
    val hasFps = stats.fps != null
    val amber = Color(0xFFFFC66B)
    // Paused: everything settles back (art dims, numbers soften) so "playing" reads as alive.
    val dim by animateFloatAsState(if (paused) 0.55f else 1f, tween(600), label = "pauseDim")

    val hero: @Composable () -> Unit = {
        Column(horizontalAlignment = if (env.landscape) Alignment.Start else Alignment.CenterHorizontally) {
            Box(Modifier.alpha(0.35f + 0.65f * dim)) { Art(art, 148.dp, if (paused) null else mood.a) }
            Spacer(Modifier.height(20.dp))
            Text(stats.game, style = Styles.title.copy(fontSize = 28.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiveDot(if (paused) amber else Color(0xFF7DF0A6), pulse = !paused)
                AnimatedContent(paused, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "pauseCaption") { p ->
                    Text(
                        when {
                            p -> "Paused on your Mac"
                            hasFps -> "Live on Mac · ${clock(stats.sessionSeconds)} played"
                            else -> "Live on Mac"
                        },
                        style = Styles.caption,
                    )
                }
            }
        }
    }
    val numbers: @Composable () -> Unit = {
        Column(Modifier.width(320.dp)) {
            // Playing with a frame counter → FPS is the hero. Otherwise (no counter, or paused)
            // the session time takes the slot; it is frozen while paused.
            val showFps = hasFps && !paused
            AnimatedContent(
                when { paused -> "PAUSED"; showFps -> "FRAMES PER SECOND"; else -> "SESSION" },
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "eyebrow",
            ) { Text(it, style = Styles.eyebrow.copy(color = if (paused) amber else Ink.Tertiary)) }
            Box(Modifier.alpha(0.5f + 0.5f * dim)) {
                RollingText(
                    if (showFps) "%.0f".format(stats.fps) else clock(stats.sessionSeconds),
                    TextStyle(fontFamily = Sora, fontWeight = FontWeight.SemiBold, fontSize = if (showFps) 96.sp else 80.sp, lineHeight = 100.sp, brush = Brush.verticalGradient(listOf(Color.White, if (paused) amber else mood.accent))),
                )
            }
            // The graph: FPS when there is a counter, GPU load otherwise — never an empty slot.
            val graph = if (hasFps) history else gpuHistory
            Box(Modifier.alpha(dim)) {
                if (graph.size > 1) {
                    Column {
                        Sparkline(graph, if (paused) amber else mood.accent, Modifier.width(300.dp).height(52.dp), ceiling = if (hasFps) null else 100f)
                        Text(if (hasFps) "FPS · last minute" else "GPU load · last minute", style = Styles.caption.copy(fontSize = 12.sp, color = Ink.Tertiary))
                    }
                } else {
                    Text(
                        when { paused -> "Timer and graph resume in game"; hasFps -> " "; else -> "Gathering GPU load…" },
                        style = Styles.caption.copy(color = Ink.Tertiary),
                        modifier = Modifier.height(52.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.alpha(0.4f + 0.6f * dim), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Gauge("CPU", stats.cpu, mood)
                Gauge("GPU", stats.gpu, mood)
            }
        }
    }
    if (env.landscape) {
        Row(Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 24.dp, bottom = 64.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { hero() }
            numbers()
        }
    } else {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterVertically)) { hero(); numbers() }
    }
}

@Composable
private fun Idle(graph: AppGraph, status: CollectorStatus, env: PageEnv) {
    val connected = status is CollectorStatus.Connected
    val now by rememberNow(60_000)
    val head: @Composable () -> Unit = {
        Column(Modifier.width(if (env.landscape) 250.dp else 320.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiveDot(if (connected) Color(0xFF7DF0A6) else Ink.Tertiary, pulse = !connected)
                Text(if (connected) "MAC CONNECTED" else "LOOKING FOR YOUR MAC", style = Styles.eyebrow)
            }
            Spacer(Modifier.height(10.dp))
            Text(if (connected) "Ready to play" else "Mac is quiet", style = Styles.title.copy(fontSize = 34.sp))
            Spacer(Modifier.height(8.dp))
            Text(
                if (connected) "Launch a game from GameVault and its stats appear here." else "Start the Pixel Dock collector on the Mac. Your library is below.",
                style = Styles.body.copy(fontSize = 16.sp),
            )
        }
    }
    val shelf: @Composable () -> Unit = {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            GameLibrary.games.forEach { g ->
                val art = rememberArt(g.bundleId, null)
                val last = GameLibrary.lastPlayed(graph.kv, g.bundleId)
                Column(Modifier.width(118.dp)) {
                    Art(art, 118.dp, null, corner = 26.dp)
                    Spacer(Modifier.height(10.dp))
                    Text(g.title, style = Styles.label.copy(fontSize = 15.sp), maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis)
                    Text(
                        last?.let { if (now - it < 60_000) "Just now" else DateUtils.getRelativeTimeSpanString(it, now, DateUtils.MINUTE_IN_MILLIS).toString() } ?: g.subtitle,
                        style = Styles.caption.copy(fontSize = 13.sp, color = Ink.Tertiary),
                        maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
    if (env.landscape) {
        Row(Modifier.fillMaxSize().padding(horizontal = 40.dp, vertical = 24.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) { head(); shelf() }
    } else {
        Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(40.dp, Alignment.CenterVertically)) { head(); shelf() }
    }
}

// ---------------------------------------------------------------------------- bits

@Composable
internal fun Art(art: ImageBitmap?, size: Dp, glow: Color?, corner: Dp = 34.dp) {
    Box(
        Modifier
            .size(size)
            .drawBehind { if (glow != null) glowDot(glow, center, this.size.minDimension * 0.55f, 0.55f) },
    ) {
        if (art != null) {
            Image(art, null, Modifier.fillMaxSize().clip(RoundedCornerShape(corner)), contentScale = ContentScale.Crop)
        } else {
            Box(Modifier.fillMaxSize().glass(RoundedCornerShape(corner)))
        }
    }
}

@Composable
internal fun LiveDot(color: Color, pulse: Boolean = true) {
    val t = rememberInfiniteTransition(label = "live")
    val a by t.animateFloat(0.35f, 1f, infiniteRepeatable(tween(1100), RepeatMode.Reverse), label = "liveA")
    Box(Modifier.size(9.dp).clip(CircleShape).background(color.copy(alpha = if (pulse) a else 1f)))
}

@Composable
private fun Gauge(label: String, value: Double?, mood: Mood) {
    val shown by animateFloatAsState(((value ?: 0.0) / 100.0).toFloat().coerceIn(0f, 1f), tween(700), label = "gauge")
    Row(
        Modifier.glass(RoundedCornerShape(22.dp)).height(64.dp).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ProgressRing({ shown }, listOf(mood.b, mood.accent), Modifier.size(40.dp), stroke = 4.dp, glow = false, head = false)
        Column {
            Text(label, style = Styles.eyebrow.copy(fontSize = 11.sp))
            Text(value?.let { "%.0f%%".format(it) } ?: "n/a", style = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 20.sp, color = if (value == null) Ink.Tertiary else Ink.Text))
        }
    }
}

@Composable
private fun Sparkline(points: List<Float>, color: Color, modifier: Modifier, ceiling: Float? = null) {
    Canvas(modifier) {
        val max = ceiling ?: ((points.maxOrNull() ?: 60f).coerceAtLeast(30f) * 1.1f)
        val min = 0f
        val dx = size.width / 59f
        val path = Path()
        val offsetX = (60 - points.size) * dx
        points.forEachIndexed { i, v ->
            val x = offsetX + i * dx
            val y = size.height * (1 - (v - min) / (max - min))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        val fill = Path().apply { addPath(path); lineTo(offsetX + (points.size - 1) * dx, size.height); lineTo(offsetX, size.height); close() }
        drawPath(fill, Brush.verticalGradient(listOf(color.copy(alpha = 0.28f), Color.Transparent)))
        drawPath(path, color, style = Stroke(2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        val lastY = size.height * (1 - (points.last() - min) / (max - min))
        glowDot(color, Offset(offsetX + (points.size - 1) * dx, lastY), 5.dp.toPx())
    }
}

internal fun clock(sec: Long) = if (sec >= 3600) "%d:%02d:%02d".format(sec / 3600, sec / 60 % 60, sec % 60) else "%d:%02d".format(sec / 60, sec % 60)
