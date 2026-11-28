package dev.pixeldock

import android.app.Application
import android.content.Context
import dev.pixeldock.features.focus.FocusStore
import dev.pixeldock.features.gaming.CollectorClient
import dev.pixeldock.features.light.BulbRepository
import dev.pixeldock.features.spotify.SpotifyApi
import dev.pixeldock.features.spotify.SpotifyAuth
import dev.pixeldock.features.spotify.SpotifyStore
import dev.pixeldock.system.PrefsKeyValue
import dev.pixeldock.ui.migratePageIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import okhttp3.OkHttpClient
import java.util.concurrent.TimeUnit

/** Everything long-lived, created once per process. */
class AppGraph(context: Context) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    val kv = PrefsKeyValue(context.getSharedPreferences("pixeldock", Context.MODE_PRIVATE))

    val focus = FocusStore(kv)

    val bulb = BulbRepository(
        scope,
        kv,
        credentials = {
            val dev = kv.getString(BulbRepository.K_DEV) ?: BuildConfig.TUYA_DEV_ID
            val key = kv.getString(BulbRepository.K_KEY) ?: BuildConfig.TUYA_LOCAL_KEY
            if (dev.isBlank() || key.isBlank()) null else dev to key
        },
        wifi = context.applicationContext.getSystemService(android.content.Context.WIFI_SERVICE) as? android.net.wifi.WifiManager,
    )

    val collector = CollectorClient(context, scope, kv)

    private val http = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    // Auth keeps its own scope (see SpotifyAuth): the loopback listener must outlive onStop().
    val spotify = SpotifyStore(
        session = SpotifyAuth(context.applicationContext, http, BuildConfig.SPOTIFY_CLIENT_ID),
        api = SpotifyApi(http),
        scope = scope,
    )

    init {
        // The collector host is infrastructure, not user state: local.properties wins when set,
        // so a dead mDNS path (band-isolated APs) can be overridden from the config file.
        if (BuildConfig.COLLECTOR_HOST.isNotBlank()) {
            kv.putString(CollectorClient.K_HOST, BuildConfig.COLLECTOR_HOST)
        }
        // One-time: Music was inserted at index 3, so older saved pages sit one short.
        if (kv.getLong("page_mode_v2") == null) {
            val stored = (kv.getLong("page") ?: 0L).toInt()
            kv.putLong("page", migratePageIndex(stored).toLong())
            kv.putLong("page_mode_v2", 1)
        }
    }

    /** Manual bulb address, for networks that drop the discovery broadcast. */
    fun setBulbIp(ip: String) {
        bulb.setAddress(ip)
    }

    fun start() { bulb.start(); collector.start(); spotify.start() }
    fun stop() { bulb.stop(); collector.stop(); spotify.stop() }

    var nightPref: String
        get() = kv.getString("night") ?: "auto"
        set(v) = kv.putString("night", v)

    var lastPage: Int
        get() = (kv.getLong("page") ?: 0L).toInt()
        set(v) = kv.putLong("page", v.toLong())

    var ambientFace: Int
        get() = (kv.getLong("face") ?: 0L).toInt()
        set(v) = kv.putLong("face", v.toLong())
}

class PixelDockApp : Application() {
    val graph by lazy { AppGraph(this) }
}
