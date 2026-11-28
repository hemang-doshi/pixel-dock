package dev.pixeldock.features.spotify

import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.pixeldock.features.gaming.clock
import dev.pixeldock.system.rememberNow
import dev.pixeldock.ui.Ink
import dev.pixeldock.ui.Mono
import dev.pixeldock.ui.Mood
import dev.pixeldock.ui.PageEnv
import dev.pixeldock.ui.Styles
import dev.pixeldock.ui.components.GlassButton
import dev.pixeldock.ui.components.Pill
import dev.pixeldock.ui.components.glass
import dev.pixeldock.ui.components.glowDot
import dev.pixeldock.ui.components.pressScale
import dev.pixeldock.ui.components.rememberHaptics
import kotlin.math.roundToInt

private val Amber = Color(0xFFFFC66B)

@Composable
fun SpotifyRoute(store: SpotifyStore, env: PageEnv, mood: Mood) {
    val ui by store.ui.collectAsState()
    val context = LocalContext.current
    val haptics = rememberHaptics()
    SpotifyPage(
        ui = ui,
        mood = mood,
        env = env,
        onConnect = { haptics.click(); store.connect(context) },
        onPlayPause = { haptics.confirm(); store.playPause() },
        onNext = { haptics.tick(); store.next() },
        onPrevious = { haptics.tick(); store.previous() },
        onSeek = { store.seek(it) },
        onVolume = { store.setVolume(it) },
        onCancelWeb = { store.cancelWeb() },
    )
}

/**
 * The Music page: cover and track on one side, transport on the other. Stateless — the spec's state
 * table is the only place its eyebrow, caption and disabled states come from.
 */
@Composable
fun SpotifyPage(
    ui: SpotifyUi,
    mood: Mood,
    env: PageEnv,
    onConnect: () -> Unit,
    onPlayPause: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onSeek: (Long) -> Unit,
    onVolume: (Int) -> Unit,
    onCancelWeb: () -> Unit = {},
) {
    val track = ui.track
    val art = rememberSpotifyArt(track?.artUrl)
    val now by rememberNow(1_000)
    val paused = track != null && !ui.playing
    val controls = ui.linked && !ui.limited && !ui.linking
    val canPlay = controls && (track != null || ui.device != null)
    val canSkip = canPlay && track != null
    val dim by animateFloatAsState(
        if (paused || (ui.linked && track == null && !ui.linking)) 0.55f else 1f,
        tween(600),
        label = "spDim",
    )
    val elapsed = track?.progressAt(now, ui.playing) ?: 0L
    val duration = track?.durationMs ?: 0L
    val fraction = if (duration > 0) elapsed.toFloat() / duration else 0f

    val cover: @Composable () -> Unit = {
        Box(
            Modifier
                .size(if (env.landscape) 200.dp else 180.dp)
                .alpha(if (paused) 0.6f else 1f)
                .drawBehind {
                    if (art != null) glowDot(mood.accent, center, size.minDimension * 0.55f, 0.5f)
                },
        ) {
            if (art != null) {
                Image(
                    art,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(34.dp)),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Box(Modifier.fillMaxSize().glass(RoundedCornerShape(34.dp)), contentAlignment = Alignment.Center) {
                    Icon(Icons.Rounded.MusicNote, null, tint = Ink.Faint, modifier = Modifier.size(64.dp))
                }
            }
        }
    }

    val panel: @Composable () -> Unit = {
        Column(Modifier.width(if (env.landscape) 320.dp else 340.dp)) {
            Text(eyebrowOf(ui, paused), style = Styles.eyebrow.copy(color = if (paused) Amber else Ink.Tertiary))
            Spacer(Modifier.height(6.dp))
            if (!ui.linked) {
                Unlinked(ui, onConnect)
            } else {
                Text(
                    track?.title ?: if (ui.device == null) "Nothing playing" else "Ready",
                    style = Styles.title.copy(fontSize = 28.sp),
                    modifier = Modifier.alpha(if (paused) 0.8f else 1f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    captionOf(ui, paused),
                    style = Styles.caption.copy(color = if (paused) Amber.copy(alpha = 0.85f) else Ink.Secondary),
                    modifier = Modifier.alpha(if (paused) 0.8f else 1f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(10.dp))
                SeekBlock(
                    elapsedMs = elapsed,
                    durationMs = duration,
                    color = if (paused) Amber else mood.accent,
                    enabled = canSkip,
                    dim = if (paused) dim else 1f,
                    onSeek = { f -> if (duration > 0) onSeek((f * duration).toLong()) },
                )
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterHorizontally),
                ) {
                    Box(Modifier.alpha(if (paused) dim else 1f)) {
                        TransportButton(56.dp, null, canSkip, "Previous track", onPrevious) {
                            Icon(Icons.Rounded.SkipPrevious, null, tint = Ink.Text, modifier = Modifier.size(26.dp))
                        }
                    }
                    PlayButton(if (ui.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, mood, canPlay, onPlayPause)
                    Box(Modifier.alpha(if (paused) dim else 1f)) {
                        TransportButton(56.dp, null, canSkip, "Next track", onNext) {
                            Icon(Icons.Rounded.SkipNext, null, tint = Ink.Text, modifier = Modifier.size(26.dp))
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    if (env.landscape) {
                        VolumeCapsule(ui.volume, if (paused) Amber else mood.accent, canPlay, onVolume)
                    }
                    Text(
                        ui.device ?: "No device",
                        style = Styles.caption.copy(fontSize = 14.sp, color = Ink.Tertiary),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }

    if (env.landscape) {
        Row(
            Modifier.fillMaxSize().padding(start = 40.dp, end = 40.dp, top = 24.dp, bottom = 64.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { cover() }
            panel()
        }
    } else {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterVertically),
        ) {
            cover()
            panel()
        }
    }

    ui.webAuthUrl?.let { WebConsent(it, onCancelWeb) }
}

// ---------------------------------------------------------------------------- states

private fun eyebrowOf(ui: SpotifyUi, paused: Boolean) = when {
    !ui.linked && ui.linking -> "LINKING"
    !ui.linked -> "NOT LINKED"
    ui.limited -> "LIMITED"
    ui.track == null -> if (ui.device == null) "NOTHING PLAYING" else "READY"
    paused -> "PAUSED"
    else -> "NOW PLAYING"
}

private fun captionOf(ui: SpotifyUi, paused: Boolean): String {
    val track = ui.track
    return when {
        ui.limited -> "Playback control needs Premium"
        ui.message != null -> ui.message
        track == null && ui.device == null -> "Open Spotify on a device"
        track == null -> "${ui.device} · Tap play"
        // The eyebrow already says PAUSED; do not repeat it here.
        else -> listOf(track.artists, track.album).filter { it.isNotBlank() }.joinToString(" · ")
    }
}

@Composable
private fun Unlinked(ui: SpotifyUi, onConnect: () -> Unit) {
    Text("Link your Spotify", style = Styles.title.copy(fontSize = 28.sp))
    Spacer(Modifier.height(8.dp))
    Text(
        ui.message ?: if (ui.linking) {
            "Finish in the browser, then come back."
        } else {
            "What is playing, and the controls for it — without reaching for the Mac."
        },
        style = Styles.body.copy(fontSize = 16.sp),
    )
    if (ui.canConnect && !ui.linking) {
        Spacer(Modifier.height(20.dp))
        GlassButton(onClick = onConnect) {
            Icon(Icons.Rounded.MusicNote, null, tint = Ink.Text, modifier = Modifier.size(20.dp))
            Text("Connect Spotify", style = Styles.pillLabel)
        }
    }
}

@Composable
private fun Time(text: String) {
    Text(text, style = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 15.sp, color = Ink.Secondary))
}

// ---------------------------------------------------------------------------- controls

/**
 * Progress plus times as one scrub surface: the row is ~31 dp tall, so a finger can grab it
 * anywhere on the bar or the timestamps, and the ticks are haptic every 5 %.
 */
@Composable
private fun SeekBlock(
    elapsedMs: Long,
    durationMs: Long,
    color: Color,
    enabled: Boolean,
    dim: Float,
    onSeek: (Float) -> Unit,
) {
    var drag by remember { mutableStateOf<Float?>(null) }
    var lastStep by remember { mutableStateOf(-1) }
    val haptics = rememberHaptics()
    val progress = if (durationMs > 0) elapsedMs.toFloat() / durationMs else 0f
    val shown by animateFloatAsState((drag ?: progress).coerceIn(0f, 1f), spring(0.9f, 500f), label = "seek")
    Column(
        Modifier
            .fillMaxWidth()
            .alpha(dim)
            .semantics { contentDescription = "Seek" }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                fun emit(v: Float) {
                    drag = v
                    val step = (v * 20).toInt()
                    if (step != lastStep) { lastStep = step; haptics.tick() }
                }
                detectHorizontalDragGestures(
                    onDragStart = { emit(at(it.x)) },
                    onDragEnd = { drag?.let(onSeek); drag = null; lastStep = -1 },
                    onDragCancel = { drag = null; lastStep = -1 },
                ) { change, _ -> change.consume(); emit(at(change.position.x)) }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { onSeek((it.x / size.width).coerceIn(0f, 1f)) }
            },
    ) {
        Canvas(Modifier.fillMaxWidth().height(6.dp)) {
            val r = size.height / 2
            drawRoundRect(Color.White.copy(alpha = 0.14f), cornerRadius = CornerRadius(r))
            val w = size.width * shown
            drawRoundRect(color, size = Size(w, size.height), cornerRadius = CornerRadius(r))
            glowDot(color, Offset(w, r), 8.dp.toPx(), 0.6f)
            drawCircle(Color.White, 3.5.dp.toPx(), Offset(w, r))
        }
        Spacer(Modifier.height(4.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Time(clock(((durationMs * shown).toLong()) / 1000))
            Time(clock(durationMs / 1000))
        }
    }
}

@Composable
private fun TransportButton(
    size: Dp,
    fill: Brush?,
    enabled: Boolean,
    description: String,
    onClick: () -> Unit,
    content: @Composable () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .pressScale(source)
            .size(size)
            .then(if (fill != null) Modifier.clip(CircleShape).background(fill) else Modifier.glass(CircleShape))
            // No ripple: its state layer is a rectangle and leaves a square around a round button.
            .clickable(source, indication = null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { contentDescription = description },
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
private fun PlayButton(icon: androidx.compose.ui.graphics.vector.ImageVector, mood: Mood, enabled: Boolean, onClick: () -> Unit) {
    TransportButton(
        76.dp,
        Brush.linearGradient(listOf(mood.a, mood.c)),
        enabled,
        "Play or pause",
        onClick,
    ) {
        Icon(icon, null, tint = Color.White, modifier = Modifier.size(34.dp))
    }
}

@Composable
private fun VolumeCapsule(value: Int?, color: Color, enabled: Boolean, onChange: (Int) -> Unit) {
    var drag by remember { mutableStateOf<Float?>(null) }
    var lastStep by remember { mutableStateOf(-1) }
    val haptics = rememberHaptics()
    val shown by animateFloatAsState(drag ?: (value ?: 0) / 100f, spring(0.9f, 400f), label = "vol")
    Box(
        Modifier
            .width(120.dp)
            .height(40.dp)
            .glass(Pill)
            .semantics { contentDescription = "Volume" }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                fun emit(v: Float) {
                    drag = v
                    val step = (v * 10).toInt()
                    if (step != lastStep) { lastStep = step; haptics.tick() }
                }
                detectHorizontalDragGestures(
                    onDragStart = { emit(at(it.x)) },
                    onDragEnd = { drag?.let { onChange((it * 100).roundToInt()) }; drag = null; lastStep = -1 },
                    onDragCancel = { drag = null; lastStep = -1 },
                ) { change, _ -> change.consume(); emit(at(change.position.x)) }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            drawRoundRect(
                color.copy(alpha = 0.32f),
                size = Size(size.width * shown.coerceIn(0f, 1f), size.height),
                cornerRadius = CornerRadius(size.height / 2),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Icon(Icons.AutoMirrored.Rounded.VolumeUp, null, tint = Ink.Text, modifier = Modifier.size(16.dp))
            Text(
                "${(shown * 100).roundToInt()}",
                style = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 13.sp, color = Ink.Text),
            )
        }
    }
}

// ---------------------------------------------------------------------------- in-app consent

/** Only used when the device has no browser to hand the authorize URL to. */
@Composable
private fun WebConsent(url: String, onDismiss: () -> Unit) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        AndroidView(
            factory = { context ->
                WebView(context).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                            if (request.url.toString().startsWith(SpotifyAuthCode.REDIRECT)) onDismiss()
                            return false
                        }
                    }
                    loadUrl(url)
                }
            },
            modifier = Modifier.fillMaxSize().background(Ink.Black),
        )
    }
}
