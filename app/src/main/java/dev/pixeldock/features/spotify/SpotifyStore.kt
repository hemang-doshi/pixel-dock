package dev.pixeldock.features.spotify

import android.content.Context
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Everything the Music page draws, in one immutable snapshot. The page derives its eyebrow, caption
 * and control states from these fields only, so the spec's state table has one implementation.
 */
data class SpotifyUi(
    val linked: Boolean = false,
    val linking: Boolean = false,
    val canConnect: Boolean = true,
    val track: SpotifyTrack? = null,
    val device: String? = null,
    val playing: Boolean = false,
    val volume: Int? = null,
    val limited: Boolean = false,
    val message: String? = null,
    /** Set only when no browser exists: the page renders this in an in-app WebView. */
    val webAuthUrl: String? = null,
)

/**
 * Polls the player and owns the transport. Commands are optimistic: the UI flips first and the next
 * poll is the truth. A 401 refreshes once, retries once, then quietly unlinks — but only a refusal
 * unlinks; a network failure keeps the token and retries.
 */
class SpotifyStore(
    private val session: SpotifySession,
    private val api: SpotifyTransport,
    private val scope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val io: CoroutineDispatcher = Dispatchers.IO,
) {
    private val _ui = MutableStateFlow(SpotifyUi(canConnect = session.canLink))
    val ui: StateFlow<SpotifyUi> = _ui.asStateFlow()

    private var job: Job? = null

    @Volatile private var pageVisible = false

    /** Commands and the periodic loop both poll; one at a time keeps token refresh single-flight. */
    private val pollMutex = Mutex()

    fun start() {
        if (job?.isActive == true) return
        job = scope.launch { loop() }
    }

    fun stop() {
        job?.cancel()
        job = null
    }

    /** The shell tells us when Music is on screen; it polls often only then, and catches up at once. */
    fun setPageVisible(value: Boolean) {
        pageVisible = value
        if (value) scope.launch { pollOnce() }
    }

    fun connect(context: Context) {
        if (_ui.value.linking) return
        _ui.update { it.copy(linking = true, message = null) }
        session.link(
            context,
            onWebView = { url -> _ui.update { it.copy(linking = true, webAuthUrl = url) } },
        ) { message ->
            _ui.update {
                it.copy(linking = false, webAuthUrl = null, message = message, linked = message == null)
            }
            if (message == null) scope.launch { pollOnce() }
        }
    }

    /** The user closed the in-app consent sheet; the listener keeps waiting until its own timeout. */
    fun cancelWeb() {
        _ui.update { it.copy(webAuthUrl = null) }
    }

    fun playPause() {
        val playing = !_ui.value.playing
        _ui.update { it.copy(playing = playing) }
        command("PUT", if (playing) "/me/player/play" else "/me/player/pause")
    }

    fun next() = command("POST", "/me/player/next")

    fun previous() = command("POST", "/me/player/previous")

    fun seek(ms: Long) {
        val duration = _ui.value.track?.durationMs ?: return
        val position = ms.coerceIn(0, duration)
        _ui.update { it.copy(track = it.track?.copy(progressMs = position, fetchedAt = clock())) }
        command("PUT", "/me/player/seek", """{"position_ms":$position}""")
    }

    fun setVolume(pct: Int) {
        val level = pct.coerceIn(0, 100)
        _ui.update { it.copy(volume = level) }
        command("PUT", "/me/player/volume?volume_percent=$level")
    }

    // ------------------------------------------------------------------ polling

    /** One snapshot. Returns how long the loop should wait before the next one. */
    suspend fun pollOnce(): Long = pollMutex.withLock {
        withContext(io) { poll() }
    }

    private suspend fun poll(): Long {
        var tokens = session.load()
        if (tokens == null) {
            unlink()
            return baseDelay()
        }
        if (tokens.needsRefresh(clock())) {
            when (val result = session.refresh(tokens)) {
                is RefreshResult.Ok -> tokens = result.tokens
                RefreshResult.Refused -> {
                    session.clear()
                    unlink()
                    return baseDelay()
                }
                RefreshResult.Failed -> return transient()
            }
        }
        var result = api.player(tokens.access)
        if (result == PlayerResult.Unauthorized) {
            when (val renewed = session.refresh(tokens)) {
                is RefreshResult.Ok -> tokens = renewed.tokens
                RefreshResult.Refused -> {
                    session.clear()
                    unlink()
                    return baseDelay()
                }
                RefreshResult.Failed -> return transient()
            }
            result = api.player(tokens.access)
            if (result == PlayerResult.Unauthorized) {
                session.clear()
                unlink()
                return baseDelay()
            }
        }
        return apply(result)
    }

    private fun apply(result: PlayerResult): Long = when (result) {
        is PlayerResult.Body -> {
            val playback = SpotifyJson.playback(result.json, clock())
            if (playback == null) {
                _ui.update { it.copy(linked = true, message = "Spotify sent something unreadable") }
            } else {
                _ui.update {
                    it.copy(
                        linked = true,
                        track = playback.track,
                        device = playback.device ?: it.device,
                        playing = playback.isPlaying,
                        volume = playback.volume ?: it.volume,
                        message = null,
                    )
                }
            }
            baseDelay()
        }
        PlayerResult.Empty -> {
            _ui.update { it.copy(linked = true, track = null, playing = false, message = null) }
            baseDelay()
        }
        PlayerResult.Unauthorized -> {
            unlink()
            baseDelay()
        }
        is PlayerResult.RateLimited -> {
            _ui.update { it.copy(linked = true, message = "Spotify asked to slow down") }
            result.retryAfterMs.coerceAtLeast(1_000)
        }
        PlayerResult.PremiumRequired -> {
            _ui.update { it.copy(linked = true, limited = true) }
            baseDelay()
        }
        is PlayerResult.Failed -> {
            if (result.code == 0) _ui.update { it.copy(message = "Spotify is unreachable") }
            baseDelay()
        }
    }

    /** A refresh that never reached Spotify: keep the token and try again shortly. */
    private fun transient(): Long {
        _ui.update { it.copy(message = "Spotify is unreachable") }
        return 15_000
    }

    private fun baseDelay() = if (pageVisible) 3_000L else 10_000L

    private fun unlink() {
        _ui.update {
            it.copy(linked = false, track = null, device = null, playing = false, volume = null, limited = false)
        }
    }

    private suspend fun loop() {
        while (currentCoroutineContext().isActive) {
            val wait = pollOnce()
            delay(wait)
        }
    }

    // ------------------------------------------------------------------ commands

    private fun command(method: String, path: String, body: String? = null) {
        scope.launch {
            val stored = withContext(io) { session.load() } ?: return@launch
            val tokens = if (stored.needsRefresh(clock())) {
                when (val refreshed = session.refresh(stored)) {
                    is RefreshResult.Ok -> refreshed.tokens
                    RefreshResult.Refused -> {
                        session.clear()
                        unlink()
                        return@launch
                    }
                    RefreshResult.Failed -> {
                        transient()
                        return@launch
                    }
                }
            } else {
                stored
            }
            var result = api.command(tokens.access, method, path, body)
            if (result == PlayerResult.Unauthorized) {
                val renewed = when (val refreshed = session.refresh(tokens)) {
                    is RefreshResult.Ok -> refreshed.tokens
                    else -> {
                        session.clear()
                        unlink()
                        return@launch
                    }
                }
                result = api.command(renewed.access, method, path, body)
            }
            applyCommand(result)
            pollOnce()
        }
    }

    /** What the command endpoint answers matters: 403 means Premium, 404 means no active device. */
    private fun applyCommand(result: PlayerResult) {
        when (result) {
            is PlayerResult.Body, PlayerResult.Empty -> _ui.update { it.copy(limited = false, message = null) }
            PlayerResult.PremiumRequired -> _ui.update {
                it.copy(limited = true, message = "Playback control needs Premium")
            }
            is PlayerResult.RateLimited -> _ui.update { it.copy(message = "Spotify asked to slow down") }
            is PlayerResult.Failed -> if (result.code == 404) {
                _ui.update {
                    it.copy(device = null, track = null, playing = false, message = "Open Spotify on a device")
                }
            }
            else -> Unit
        }
    }
}
