package dev.pixeldock.features.gaming

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import dev.pixeldock.BuildConfig
import dev.pixeldock.system.KeyValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume

/**
 * Finds the Mac collector (mDNS `_pixeldock._tcp`, or a host typed in settings), keeps a
 * WebSocket open, and exposes the latest [GameStats] plus a 60-sample FPS history.
 * Absence is a normal state ([CollectorStatus.Searching]) — never an error.
 */
data class FrameBatch(val frameTimes: List<Float>, val gpuTimes: List<Float>)

class CollectorClient(
    context: Context,
    private val scope: CoroutineScope,
    private val kv: KeyValue,
) {
    private val nsd = context.getSystemService(Context.NSD_SERVICE) as NsdManager
    private val http = OkHttpClient.Builder().pingInterval(10, TimeUnit.SECONDS).connectTimeout(4, TimeUnit.SECONDS).build()

    private val _status = MutableStateFlow<CollectorStatus>(CollectorStatus.Searching)
    val status: StateFlow<CollectorStatus> = _status.asStateFlow()

    private val _fps = MutableStateFlow<List<Float>>(emptyList())
    val fpsHistory: StateFlow<List<Float>> = _fps.asStateFlow()

    private val _gpu = MutableStateFlow<List<Float>>(emptyList())
    val gpuHistory: StateFlow<List<Float>> = _gpu.asStateFlow()

    /** Rolling window (~20 s) of frame times for averages and lows. */
    private val _window = MutableStateFlow<List<Float>>(emptyList())
    val frameWindow: StateFlow<List<Float>> = _window.asStateFlow()

    /** Each second's frames as they arrive; the graph replays them at the game's own pacing. */
    private val _batches = kotlinx.coroutines.flow.MutableSharedFlow<FrameBatch>(extraBufferCapacity = 8)
    val frameBatches: kotlinx.coroutines.flow.SharedFlow<FrameBatch> = _batches

    private var job: Job? = null

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            var attempt = 0
            while (isActive) {
                // Alternate a saved host (e.g. a Tailscale IP) with Bonjour, so neither can strand us.
                val saved = kv.getString(K_HOST)?.takeIf { attempt++ % 2 == 0 }
                val target = saved?.let { it to BuildConfig.COLLECTOR_PORT } ?: discover()
                if (target != null) connect(target.first, target.second)
                _status.value = CollectorStatus.Searching
                delay(3_000)
            }
        }
    }

    fun stop() { job?.cancel(); job = null }

    private suspend fun discover(): Pair<String, Int>? = withTimeoutOrNull(10_000) {
        suspendCancellableCoroutine { cont ->
            var resolving = false
            val listener = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(t: String) = Unit
                override fun onDiscoveryStopped(t: String) = Unit
                override fun onStartDiscoveryFailed(t: String, e: Int) { if (cont.isActive) cont.resume(null) }
                override fun onStopDiscoveryFailed(t: String, e: Int) = Unit
                override fun onServiceLost(s: NsdServiceInfo) = Unit
                override fun onServiceFound(s: NsdServiceInfo) {
                    if (resolving) return
                    resolving = true
                    @Suppress("DEPRECATION")
                    nsd.resolveService(s, object : NsdManager.ResolveListener {
                        override fun onResolveFailed(s: NsdServiceInfo, e: Int) { resolving = false }
                        override fun onServiceResolved(s: NsdServiceInfo) {
                            @Suppress("DEPRECATION")
                            val host = s.host?.hostAddress
                            if (host != null && cont.isActive) cont.resume(host to s.port)
                        }
                    })
                }
            }
            nsd.discoverServices("_pixeldock._tcp", NsdManager.PROTOCOL_DNS_SD, listener)
            cont.invokeOnCancellation { runCatching { nsd.stopServiceDiscovery(listener) } }
        }
    }

    /** Suspends until the socket closes. */
    private suspend fun connect(host: String, port: Int) = suspendCancellableCoroutine { cont ->
        val name = if (host.contains(':')) "[$host]" else host
        val ws = http.newWebSocket(Request.Builder().url("ws://$name:$port/").build(), object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                _status.value = CollectorStatus.Connected(host, null)
            }
            override fun onMessage(webSocket: WebSocket, text: String) = accept(host, text)
            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) { if (cont.isActive) cont.resume(Unit) }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) { if (cont.isActive) cont.resume(Unit) }
        })
        cont.invokeOnCancellation { ws.cancel() }
    }

    internal fun accept(host: String, text: String) {
        val valid = runCatching { JSONObject(text) }.isSuccess
        if (!valid) return // malformed: keep the previous state
        val stats = GameStats.decode(text)
        val previous = (_status.value as? CollectorStatus.Connected)?.stats
        if (stats?.bundleId != previous?.bundleId) { _fps.value = emptyList(); _gpu.value = emptyList(); _window.value = emptyList() }
        // Graphs freeze while the game is paused, like the session timer.
        if (stats != null && !stats.paused) {
            stats.fps?.let { f -> _fps.value = (_fps.value + f.toFloat()).takeLast(60) }
            stats.gpu?.let { g -> _gpu.value = (_gpu.value + g.toFloat()).takeLast(60) }
            if (stats.frameTimes.isNotEmpty()) {
                _window.value = (_window.value + stats.frameTimes).takeLast(1200)
                _batches.tryEmit(FrameBatch(stats.frameTimes, stats.gpuTimes))
            }
        }
        if (stats != null) {
            GameLibrary.markPlayed(kv, stats.bundleId, System.currentTimeMillis())
            kv.putString(K_LAST, stats.bundleId)
        }
        _status.value = CollectorStatus.Connected(host, stats)
    }

    companion object {
        const val K_HOST = "collector_host"
        const val K_LAST = "last_game"
    }
}
