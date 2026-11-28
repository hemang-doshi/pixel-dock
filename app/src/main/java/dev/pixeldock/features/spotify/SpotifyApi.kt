package dev.pixeldock.features.spotify

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody

/**
 * The Web API calls the store needs. Kept behind an interface so the store's logic can be tested
 * without a network.
 */
interface SpotifyTransport {
    suspend fun player(access: String): PlayerResult
    suspend fun command(access: String, method: String, path: String, body: String?): PlayerResult
    suspend fun art(url: String): ByteArray?
}

/** Status codes → the store's vocabulary, so no other file parses HTTP. */
object SpotifyStatus {
    fun result(code: Int, body: String, retryAfter: String?): PlayerResult = when {
        code == 200 -> PlayerResult.Body(body)
        code == 204 -> PlayerResult.Empty
        code == 401 -> PlayerResult.Unauthorized
        code == 429 -> PlayerResult.RateLimited(retryAfter?.toLongOrNull()?.times(1_000) ?: 2_000)
        code == 403 && body.contains("PREMIUM_REQUIRED") -> PlayerResult.PremiumRequired
        else -> PlayerResult.Failed(code)
    }
}

/**
 * OkHttp throws on a POST/PUT without a body, and most Spotify transport commands have no payload,
 * so those get an explicit empty body. Extracted so a JVM test can build every shape the store sends.
 */
internal fun spotifyCommandRequest(access: String, method: String, path: String, body: String?): Request =
    Request.Builder()
        .url("$API$path")
        .header("Authorization", "Bearer $access")
        .method(method, body?.toRequestBody(JSON) ?: ByteArray(0).toRequestBody(null))
        .build()

private const val API = "https://api.spotify.com/v1"
private val JSON = "application/json; charset=utf-8".toMediaType()

class SpotifyApi(private val http: OkHttpClient) : SpotifyTransport {
    override suspend fun player(access: String): PlayerResult = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(
                Request.Builder().url("$API/me/player").header("Authorization", "Bearer $access").build(),
            ).execute().use { response ->
                SpotifyStatus.result(response.code, response.body?.string().orEmpty(), response.header("Retry-After"))
            }
        }.getOrElse { PlayerResult.Failed(0) }
    }

    override suspend fun command(access: String, method: String, path: String, body: String?): PlayerResult =
        withContext(Dispatchers.IO) {
            runCatching {
                http.newCall(spotifyCommandRequest(access, method, path, body)).execute().use { response ->
                    SpotifyStatus.result(response.code, response.body?.string().orEmpty(), response.header("Retry-After"))
                }
            }.getOrElse { PlayerResult.Failed(0) }
        }

    override suspend fun art(url: String): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            http.newCall(Request.Builder().url(url).build()).execute().use { response ->
                if (response.isSuccessful) response.body?.bytes() else null
            }
        }.getOrNull()
    }
}
