package dev.pixeldock.features.spotify

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.SocketTimeoutException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit

/** What the token endpoint said: a usable token, a refusal, or a network failure worth retrying. */
sealed interface RefreshResult {
    data class Ok(val tokens: SpotifyTokens) : RefreshResult

    /** Spotify rejected the grant (revoked, rotated away, wrong scope): re-consent is the only cure. */
    data object Refused : RefreshResult

    /** The request never completed. The stored tokens are still valid; retry later. */
    data object Failed : RefreshResult
}

/**
 * Tokens and the one-time link. Deliberately has no dependency on the app's lifecycle: opening the
 * browser puts the activity in `onStop()`, so the loopback socket that receives the redirect must
 * live on this object's own scope, not the graph's.
 */
interface SpotifySession {
    /** False when no client ID was provisioned; the page then offers no connect button. */
    val canLink: Boolean
    fun load(): SpotifyTokens?
    fun clear()
    suspend fun refresh(old: SpotifyTokens): RefreshResult

    /**
     * Fire-and-forget consent. [onWebView] receives the authorize URL when no browser can be
     * opened, so the page can render it in-app instead of failing the whole flow. [onResult]
     * receives null on success, else a one-line reason.
     */
    fun link(context: Context, onWebView: (String) -> Unit, onResult: (String?) -> Unit)
}

class SpotifyAuth(
    private val context: Context,
    private val http: OkHttpClient,
    private val clientId: String,
) : SpotifySession {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    /** Built once, at construction (application start), so no screen ever pays for the Keystore. */
    private val masterKey: MasterKey? = runCatching {
        MasterKey.Builder(context, KEY_ALIAS).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
    }.getOrNull()

    private var cached: SharedPreferences? = null

    override val canLink: Boolean get() = clientId.isNotBlank()

    override fun load(): SpotifyTokens? {
        val p = prefs() ?: return null
        return runCatching {
            val access = p.getString(K_ACCESS, null) ?: return null
            val refresh = p.getString(K_REFRESH, null) ?: return null
            SpotifyTokens(access, refresh, p.getLong(K_EXPIRES, 0L))
        }.getOrElse {
            // The ciphertext and the Keystore key disagree: forget both rather than crash on every read.
            reset()
            null
        }
    }

    override fun clear() {
        runCatching { prefs()?.edit()?.clear()?.apply() }
    }

    override suspend fun refresh(old: SpotifyTokens): RefreshResult {
        val body = FormBody.Builder()
            .add("grant_type", "refresh_token")
            .add("refresh_token", old.refresh)
            .add("client_id", clientId)
            .build()
        val result = post(body, old)
        if (result is RefreshResult.Ok) save(result.tokens)
        return result
    }

    override fun link(context: Context, onWebView: (String) -> Unit, onResult: (String?) -> Unit) {
        if (!canLink) {
            onResult("Add spotify.clientId to local.properties")
            return
        }
        val app = context.applicationContext
        // This scope is never cancelled by AppGraph.stop(); the socket below has its own timeout.
        scope.launch {
            val server = runCatching {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(LOOPBACK, PORT))
                    soTimeout = TimeUnit.MINUTES.toMillis(5).toInt()
                }
            }.getOrElse {
                onResult("Port $PORT is busy on this device")
                return@launch
            }
            server.use {
                val verifier = randomUrlSafe(64)
                val state = randomUrlSafe(32)
                val url = SpotifyAuthCode.authorizeUrl(clientId, state, SpotifyAuthCode.pkceChallenge(verifier))
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                if (runCatching { app.startActivity(intent) }.isFailure) {
                    // No browser: the page renders the same URL in a WebView and this keeps waiting.
                    onWebView(url)
                }
                val request = awaitCallback(server, state)
                if (request == null) {
                    onResult("Linking timed out")
                    return@launch
                }
                val callback = SpotifyAuthCode.parse(request)
                if (callback == null) {
                    onResult("Spotify rejected the request state")
                    return@launch
                }
                if (callback.error != null) {
                    onResult(if (callback.error == "access_denied") "Spotify link was declined" else "Spotify refused: ${callback.error}")
                    return@launch
                }
                val code = callback.code
                if (code == null) {
                    onResult("Spotify did not return a code. Try again.")
                    return@launch
                }
                val body = FormBody.Builder()
                    .add("client_id", clientId)
                    .add("grant_type", "authorization_code")
                    .add("code", code)
                    .add("redirect_uri", SpotifyAuthCode.REDIRECT)
                    .add("code_verifier", verifier)
                    .build()
                when (val result = post(body, null)) {
                    is RefreshResult.Ok -> {
                        save(result.tokens)
                        onResult(null)
                    }
                    RefreshResult.Refused -> onResult("Spotify did not accept the link. Try again.")
                    RefreshResult.Failed -> onResult("Could not reach Spotify. Try again.")
                }
            }
        }
    }

    // ------------------------------------------------------------------ loopback

    /**
     * Waits for a request that targets /callback and carries our state. Anything else (a preconnect,
     * another local app poking the port, a favicon) gets a plain 404 and the wait continues.
     */
    private suspend fun awaitCallback(server: ServerSocket, state: String): String? = withContext(Dispatchers.IO) {
        val deadline = System.currentTimeMillis() + TimeUnit.MINUTES.toMillis(5)
        while (System.currentTimeMillis() < deadline) {
            val line = try {
                server.accept().use { socket ->
                    socket.soTimeout = 5_000
                    val reader = BufferedReader(InputStreamReader(socket.getInputStream(), Charsets.US_ASCII))
                    val first = reader.readLine().orEmpty()
                    val ours = SpotifyAuthCode.parse(first)?.state?.let {
                        MessageDigest.isEqual(it.toByteArray(), state.toByteArray())
                    } == true
                    respond(socket.getOutputStream(), ours)
                    if (ours) first else null
                }
            } catch (e: SocketTimeoutException) {
                continue
            } catch (e: Exception) {
                return@withContext null
            }
            if (line != null) return@withContext line
        }
        null
    }

    /** The browser is told to return to the dock; the exchange happens after the socket closes. */
    private fun respond(out: java.io.OutputStream, ours: Boolean) {
        val body = if (ours) RETURN_PAGE else NOT_HERE_PAGE
        val bytes = body.toByteArray()
        val head = "HTTP/1.1 ${if (ours) "200 OK" else "404 Not Found"}\r\nContent-Type: text/html; charset=utf-8\r\n" +
            "Content-Length: ${bytes.size}\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n"
        runCatching {
            out.write(head.toByteArray())
            out.write(bytes)
            out.flush()
        }
    }

    // ------------------------------------------------------------------ tokens

    private suspend fun post(body: FormBody, previous: SpotifyTokens?): RefreshResult =
        withContext(Dispatchers.IO) {
            runCatching {
                val request = Request.Builder().url(TOKEN_URL).post(body).build()
                http.newCall(request).execute().use { response ->
                    val text = response.body?.string().orEmpty()
                    when {
                        response.isSuccessful -> SpotifyAuthCode
                            .tokensFrom(text, previous, System.currentTimeMillis())
                            ?.let { RefreshResult.Ok(it) }
                            ?: RefreshResult.Refused
                        // 400/401 mean the grant itself is dead; anything else may be transient.
                        response.code == 400 || response.code == 401 -> RefreshResult.Refused
                        else -> RefreshResult.Failed
                    }
                }
            }.getOrElse { RefreshResult.Failed }
        }

    private fun save(tokens: SpotifyTokens) {
        runCatching {
            prefs()?.edit()
                ?.putString(K_ACCESS, tokens.access)
                ?.putString(K_REFRESH, tokens.refresh)
                ?.putLong(K_EXPIRES, tokens.expiresAt)
                ?.apply()
        }
    }

    @Synchronized
    private fun prefs(): SharedPreferences? {
        cached?.let { return it }
        val key = masterKey ?: return null
        return runCatching {
            EncryptedSharedPreferences.create(
                context,
                FILE,
                key,
                EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
            )
        }.getOrElse {
            reset()
            null
        }.also { cached = it }
    }

    private fun reset() {
        cached = null
        runCatching { context.deleteSharedPreferences(FILE) }
        runCatching {
            java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.deleteEntry(KEY_ALIAS)
        }
    }

    private fun randomUrlSafe(bytes: Int): String {
        val raw = ByteArray(bytes).also { SecureRandom().nextBytes(it) }
        return Base64.getUrlEncoder().withoutPadding().encodeToString(raw)
    }

    private companion object {
        const val TOKEN_URL = "https://accounts.spotify.com/api/token"
        const val LOOPBACK = "127.0.0.1"
        const val PORT = 8765
        const val FILE = "spotify.secrets"
        const val KEY_ALIAS = "pixeldock.spotify"
        const val K_ACCESS = "access"
        const val K_REFRESH = "refresh"
        const val K_EXPIRES = "expires_at"

        val RETURN_PAGE = """<!doctype html><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Pixel Dock</title><style>body{background:#000;color:#f4f4f8;font:17px system-ui;
margin:0;display:grid;place-items:center;height:100vh;text-align:center}p{color:#9a9aa8}</style>
<div><h1 style="font-weight:600">Return to Pixel Dock</h1><p>Finish there — this tab can close.</p></div>"""

        val NOT_HERE_PAGE = """<!doctype html><meta charset="utf-8"><title>Pixel Dock</title>Not found."""
    }
}
