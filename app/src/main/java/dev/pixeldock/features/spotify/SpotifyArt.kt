package dev.pixeldock.features.spotify

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import dev.pixeldock.ui.Mood
import dev.pixeldock.ui.Moods
import dev.pixeldock.ui.components.paletteMood
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Album art for the Music page and its aurora. Art is a CDN image, so it is fetched directly and
 * held in a small process cache — the Mac is not involved, and one track's cover is decoded once
 * even though the page and the shell both ask for it.
 */
private val client = OkHttpClient.Builder()
    .connectTimeout(6, TimeUnit.SECONDS)
    .readTimeout(10, TimeUnit.SECONDS)
    .build()

private val cache = LruCache<String, Bitmap>(8)

@Composable
fun rememberSpotifyArt(url: String?): ImageBitmap? {
    if (url == null) return null
    val cached = cache.get(url)
    val art by produceState(cached?.asImageBitmap(), url) {
        if (cached == null) {
            value = withContext(Dispatchers.IO) { fetch(url) }
                ?.also { cache.put(url, it) }
                ?.asImageBitmap()
        }
    }
    return art
}

/** The aurora colour for the current cover, animated like the Gaming page's game palette. */
@Composable
fun rememberSpotifyMood(url: String?): State<Mood> {
    val art = rememberSpotifyArt(url)
    val target by produceState(Moods.Neon, art) {
        value = art?.asAndroidBitmap()
            ?.let { withContext(Dispatchers.Default) { paletteMood(it, Moods.Neon) } }
            ?: Moods.Neon
    }
    val spec = tween<Color>(1400)
    val a by animateColorAsState(target.a, spec, label = "spa")
    val b by animateColorAsState(target.b, spec, label = "spb")
    val c by animateColorAsState(target.c, spec, label = "spc")
    val accent by animateColorAsState(target.accent, spec, label = "spx")
    return rememberUpdatedState(Mood(a, b, c, accent, target.glow))
}

private fun fetch(url: String): Bitmap? = runCatching {
    client.newCall(Request.Builder().url(url).build()).execute().use { response ->
        if (!response.isSuccessful) return null
        val bytes = response.body?.bytes() ?: return null
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
    }
}.getOrNull()
