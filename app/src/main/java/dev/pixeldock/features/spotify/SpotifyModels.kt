package dev.pixeldock.features.spotify

import org.json.JSONObject

/** One track or podcast episode, as the player endpoint describes it. */
data class SpotifyTrack(
    val title: String,
    val artists: String,
    val album: String,
    val artUrl: String?,
    val durationMs: Long,
    val progressMs: Long,
    /** Wall clock when the endpoint answered; progress is interpolated from here. */
    val fetchedAt: Long,
) {
    fun progressAt(now: Long, playing: Boolean): Long {
        val raw = if (playing) progressMs + (now - fetchedAt).coerceAtLeast(0) else progressMs
        return raw.coerceIn(0, durationMs.coerceAtLeast(0))
    }
}

/** A player snapshot: the track (if any), the device that owns playback, and whether it plays. */
data class SpotifyPlayback(
    val track: SpotifyTrack?,
    val device: String?,
    val isPlaying: Boolean,
    val volume: Int? = null,
)

object SpotifyJson {
    /** Null when the body is not a player object; a body with no `item` is a valid "nothing playing". */
    fun playback(json: String, now: Long): SpotifyPlayback? = runCatching {
        val o = JSONObject(json)
        val progressMs = o.optLong("progress_ms", 0)
        val device = o.optJSONObject("device")
        SpotifyPlayback(
            track = o.optJSONObject("item")?.let { track(it, progressMs, now) },
            device = device?.optString("name")?.ifBlank { null },
            isPlaying = o.optBoolean("is_playing", false),
            volume = device?.takeIf { it.has("volume_percent") }?.optInt("volume_percent"),
        )
    }.getOrNull()

    private fun track(o: JSONObject, progressMs: Long, now: Long): SpotifyTrack {
        val album = o.optJSONObject("album") ?: o.optJSONObject("show")
        val artists = if (o.optString("type") == "episode") {
            o.optJSONObject("show")?.optString("name").orEmpty()
        } else {
            val list = o.optJSONArray("artists")
            (0 until (list?.length() ?: 0))
                .mapNotNull { list!!.optJSONObject(it)?.optString("name")?.ifBlank { null } }
                .joinToString(", ")
        }
        return SpotifyTrack(
            title = o.optString("name"),
            artists = artists,
            album = album?.optString("name").orEmpty(),
            artUrl = artUrl(album),
            durationMs = o.optLong("duration_ms", 0),
            progressMs = progressMs,
            fetchedAt = now,
        )
    }

    /** A cover for a 200 dp slot (~525 px on the Pixel 2): the largest image no bigger than 640 px. */
    private fun artUrl(album: JSONObject?): String? {
        val images = album?.optJSONArray("images") ?: return null
        val sorted = (0 until images.length())
            .mapNotNull { images.optJSONObject(it) }
            .filter { it.optString("url").isNotBlank() }
            .sortedBy { it.optInt("width", 0) }
        return (sorted.lastOrNull { it.optInt("width", 0) <= 640 } ?: sorted.lastOrNull())?.optString("url")
    }
}

/** The player endpoint's answer, classified so the store never parses status codes itself. */
sealed interface PlayerResult {
    data class Body(val json: String) : PlayerResult
    data object Empty : PlayerResult
    data object Unauthorized : PlayerResult
    data class RateLimited(val retryAfterMs: Long) : PlayerResult
    data object PremiumRequired : PlayerResult
    data class Failed(val code: Int) : PlayerResult
}

/** What the token endpoint gave us, with its own expiry so refresh is proactive. */
data class SpotifyTokens(val access: String, val refresh: String, val expiresAt: Long) {
    fun needsRefresh(now: Long) = now >= expiresAt - 60_000
}
