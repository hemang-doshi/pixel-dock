package dev.pixeldock.features.spotify

import android.content.Context
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class FakeSession(
    var tokens: SpotifyTokens? = SpotifyTokens("a", "r", Long.MAX_VALUE),
    override val canLink: Boolean = true,
) : SpotifySession {
    var refreshed = 0
    var cleared = 0
    var refusal: RefreshResult? = null

    override fun load() = tokens
    override fun clear() {
        cleared++
        tokens = null
    }

    override suspend fun refresh(old: SpotifyTokens): RefreshResult {
        refreshed++
        refusal?.let { return it }
        val current = tokens ?: return RefreshResult.Refused
        // A refresh moves the expiry forward, like the real endpoint.
        val renewed = current.copy(expiresAt = current.expiresAt.coerceAtMost(Long.MAX_VALUE - 3_600_000L) + 3_600_000L)
        tokens = renewed
        return RefreshResult.Ok(renewed)
    }

    override fun link(context: Context, onWebView: (String) -> Unit, onResult: (String?) -> Unit) =
        onResult(null)
}

private class FakeApi(
    private var results: MutableList<PlayerResult>,
    var commandResult: PlayerResult = PlayerResult.Empty,
) : SpotifyTransport {
    constructor(result: PlayerResult) : this(mutableListOf(result))
    constructor(result: PlayerResult, commandResult: PlayerResult) : this(mutableListOf(result), commandResult)
    val commands = mutableListOf<Triple<String, String, String?>>()

    override suspend fun player(access: String) =
        if (results.size > 1) results.removeAt(0) else results.first()

    override suspend fun command(access: String, method: String, path: String, body: String?): PlayerResult {
        commands += Triple(method, path, body)
        return commandResult
    }

    override suspend fun art(url: String): ByteArray? = null
}

@OptIn(ExperimentalCoroutinesApi::class)
class SpotifyStoreTest {
    private val now = 1_800_000_000_000L
    private val trackBody = """{"is_playing":true,"progress_ms":1000,
        "device":{"name":"MacBook Pro","is_active":true,"volume_percent":55},
        "item":{"name":"The Less I Know The Better","duration_ms":216000,"type":"track",
        "artists":[{"name":"Tame Impala"}],"album":{"name":"Currents","images":[]}}}"""

    private fun kotlinx.coroutines.test.TestScope.store(
        session: FakeSession = FakeSession(),
        api: FakeApi,
    ) = SpotifyStore(session, api, this, clock = { now }, io = UnconfinedTestDispatcher(testScheduler))

    @Test fun unauthorizedRefreshesOnceThenUnlinks() = runTest {
        val session = FakeSession()
        val store = store(session, FakeApi(PlayerResult.Unauthorized))
        store.pollOnce()
        assertEquals(1, session.refreshed)
        assertEquals(1, session.cleared)
        assertFalse(store.ui.value.linked)
    }

    @Test fun unauthorizedThenRetrySucceeds() = runTest {
        val session = FakeSession()
        val api = FakeApi(mutableListOf(PlayerResult.Unauthorized, PlayerResult.Body(trackBody)))
        val store = store(session, api)
        store.pollOnce()
        assertEquals(1, session.refreshed)
        assertNotNull(store.ui.value.track)
        assertTrue(store.ui.value.linked)
    }

    @Test fun aRefreshThatNeverReachedSpotifyKeepsTheToken() = runTest {
        val session = FakeSession().apply { refusal = RefreshResult.Failed }
        val store = store(session, FakeApi(PlayerResult.Unauthorized))
        store.pollOnce()
        assertEquals(1, session.refreshed)
        assertEquals(0, session.cleared)
        assertNotNull(session.tokens)
        assertTrue(store.ui.value.message!!.contains("unreachable", ignoreCase = true))
    }

    @Test fun aRefusedGrantUnlinks() = runTest {
        val session = FakeSession().apply { refusal = RefreshResult.Refused }
        val store = store(session, FakeApi(PlayerResult.Unauthorized))
        store.pollOnce()
        assertEquals(1, session.cleared)
        assertFalse(store.ui.value.linked)
    }

    @Test fun emptyPlayerKeepsTheDeviceAndGoesIdle() = runTest {
        val api = FakeApi(mutableListOf(PlayerResult.Body(trackBody), PlayerResult.Empty))
        val store = store(api = api)
        store.pollOnce()
        assertEquals("MacBook Pro", store.ui.value.device)
        store.pollOnce()
        assertNull(store.ui.value.track)
        assertEquals("MacBook Pro", store.ui.value.device)
        assertFalse(store.ui.value.playing)
    }

    @Test fun rateLimitedAsksTheLoopToWait() = runTest {
        val store = store(api = FakeApi(PlayerResult.RateLimited(3_000)))
        assertEquals(3_000L, store.pollOnce())
        assertTrue(store.ui.value.message!!.contains("slow down", ignoreCase = true))
    }

    @Test fun aPremiumRefusalOutlastsTheNextPoll() = runTest {
        val api = FakeApi(PlayerResult.Body(trackBody), commandResult = PlayerResult.PremiumRequired)
        val store = store(api = api)
        store.pollOnce()
        store.playPause()
        advanceUntilIdle()
        assertTrue(store.ui.value.limited)
    }

    @Test fun aSuccessfulCommandClearsTheLimitation() = runTest {
        val api = FakeApi(PlayerResult.Body(trackBody), commandResult = PlayerResult.PremiumRequired)
        val store = store(api = api)
        store.pollOnce()
        store.playPause()
        advanceUntilIdle()
        api.commandResult = PlayerResult.Empty
        store.playPause()
        advanceUntilIdle()
        assertFalse(store.ui.value.limited)
    }

    @Test fun aCommandWithNoActiveDeviceForgetsTheDevice() = runTest {
        val api = FakeApi(
            mutableListOf(PlayerResult.Body(trackBody), PlayerResult.Empty),
            commandResult = PlayerResult.Failed(404),
        )
        val store = store(api = api)
        store.pollOnce()
        assertEquals("MacBook Pro", store.ui.value.device)
        store.next()
        advanceUntilIdle()
        assertNull(store.ui.value.device)
        assertNull(store.ui.value.track)
    }

    @Test fun playPauseIsOptimisticAndSendsTheCommand() = runTest {
        val api = FakeApi(PlayerResult.Body(trackBody))
        val store = store(api = api)
        store.pollOnce()
        assertTrue(store.ui.value.playing)
        store.playPause()
        assertFalse(store.ui.value.playing)
        advanceUntilIdle()
        assertEquals("PUT", api.commands.last().first)
        assertEquals("/me/player/pause", api.commands.last().second)
    }

    @Test fun seekClampsToTheTrackLength() = runTest {
        val api = FakeApi(PlayerResult.Body(trackBody))
        val store = store(api = api)
        store.pollOnce()
        store.seek(999_999)
        advanceUntilIdle()
        assertEquals("""{"position_ms":216000}""", api.commands.last().third)
    }

    @Test fun commandsDoNothingWithoutTokens() = runTest {
        val api = FakeApi(PlayerResult.Body(trackBody))
        val store = store(FakeSession(tokens = null), api)
        store.next()
        advanceUntilIdle()
        assertTrue(api.commands.isEmpty())
    }

    @Test fun volumeRidesThePlayerSnapshot() = runTest {
        val store = store(api = FakeApi(PlayerResult.Body(trackBody)))
        store.pollOnce()
        assertEquals(55, store.ui.value.volume)
    }

    @Test fun canConnectComesFromTheSession() = runTest {
        val store = store(FakeSession(canLink = false), FakeApi(PlayerResult.Empty))
        assertFalse(store.ui.value.canConnect)
    }

    @Test fun enteringThePagePollsImmediately() = runTest {
        val api = FakeApi(PlayerResult.Body(trackBody))
        val store = store(api = api)
        store.setPageVisible(true)
        advanceUntilIdle()
        assertNotNull(store.ui.value.track)
    }

    @Test fun aCommandRefreshesAnExpiredTokenFirst() = runTest {
        val session = FakeSession(SpotifyTokens("old", "r", now - 1_000))
        val api = FakeApi(PlayerResult.Body(trackBody))
        val store = store(session, api)
        store.next()
        advanceUntilIdle()
        assertEquals(1, session.refreshed)
        assertTrue(api.commands.isNotEmpty())
    }

    @Test fun pollsNeverOverlap() = runTest {
        var inFlight = 0
        var maxInFlight = 0
        val api = object : SpotifyTransport {
            override suspend fun player(access: String): PlayerResult {
                inFlight++
                maxInFlight = maxOf(maxInFlight, inFlight)
                kotlinx.coroutines.delay(10)
                inFlight--
                return PlayerResult.Empty
            }

            override suspend fun command(
                access: String,
                method: String,
                path: String,
                body: String?,
            ): PlayerResult = PlayerResult.Empty

            override suspend fun art(url: String): ByteArray? = null
        }
        val store = SpotifyStore(FakeSession(), api, this, clock = { now }, io = UnconfinedTestDispatcher(testScheduler))
        val first = launch { store.pollOnce() }
        val second = launch { store.pollOnce() }
        first.join()
        second.join()
        assertEquals(1, maxInFlight)
    }
}
