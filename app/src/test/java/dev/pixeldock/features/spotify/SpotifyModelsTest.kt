package dev.pixeldock.features.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyModelsTest {
    private val now = 1_700_000_000_000L

    @Test fun pkceMatchesTheRfcVector() {
        // RFC 7636 Appendix B
        assertEquals(
            "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM",
            SpotifyAuthCode.pkceChallenge("dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"),
        )
    }

    @Test fun authorizeUrlCarriesEveryScopeAndTheExactRedirect() {
        val u = SpotifyAuthCode.authorizeUrl("cid", "st", "chal")
        assertTrue(u.startsWith("https://accounts.spotify.com/authorize?"))
        listOf(
            "user-read-playback-state",
            "user-modify-playback-state",
            "user-read-currently-playing",
            "user-read-private",
        ).forEach { assertTrue(it, u.contains(it)) }
        assertTrue(u.contains("redirect_uri=http%3A%2F%2F127.0.0.1%3A8765%2Fcallback"))
        assertTrue(u.contains("code_challenge=chal"))
        assertTrue(u.contains("state=st"))
        assertTrue(u.contains("S256"))
    }

    @Test fun callbackParsesCodeAndRejectsOtherPaths() {
        val c = SpotifyAuthCode.parse("GET /callback?code=abc&state=st HTTP/1.1")!!
        assertEquals("abc", c.code)
        assertEquals("st", c.state)
        assertNull(SpotifyAuthCode.parse("POST /callback HTTP/1.1"))
        assertNull(SpotifyAuthCode.parse("GET /favicon.ico HTTP/1.1"))
        assertEquals("access_denied", SpotifyAuthCode.parse("GET /callback?error=access_denied&state=st HTTP/1.1")!!.error)
    }

    @Test fun tokenRefreshKeepsOldRefreshWhenNotRotated() {
        val prev = SpotifyTokens("a", "r", now + 10_000)
        val t = SpotifyAuthCode.tokensFrom("""{"access_token":"b","expires_in":3600}""", prev, now)!!
        assertEquals("b", t.access)
        assertEquals("r", t.refresh)
        assertEquals(now + 3_600_000, t.expiresAt)
    }

    @Test fun tokenRefreshPersistsRotation() {
        val prev = SpotifyTokens("a", "r", now)
        val t = SpotifyAuthCode.tokensFrom("""{"access_token":"b","refresh_token":"r2","expires_in":3600}""", prev, now)!!
        assertEquals("r2", t.refresh)
    }

    @Test fun needsRefreshSixtySecondsBeforeExpiry() {
        assertFalse(SpotifyTokens("a", "r", now + 120_000).needsRefresh(now))
        assertTrue(SpotifyTokens("a", "r", now + 30_000).needsRefresh(now))
    }

    @Test fun playingTrackDecodesAndProgressInterpolates() {
        val p = SpotifyJson.playback(
            """{"is_playing":true,"progress_ms":1000,
               "device":{"name":"MacBook Pro","is_active":true,"volume_percent":55},
               "item":{"name":"The Less I Know The Better","duration_ms":216000,"type":"track",
               "artists":[{"name":"Tame Impala"}],
               "album":{"name":"Currents","images":[
                 {"url":"https://i.scdn.co/x.jpg","width":640},
                 {"url":"https://i.scdn.co/s.jpg","width":300}]}}}""",
            now,
        )!!
        assertTrue(p.isPlaying)
        assertEquals("Tame Impala", p.track!!.artists)
        assertEquals("Currents", p.track!!.album)
        assertEquals("https://i.scdn.co/x.jpg", p.track!!.artUrl)
        assertEquals(4_000L, p.track!!.progressAt(now + 3_000, playing = true))
        assertEquals(1_000L, p.track!!.progressAt(now + 3_000, playing = false))
        assertEquals(216_000L, p.track!!.progressAt(now + 999_999, playing = true))
    }

    @Test fun podcastsRenderAsATrack() {
        val p = SpotifyJson.playback(
            """{"is_playing":false,"device":{"name":"Mac","is_active":true},
               "item":{"name":"Episode 12","type":"episode","duration_ms":60000,
               "show":{"name":"My Show","images":[]}}}""",
            now,
        )!!
        assertEquals("Episode 12", p.track!!.title)
        assertEquals("My Show", p.track!!.artists)
        assertNull(p.track!!.artUrl)
    }

    @Test fun emptyItemAndIdleDeviceDoNotCrash() {
        val p = SpotifyJson.playback(
            """{"is_playing":false,"device":{"name":"Mac","is_active":false}}""",
            now,
        )!!
        assertNull(p.track)
        assertEquals("Mac", p.device)
    }

    @Test fun malformedJsonReturnsNull() {
        assertNull(SpotifyJson.playback("{\"oops\"", now))
    }
}
