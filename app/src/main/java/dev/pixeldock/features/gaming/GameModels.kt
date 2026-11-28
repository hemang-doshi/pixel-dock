package dev.pixeldock.features.gaming

import androidx.annotation.DrawableRes
import dev.pixeldock.R
import dev.pixeldock.system.KeyValue
import org.json.JSONObject

/** One frame of the Mac collector's feed. */
data class GameStats(
    val game: String,
    val bundleId: String,
    val fps: Double?,
    val cpu: Double?,
    val gpu: Double?,
    val sessionSeconds: Long,
    val iconPngBase64: String?,
    /** "playing" when the game is in front on the Mac, "paused" while another app is. */
    val state: String = "playing",
    /** This second's present intervals (ms), one per frame — from the full Metal HUD line. */
    val frameTimes: List<Float> = emptyList(),
    /** GPU time per frame (ms), aligned with [frameTimes]. */
    val gpuTimes: List<Float> = emptyList(),
    val gpuFrameMs: Double? = null,
    val gpuMemMB: Double? = null,
    val memMB: Double? = null,
    /** The Mac's thermal state: nominal, fair, serious, critical. */
    val thermal: String? = null,
) {
    val paused get() = state == "paused"

    companion object {
        /** Lenient decode: missing numbers become null, malformed JSON returns null. */
        fun decode(json: String): GameStats? = runCatching {
            val o = JSONObject(json)
            if (o.isNull("game")) return null
            fun num(k: String) = if (o.has(k) && !o.isNull(k)) o.getDouble(k) else null
            GameStats(
                game = o.optString("game").ifBlank { return null },
                bundleId = o.optString("bundleId"),
                fps = num("fps"),
                cpu = num("cpu"),
                gpu = num("gpu"),
                sessionSeconds = o.optLong("sessionSeconds", 0),
                iconPngBase64 = if (o.isNull("iconPngBase64")) null else o.optString("iconPngBase64").ifBlank { null },
                state = o.optString("state").ifBlank { "playing" },
                frameTimes = floats(o, "frameTimes"),
                gpuTimes = floats(o, "gpuTimes"),
                gpuFrameMs = num("gpuFrameMs"),
                gpuMemMB = num("gpuMemMB"),
                memMB = num("memMB"),
                thermal = if (o.isNull("thermal")) null else o.optString("thermal").ifBlank { null },
            )
        }.getOrNull()

        private fun floats(o: JSONObject, k: String): List<Float> {
            val a = o.optJSONArray(k) ?: return emptyList()
            return List(a.length()) { a.optDouble(it).toFloat() }.filter { it.isFinite() && it > 0f }
        }
    }
}

/** Summary of a window of frame times, the way frame-pacing tools report it. */
data class FrameStats(
    val avgFps: Float,
    /** FPS at the 99th-percentile frame time ("1% low"). */
    val low1: Float,
    /** FPS at the 99.9th-percentile frame time ("0.1% low"). */
    val low01: Float,
    val medianMs: Float,
    /** Frames slower than [stutterThreshold] in the window. */
    val stutters: Int,
)

object FrameMath {
    /** A frame is a stutter when it takes over 1.5× the median and at least 8 ms longer. */
    fun stutterThreshold(medianMs: Float) = maxOf(medianMs * 1.5f, medianMs + 8f)

    fun stats(times: List<Float>): FrameStats? {
        if (times.size < 10) return null
        val sorted = times.sorted()
        fun pct(p: Double) = sorted[((sorted.size - 1) * p).toInt().coerceIn(0, sorted.lastIndex)]
        val median = pct(0.5)
        val total = times.sum()
        return FrameStats(
            avgFps = 1000f * times.size / total,
            low1 = 1000f / pct(0.99),
            low01 = 1000f / pct(0.999),
            medianMs = median,
            stutters = times.count { it > stutterThreshold(median) },
        )
    }
}

sealed interface CollectorStatus {
    data object Searching : CollectorStatus
    data class Connected(val host: String, val stats: GameStats?) : CollectorStatus
}

/** The titles that live on GameVault, with art bundled so the shelf works offline. */
data class KnownGame(val bundleId: String, val title: String, val subtitle: String, @DrawableRes val art: Int)

object GameLibrary {
    val games = listOf(
        KnownGame("local.fh3.launcher", "Forza Horizon 3", "CrossOver", R.drawable.game_fh3),
        KnownGame("org.nxnative.0100c49025d3e000", "EA FC 27", "NXNative", R.drawable.game_fc27),
        KnownGame("com.kegworks.FarCry5284682223", "Far Cry 5", "Wine · Kegworks", R.drawable.game_fc5),
    )

    fun find(bundleId: String?) = games.firstOrNull { it.bundleId == bundleId }

    fun lastPlayed(kv: KeyValue, bundleId: String): Long? = kv.getLong("played_$bundleId")
    fun markPlayed(kv: KeyValue, bundleId: String, at: Long) = kv.putLong("played_$bundleId", at)
}
