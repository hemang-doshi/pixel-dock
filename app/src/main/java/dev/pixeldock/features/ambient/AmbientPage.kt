package dev.pixeldock.features.ambient

import android.text.format.DateFormat
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pixeldock.AppGraph
import dev.pixeldock.features.focus.FocusState
import dev.pixeldock.features.gaming.CollectorStatus
import dev.pixeldock.features.gaming.GameLibrary
import dev.pixeldock.features.light.BulbState
import dev.pixeldock.system.Battery
import dev.pixeldock.system.rememberNow
import dev.pixeldock.ui.Ink
import dev.pixeldock.ui.Inter
import dev.pixeldock.ui.Moods
import dev.pixeldock.ui.PageEnv
import dev.pixeldock.ui.Sora
import dev.pixeldock.ui.Styles
import dev.pixeldock.ui.components.BatteryRing
import dev.pixeldock.ui.components.RollingText
import dev.pixeldock.ui.components.glowDot
import dev.pixeldock.ui.components.glass
import kotlinx.coroutines.flow.drop
import java.util.Calendar
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

private fun display(size: TextUnit, weight: FontWeight, brush: Brush? = null): TextStyle {
    val base = TextStyle(
        fontFamily = Sora,
        fontWeight = weight,
        fontSize = size,
        lineHeight = size,
        letterSpacing = (-0.02f * size.value).sp,
        color = Ink.Text,
        platformStyle = PlatformTextStyle(includeFontPadding = false),
        lineHeightStyle = LineHeightStyle(LineHeightStyle.Alignment.Center, LineHeightStyle.Trim.Both),
    )
    return if (brush == null) base else base.copy(brush = brush)
}

private val heroHours = Brush.verticalGradient(listOf(Color.White, Color(0xFFDCE1FF), Color(0xFFA9B6FF)))
private val heroMinutes = Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.92f), Color(0xFFC7B8FF).copy(alpha = 0.75f)))

@Composable
fun AmbientPage(
    graph: AppGraph,
    env: PageEnv,
    battery: Battery?,
    focus: FocusState,
    bulb: BulbState,
    collector: CollectorStatus,
) {
    val faces = 3
    val pager = rememberPagerState(initialPage = graph.ambientFace.coerceIn(0, faces - 1)) { faces }
    LaunchedEffect(pager) { snapshotFlow { pager.settledPage }.drop(1).collect { graph.ambientFace = it } }
    val now by rememberNow()

    Box(Modifier.fillMaxSize()) {
        VerticalPager(pager, Modifier.fillMaxSize(), beyondViewportPageCount = 0) { face ->
            Box(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp), contentAlignment = Alignment.Center) {
                when (face) {
                    0 -> HeroFace(now, env, battery, focus, bulb)
                    1 -> AnalogFace(now, env)
                    else -> GlanceFace(now, env, battery, focus, bulb, graph, collector)
                }
            }
        }
        // StandBy-style face indicator on the right edge; visible with the chrome.
        val dotsAlpha by animateFloatAsState(if (env.chrome) 1f else 0f, tween(600), label = "dots")
        Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 14.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            repeat(faces) { i ->
                val h by animateDpAsState(if (pager.currentPage == i) 18.dp else 6.dp, spring(0.7f, 400f), label = "dot")
                Box(
                    Modifier
                        .size(6.dp, h)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = dotsAlpha * if (pager.currentPage == i) 0.8f else 0.25f)),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------- face 1: hero

@Composable
private fun HeroFace(now: Long, env: PageEnv, battery: Battery?, focus: FocusState, bulb: BulbState) {
    val context = LocalContext.current
    val is24 = DateFormat.is24HourFormat(context)
    val cal = Calendar.getInstance().apply { timeInMillis = now }
    val hour = cal.get(Calendar.HOUR_OF_DAY).let { if (is24) it else ((it + 11) % 12) + 1 }
    val hh = if (is24) "%02d".format(hour) else hour.toString()
    val mm = "%02d".format(cal.get(Calendar.MINUTE))

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val size = if (env.landscape) min(maxHeight.value * 0.47f, maxWidth.value * 0.24f).sp else (maxWidth.value * 0.26f).sp
        // Lift the face clear of the dock while the dock is showing.
        val lift by animateDpAsState(if (env.chrome && env.landscape) (-30).dp else 0.dp, spring(0.85f, 200f), label = "lift")
        Column(Modifier.fillMaxSize().offset(y = lift), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                RollingText(hh, display(size, FontWeight.SemiBold, heroHours))
                Colon(size.value, now)
                RollingText(mm, display(size, FontWeight.Light, heroMinutes))
            }
            Spacer(Modifier.height(18.dp))
            Text(
                DateFormat.format("EEEE, d MMMM", Date(now)).toString(),
                style = TextStyle(fontFamily = Inter, fontWeight = FontWeight.Medium, fontSize = 22.sp, color = Ink.Secondary, letterSpacing = 0.2.sp),
            )
            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                if (battery != null) StatusPill { BatteryRing(battery.percent, battery.charging, Modifier.size(18.dp)); PillText(if (battery.charging) "${battery.percent}% · charging" else "${battery.percent}%") }
                if (!focus.idle) StatusPill {
                    Dot(Moods.Ember.accent)
                    val left = (focus.remainingMs(now) + 59_999) / 60_000
                    PillText(if (focus.paused) "Focus paused" else "Focus · $left min left")
                }
                if (bulb.online && bulb.power) StatusPill { Dot(bulb.displayColor); PillText("Light ${(bulb.level * 100).toInt()}%") }
            }
        }
    }
}

@Composable
private fun Colon(size: Float, now: Long) {
    // Breathes once a second: full on the tick, then eases down.
    val on = (now / 1000) % 2 == 0L
    val a by animateFloatAsState(if (on) 0.95f else 0.35f, tween(900), label = "colon")
    val dot = (size * 0.085f).dp
    Column(Modifier.padding(horizontal = (size * 0.06f).dp), verticalArrangement = Arrangement.spacedBy((size * 0.22f).dp)) {
        repeat(2) { Box(Modifier.size(dot).clip(CircleShape).background(Color(0xFFC9D0FF).copy(alpha = a))) }
    }
}

@Composable
private fun StatusPill(content: @Composable () -> Unit) {
    Row(
        Modifier.glass(RoundedCornerShape(50)).height(36.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) { content() }
}

@Composable private fun PillText(t: String) = Text(t, style = Styles.caption.copy(color = Ink.Secondary))

@Composable private fun Dot(c: Color) = Box(Modifier.size(10.dp).clip(CircleShape).background(c))

// ---------------------------------------------------------------------------- face 2: analog

@Composable
private fun AnalogFace(now: Long, env: PageEnv) {
    // Smooth second hand only while this face is on screen; 30 fps is plenty for a sweep.
    var ms by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(env.active) {
        while (env.active) { withFrameMillis { }; ms = System.currentTimeMillis(); kotlinx.coroutines.delay(33) }
    }
    val content: @Composable () -> Unit = {
        Dial(ms, Modifier.size(if (env.landscape) 300.dp else 280.dp))
    }
    val info: @Composable () -> Unit = {
        Column(horizontalAlignment = if (env.landscape) Alignment.Start else Alignment.CenterHorizontally) {
            Text(DateFormat.format("EEEE", Date(now)).toString(), style = Styles.title.copy(fontSize = 34.sp))
            Text(DateFormat.format("d MMMM yyyy", Date(now)).toString(), style = Styles.body.copy(fontSize = 22.sp))
            Spacer(Modifier.height(20.dp))
            val ctx = LocalContext.current
            Text(
                DateFormat.format(if (DateFormat.is24HourFormat(ctx)) "HH:mm" else "h:mm a", Date(now)).toString(),
                style = display(44.sp, FontWeight.Light).copy(color = Ink.Secondary),
            )
        }
    }
    if (env.landscape) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(56.dp)) { content(); info() }
    else Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(32.dp)) { content(); info() }
}

@Composable
private fun Dial(ms: Long, modifier: Modifier) {
    val accent = Moods.Midnight.accent
    Canvas(modifier) {
        val r = size.minDimension / 2
        val c = center
        // Face: faint disc with a lit top edge.
        drawCircle(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.07f), Color.White.copy(alpha = 0.015f))), r, c)
        drawCircle(Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.22f), Color.Transparent)), r, c, style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
        for (i in 0 until 60) {
            val major = i % 5 == 0
            val a = Math.toRadians(i * 6.0 - 90)
            val outer = r * 0.92f
            val inner = if (major) r * 0.80f else r * 0.87f
            drawLine(
                Color.White.copy(alpha = if (major) 0.75f else 0.22f),
                Offset(c.x + (inner * cos(a)).toFloat(), c.y + (inner * sin(a)).toFloat()),
                Offset(c.x + (outer * cos(a)).toFloat(), c.y + (outer * sin(a)).toFloat()),
                strokeWidth = if (major) 3.dp.toPx() else 1.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
        }
        val cal = Calendar.getInstance().apply { timeInMillis = ms }
        val sec = cal.get(Calendar.SECOND) + cal.get(Calendar.MILLISECOND) / 1000f
        val min = cal.get(Calendar.MINUTE) + sec / 60f
        val hr = cal.get(Calendar.HOUR) + min / 60f
        fun hand(deg: Float, len: Float, w: Float, color: Color, tail: Float = 0.1f) = rotate(deg, c) {
            drawLine(color, Offset(c.x, c.y + r * tail), Offset(c.x, c.y - r * len), w, StrokeCap.Round)
        }
        hand(hr * 30f, 0.48f, 7.dp.toPx(), Color.White)
        hand(min * 6f, 0.72f, 5.dp.toPx(), Color.White.copy(alpha = 0.92f))
        rotate(sec * 6f, c) {
            drawLine(accent, Offset(c.x, c.y + r * 0.16f), Offset(c.x, c.y - r * 0.84f), 2.dp.toPx(), StrokeCap.Round)
            glowDot(accent, Offset(c.x, c.y - r * 0.84f), 6.dp.toPx(), 0.6f)
        }
        drawCircle(accent, 6.dp.toPx(), c)
        drawCircle(Color.Black, 2.5.dp.toPx(), c)
    }
}

// ---------------------------------------------------------------------------- face 3: glance

@Composable
private fun GlanceFace(
    now: Long, env: PageEnv, battery: Battery?, focus: FocusState, bulb: BulbState,
    graph: AppGraph, collector: CollectorStatus,
) {
    val ctx = LocalContext.current
    val is24 = DateFormat.is24HourFormat(ctx)
    val time = DateFormat.format(if (is24) "HH:mm" else "h:mm", Date(now)).toString()
    val tiles: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile("FOCUS TODAY", "${focus.todayMinutes} min", "${focus.todaySessions} session${if (focus.todaySessions == 1) "" else "s"}", Moods.Ember.accent)
                Tile(
                    "LIGHT",
                    when { !bulb.online -> "Offline"; !bulb.power -> "Off"; else -> "${(bulb.level * 100).toInt()}%" },
                    if (bulb.online && bulb.power) (if (bulb.colour) "Colour" else "White") else "Smart bulb",
                    if (bulb.online && bulb.power) bulb.displayColor else Ink.Tertiary,
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Tile("BATTERY", battery?.let { "${it.percent}%" } ?: "—", if (battery?.charging == true) "Charging" else "On battery", Color(0xFF7DF0A6))
                val live = (collector as? CollectorStatus.Connected)?.stats
                val last = live?.game ?: GameLibrary.find(graph.kv.getString("last_game"))?.title
                Tile("GAMING", if (live != null) "Live" else "Idle", last ?: "Nothing yet", Moods.Neon.accent)
            }
        }
    }
    if (env.landscape) {
        Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(DateFormat.format("EEE d MMM", Date(now)).toString().uppercase(Locale.getDefault()), style = Styles.eyebrow.copy(fontSize = 15.sp))
                Spacer(Modifier.height(6.dp))
                Text(time, style = display(112.sp, FontWeight.Light, heroHours), maxLines = 1)
            }
            tiles()
        }
    } else {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(24.dp)) {
            Text(time, style = display(96.sp, FontWeight.Light, heroHours))
            tiles()
        }
    }
}

@Composable
private fun Tile(eyebrow: String, value: String, caption: String, accent: Color) {
    Column(
        Modifier.glass(RoundedCornerShape(24.dp)).width(158.dp).height(112.dp).padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(accent))
            Text(eyebrow, style = Styles.eyebrow.copy(fontSize = 11.sp))
        }
        Column {
            Text(value, style = Styles.title.copy(fontSize = 26.sp), maxLines = 1)
            Text(caption, style = Styles.caption.copy(fontSize = 13.sp, color = Ink.Tertiary), maxLines = 1)
        }
    }
}
