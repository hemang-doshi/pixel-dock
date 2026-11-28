package dev.pixeldock.ui

import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.RenderEffect
import android.os.Build
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.PagerState
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.haze
import dev.pixeldock.AppGraph
import dev.pixeldock.features.ambient.AmbientPage
import dev.pixeldock.features.focus.FocusPage
import dev.pixeldock.features.gaming.GamingPage
import dev.pixeldock.features.gaming.rememberGameMood
import dev.pixeldock.features.light.LightPage
import dev.pixeldock.features.spotify.SpotifyRoute
import dev.pixeldock.features.spotify.rememberSpotifyMood
import dev.pixeldock.system.NightHysteresis
import dev.pixeldock.system.batteryFlow
import dev.pixeldock.system.luxFlow
import dev.pixeldock.ui.components.Aurora
import dev.pixeldock.ui.components.LocalHaze
import dev.pixeldock.ui.components.rememberHaptics
import dev.pixeldock.ui.components.playChime
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.sin

enum class Mode(val label: String) { AMBIENT("Clock"), FOCUS("Focus"), GAMING("Gaming"), SPOTIFY("Music"), LIGHT("Light") }

/** What every page knows about the shell around it. */
data class PageEnv(val landscape: Boolean, val chrome: Boolean, val active: Boolean, val night: Boolean)

private const val CHROME_IDLE_MS = 1_500L
private const val LIGHT_IDLE_MS = 180_000L

@Composable
fun DockShell(graph: AppGraph, landscape: Boolean, onNight: (Boolean) -> Unit = {}) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val pages = Mode.entries
    val pager = rememberPagerState(initialPage = graph.lastPage.coerceIn(0, pages.lastIndex)) { pages.size }

    // ------------------------------------------------------------- touch → chrome visibility
    var lastTouch by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var chrome by remember { mutableStateOf(true) }
    LaunchedEffect(lastTouch, landscape) {
        chrome = true
        if (landscape) { delay(CHROME_IDLE_MS); chrome = false }
    }
    // Light is a control surface: drift home when left alone.
    LaunchedEffect(lastTouch, pager.settledPage) {
        if (pages[pager.settledPage] == Mode.LIGHT) { delay(LIGHT_IDLE_MS); pager.animateScrollToPage(0) }
    }
    LaunchedEffect(pager) {
        snapshotFlow { pager.settledPage }.drop(1).collect { haptics.tick(); graph.lastPage = it }
    }

    // ------------------------------------------------------------- live data
    val focus by graph.focus.state.collectAsState()
    val bulb by graph.bulb.state.collectAsState()
    val collector by graph.collector.status.collectAsState()
    val spotifyUi by graph.spotify.ui.collectAsState()
    val battery by remember { context.batteryFlow() }.collectAsState(initial = null)

    var justCompleted by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            if (graph.focus.tick()) { justCompleted = System.currentTimeMillis(); haptics.heavy(); playChime(context) }
            delay(1_000)
        }
    }
    val celebrating = System.currentTimeMillis() - justCompleted < 20_000

    // ------------------------------------------------------------- night mode
    var nightPref by remember { mutableStateOf(graph.nightPref) }
    var autoNight by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        val h = NightHysteresis()
        context.luxFlow().collect { autoNight = h.update(it, System.currentTimeMillis()) }
    }
    val night = when (nightPref) { "on" -> true; "off" -> false; else -> autoNight && landscape }
    LaunchedEffect(night) { onNight(night) }
    val nightAmount by animateFloatAsState(if (night) 1f else 0f, tween(1500), label = "night")

    // ------------------------------------------------------------- moods
    val ambientMood = animateMood(Moods.Midnight)
    val focusMood = animateMood(
        when {
            celebrating -> Moods.Bloom
            focus.paused -> Moods.Paused
            else -> Moods.Ember
        },
    )
    val gameMood = rememberGameMood(collector)
    val musicMood = rememberSpotifyMood(spotifyUi.track?.artUrl)
    val lightMood = animateMood(
        if (bulb.online && bulb.power) {
            val c = bulb.displayColor
            Mood(c, c.copy(alpha = 1f).let { androidx.compose.ui.graphics.lerp(it, Color(0xFF2B1B4A), 0.35f) }, c, c, 0.55f + 0.6f * bulb.level)
        } else Moods.LampOff,
    )
    val moods = listOf(ambientMood, focusMood, gameMood, musicMood, lightMood)

    // The store polls often only while Music is on screen.
    LaunchedEffect(graph.spotify) {
        snapshotFlow { pager.settledPage == Mode.SPOTIFY.ordinal }
            .collect { graph.spotify.setPageVisible(it) }
    }

    // ------------------------------------------------------------- burn-in orbit (±3 dp, 10 min)
    val orbit by remember {
        kotlinx.coroutines.flow.flow {
            while (true) {
                val t = System.currentTimeMillis() / 1000.0
                emit(Offset((3 * sin(t * 2 * Math.PI / 600)).toFloat(), (3 * sin(t * 2 * Math.PI / 420 + 1.3)).toFloat()))
                delay(10_000)
            }
        }
    }.collectAsState(initial = Offset.Zero)

    val haze = remember { HazeState() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Ink.Black)
            .testTag("shell")
            .pointerInput(Unit) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    lastTouch = System.currentTimeMillis()
                }
            }
            .nightFilter { nightAmount },
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .offset { if (landscape) IntOffset(orbit.x.dp.roundToPx(), orbit.y.dp.roundToPx()) else IntOffset.Zero }
                .haze(haze),
        ) {
            Aurora(
                mood = { blendedMood(pager, moods) },
                running = !night,
                intensity = { 1f - 0.7f * nightAmount },
            )
            HorizontalPager(
                state = pager,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (landscape) Modifier else Modifier.windowInsetsPadding(WindowInsets.systemBars)),
                beyondViewportPageCount = 1,
                key = { pages[it].name },
            ) { index ->
                val env = PageEnv(landscape, chrome, pager.settledPage == index, night)
                Box(
                    Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            val off = (pager.currentPage - index) + pager.currentPageOffsetFraction
                            val a = abs(off).coerceIn(0f, 1f)
                            alpha = 1f - 0.75f * a
                            scaleX = 1f - 0.08f * a
                            scaleY = scaleX
                            translationX = -off * size.width * 0.12f // push neighbours outward: depth, never bleed
                        },
                ) {
                    when (pages[index]) {
                        Mode.AMBIENT -> AmbientPage(graph, env, battery, focus, bulb, collector)
                        Mode.FOCUS -> FocusPage(graph.focus, focus, env, celebrating)
                        Mode.GAMING -> GamingPage(graph, collector, env)
                        Mode.SPOTIFY -> SpotifyRoute(graph.spotify, env, musicMood.value)
                        Mode.LIGHT -> LightPage(graph.bulb, bulb, env, onSetAddress = { graph.setBulbIp(it) })
                    }
                }
            }
        }

        CompositionLocalProvider(LocalHaze provides haze) {
            AnimatedVisibility(
                visible = chrome,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .then(if (landscape) Modifier else Modifier.windowInsetsPadding(WindowInsets.systemBars))
                    .padding(bottom = 14.dp),
                enter = fadeIn(tween(220)) + slideInVertically(spring(0.8f, 380f)) { it / 2 },
                exit = fadeOut(tween(400)) + slideOutVertically(tween(400)) { it / 3 },
            ) {
                ModeDock(
                    selected = pager.targetPage,
                    focusProgress = if (focus.idle) null else { { focus.progress(System.currentTimeMillis()) } },
                    accent = { blendedMood(pager, moods).accent },
                    nightPref = nightPref,
                    onNight = {
                        nightPref = when (nightPref) { "auto" -> "on"; "on" -> "off"; else -> "auto" }
                        graph.nightPref = nightPref
                        haptics.click()
                    },
                    onSelect = { i ->
                        haptics.click()
                        scope.launch { pager.animateScrollToPage(i, animationSpec = spring(0.85f, 260f)) }
                    },
                )
            }
            AnimatedVisibility(
                visible = chrome && pages[pager.targetPage] != Mode.AMBIENT,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .then(if (landscape) Modifier else Modifier.windowInsetsPadding(WindowInsets.systemBars))
                    .padding(top = 14.dp, end = 20.dp),
                enter = fadeIn(),
                exit = fadeOut(tween(400)),
            ) {
                StatusCluster(battery)
            }
        }
    }
}

@Composable
private fun animateMood(target: Mood): State<Mood> {
    val spec = tween<Color>(1400)
    val a by animateColorAsState(target.a, spec, label = "a")
    val b by animateColorAsState(target.b, spec, label = "b")
    val c by animateColorAsState(target.c, spec, label = "c")
    val accent by animateColorAsState(target.accent, spec, label = "accent")
    val glow by animateFloatAsState(target.glow, tween(1400), label = "glow")
    return rememberUpdatedState(Mood(a, b, c, accent, glow))
}

/** The aurora morphs continuously between neighbouring pages while swiping. */
private fun blendedMood(pager: PagerState, moods: List<State<Mood>>): Mood {
    val pos = (pager.currentPage + pager.currentPageOffsetFraction).coerceIn(0f, (moods.size - 1).toFloat())
    val i = floor(pos).toInt().coerceAtMost(moods.size - 1)
    val j = (i + 1).coerceAtMost(moods.size - 1)
    return Mood.lerp(moods[i].value, moods[j].value, pos - i)
}

/**
 * Night mode: the whole UI through a red-only luminance matrix (preserves dark adaptation and
 * keeps the desk dim), blended in by [amount].
 */
private fun Modifier.nightFilter(amount: () -> Float): Modifier = graphicsLayer {
    val t = amount()
    if (t <= 0.01f || Build.VERSION.SDK_INT < 31) { renderEffect = null; return@graphicsLayer }
    val keep = 1f - t
    val red = floatArrayOf(0.30f, 0.59f, 0.11f)
    val m = ColorMatrix(
        floatArrayOf(
            keep + t * red[0] * 1.1f, t * red[1] * 1.1f, t * red[2] * 1.1f, 0f, 0f,
            t * 0.02f, keep + t * 0.05f, 0f, 0f, 0f,
            0f, 0f, keep + t * 0.02f, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        ),
    )
    renderEffect = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(m)).asComposeRenderEffect()
}
