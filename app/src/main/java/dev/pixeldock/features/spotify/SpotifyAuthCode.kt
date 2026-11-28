package dev.pixeldock.features.spotify

import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.Base64

/**
 * The pure half of the OAuth exchange: everything here is testable on the JVM, and nothing logs a
 * verifier, a code, a state or a token.
 */
object SpotifyAuthCode {
    /** Must match the redirect registered on the Spotify dashboard and the socket the app binds. */
    const val REDIRECT = "http://127.0.0.1:8765/callback"

    val SCOPES = listOf(
        "user-read-playback-state",
        "user-modify-playback-state",
        "user-read-currently-playing",
        "user-read-private",
    )

    /** RFC 7636 S256: base64url(SHA-256(verifier)), unpadded. */
    fun pkceChallenge(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    fun authorizeUrl(clientId: String, state: String, challenge: String): String {
        fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
        val query = listOf(
            "client_id=${enc(clientId)}",
            "response_type=code",
            "redirect_uri=${enc(REDIRECT)}",
            "scope=${enc(SCOPES.joinToString(" "))}",
            "state=${enc(state)}",
            "code_challenge_method=S256",
            "code_challenge=${enc(challenge)}",
        ).joinToString("&")
        return "https://accounts.spotify.com/authorize?$query"
    }

    data class Callback(val code: String?, val state: String?, val error: String?)

    /** Reads the first line of the loopback HTTP request; null unless it targets the callback path. */
    fun parse(requestLine: String): Callback? {
        val parts = requestLine.split(' ')
        if (parts.size < 2) return null
        val target = parts[1]
        if (target.substringBefore('?') != "/callback") return null
        val params = target.substringAfter('?', "")
            .takeIf { it.isNotEmpty() }
            ?.split('&')
            ?.mapNotNull { pair ->
                val key = pair.substringBefore('=')
                if (key.isEmpty()) null else key to pair.substringAfter('=', "")
            }
            ?.toMap()
            ?: return null
        return Callback(params["code"], params["state"], params["error"])
    }

    /**
     * Token endpoint body → tokens. A refresh response may omit the refresh token; keep the previous
     * one then, and fail if there is none at all.
     */
    fun tokensFrom(json: String, previous: SpotifyTokens?, now: Long): SpotifyTokens? = runCatching {
        val o = JSONObject(json)
        val access = o.optString("access_token").ifBlank { return null }
        val refresh = o.optString("refresh_token").ifBlank { previous?.refresh } ?: return null
        val expiresIn = o.optLong("expires_in", 3600)
        SpotifyTokens(access, refresh, now + expiresIn * 1_000)
    }.getOrNull()
}
