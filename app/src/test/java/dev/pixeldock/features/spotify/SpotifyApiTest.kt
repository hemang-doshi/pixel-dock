package dev.pixeldock.features.spotify

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SpotifyApiTest {
    @Test fun statusCodesMapToPlayerResults() {
        assertTrue(SpotifyStatus.result(200, "{}", null) is PlayerResult.Body)
        assertEquals(PlayerResult.Empty, SpotifyStatus.result(204, "", null))
        assertEquals(PlayerResult.Unauthorized, SpotifyStatus.result(401, "", null))
        assertEquals(PlayerResult.RateLimited(3_000), SpotifyStatus.result(429, "", "3"))
        assertEquals(PlayerResult.RateLimited(2_000), SpotifyStatus.result(429, "", null))
        assertEquals(
            PlayerResult.PremiumRequired,
            SpotifyStatus.result(403, """{"error":{"reason":"PREMIUM_REQUIRED"}}""", null),
        )
        assertEquals(PlayerResult.Failed(403), SpotifyStatus.result(403, """{"error":{"reason":"UNKNOWN"}}""", null))
        assertEquals(PlayerResult.Failed(500), SpotifyStatus.result(500, "", null))
    }

    @Test fun everyCommandShapeTheStoreSendsBuildsARequest() {
        val shapes = listOf(
            Triple("PUT", "/me/player/play", null),
            Triple("PUT", "/me/player/pause", null),
            Triple("POST", "/me/player/next", null),
            Triple("POST", "/me/player/previous", null),
            Triple("PUT", "/me/player/volume?volume_percent=40", null),
            Triple("PUT", "/me/player/seek", """{"position_ms":1000}"""),
        )
        shapes.forEach { (method, path, body) ->
            val request = spotifyCommandRequest("token", method, path, body)
            assertEquals(method, request.method)
            assertTrue(request.url.toString().endsWith(path))
            // OkHttp rejects POST/PUT without a body; a bodyless command must still send one.
            assertNotNull("$method $path built no body", request.body)
        }
    }
}
