package dev.pixeldock.features.focus

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pixeldock.system.rememberNow
import dev.pixeldock.ui.Ink
import dev.pixeldock.ui.Moods
import dev.pixeldock.ui.PageEnv
import dev.pixeldock.ui.Sora
import dev.pixeldock.ui.Styles
import dev.pixeldock.ui.components.GlassButton
import dev.pixeldock.ui.components.GlassChip
import dev.pixeldock.ui.components.ProgressRing
import dev.pixeldock.ui.components.RollingText
import dev.pixeldock.ui.components.rememberHaptics

private val presets = listOf(15, 25, 45, 60)

@Composable
fun FocusPage(store: FocusStore, s: FocusState, env: PageEnv, celebrating: Boolean) {
    val now by rememberNow(250)
    val haptics = rememberHaptics()
    val mood = when { celebrating -> Moods.Bloom; s.paused -> Moods.Paused; else -> Moods.Ember }

    // Walk away while it runs → controls recede and the ring takes the stage.
    val immersive = env.landscape && s.running && !env.chrome
    val ringSize by animateDpAsState(if (immersive) 330.dp else 270.dp, spring(0.85f, 140f), label = "ring")

    val breathe = rememberInfiniteTransition(label = "breathe")
    val pulse by breathe.animateFloat(1f, 1.025f, infiniteRepeatable(tween(4000), RepeatMode.Reverse), label = "pulse")

    val ring: @Composable () -> Unit = {
        Box(
            Modifier
                .size(ringSize)
                .graphicsLayer { if (s.running) { scaleX = pulse; scaleY = pulse } },
            contentAlignment = Alignment.Center,
        ) {
            val progressShown by animateFloatAsState(
                when { celebrating -> 1f; s.idle -> 0f; else -> s.progress(now) },
                spring(1f, 60f), label = "progress",
            )
            ProgressRing(
                progress = { progressShown },
                colors = listOf(mood.b, mood.a, mood.c, mood.accent),
                modifier = Modifier.fillMaxSize(),
                stroke = 14.dp,
            )
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                val remaining = if (celebrating) 0 else s.remainingMs(now)
                val totalSec = ((remaining + 999) / 1000).toInt()
                RollingText(
                    "%02d:%02d".format(totalSec / 60, totalSec % 60),
                    TextStyle(fontFamily = Sora, fontWeight = FontWeight.Light, fontSize = if (immersive) 76.sp else 60.sp, color = Ink.Text, letterSpacing = (-1).sp),
                    down = true,
                )
                AnimatedContent(
                    when { celebrating -> "Session complete"; s.paused -> "Paused"; s.running -> "Focusing"; else -> "Ready" },
                    transitionSpec = { fadeIn(tween(300)) togetherWith fadeOut(tween(300)) },
                    label = "state",
                ) { Text(it.uppercase(), style = Styles.eyebrow.copy(color = mood.accent.copy(alpha = 0.9f))) }
            }
        }
    }

    val controls: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.Center) {
            Text("Deep work", style = Styles.title)
            Spacer(Modifier.height(4.dp))
            Text(
                if (s.todaySessions == 0) "No sessions yet today" else "${s.todaySessions} today · ${s.todayMinutes} min focused",
                style = Styles.body,
            )
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                presets.forEach { m ->
                    GlassChip(
                        text = "$m",
                        selected = s.durationMs == m * 60_000L,
                        accent = mood.accent,
                        enabled = s.idle,
                        onClick = { haptics.tick(); store.select(m) },
                        modifier = Modifier.width(64.dp),
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                val (label, icon) = when {
                    s.running -> "Pause" to Icons.Rounded.Pause
                    s.paused -> "Resume" to Icons.Rounded.PlayArrow
                    else -> "Start ${s.durationMs / 60_000} min" to Icons.Rounded.PlayArrow
                }
                GlassButton(
                    onClick = {
                        haptics.confirm()
                        when { s.running -> store.pause(); s.paused -> store.resume(); else -> store.start() }
                    },
                    fill = Brush.horizontalGradient(listOf(mood.a, mood.c)),
                    modifier = Modifier.width(196.dp),
                ) {
                    Icon(icon, null, tint = Color.White, modifier = Modifier.size(22.dp))
                    Text(label, style = Styles.label.copy(color = Color.White))
                }
                AnimatedVisibility(!s.idle, enter = fadeIn() + expandHorizontally(), exit = fadeOut() + shrinkHorizontally()) {
                    GlassButton(onClick = { haptics.click(); store.reset() }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp), modifier = Modifier.width(56.dp)) {
                        Icon(Icons.Rounded.Replay, "Reset", tint = Ink.Secondary, modifier = Modifier.size(22.dp))
                    }
                }
            }
        }
    }

    if (env.landscape) {
        Row(Modifier.fillMaxSize().padding(horizontal = 32.dp, vertical = 24.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f).fillMaxHeight(), contentAlignment = Alignment.Center) { ring() }
            AnimatedVisibility(
                visible = !immersive,
                enter = fadeIn(tween(400)) + expandHorizontally(spring(0.9f, 200f)),
                exit = fadeOut(tween(500)) + shrinkHorizontally(spring(0.9f, 140f)),
            ) {
                Box(Modifier.width(360.dp).padding(start = 16.dp)) { controls() }
            }
        }
    } else {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(32.dp, Alignment.CenterVertically),
        ) { ring(); controls() }
    }
}
