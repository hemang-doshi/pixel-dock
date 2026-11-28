package dev.pixeldock.features.light

import dev.pixeldock.system.KeyValue
import dev.pixeldock.tuya.TuyaException
import dev.pixeldock.tuya.TuyaLan
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** What the repository needs from the network; faked in tests. */
interface BulbLink {
    suspend fun status(): Map<String, Any?>
    suspend fun set(dps: Map<String, Any>): Map<String, Any?>
    fun close()
}

/** Pure DP ↔ state mapping, shared by the repository and its tests. */
object BulbDps {
    const val POWER = "20"
    const val MODE = "21"
    const val BRIGHT = "22"
    const val TEMP = "23"
    const val COLOUR = "24"

    fun apply(s: BulbState, dps: Map<String, Any?>): BulbState {
        var out = s
        (dps[POWER] as? Boolean)?.let { out = out.copy(power = it) }
        (dps[MODE] as? String)?.let { if (it == BulbState.MODE_WHITE || it == BulbState.MODE_COLOUR) out = out.copy(mode = it) }
        (dps[BRIGHT] as? Number)?.let { out = out.copy(brightness = it.toInt()) }
        (dps[TEMP] as? Number)?.let { out = out.copy(temp = it.toInt()) }
        (dps[COLOUR] as? String)?.takeIf { it.length == 12 }?.let { hex ->
            runCatching {
                out = out.copy(h = hex.substring(0, 4).toInt(16), s = hex.substring(4, 8).toInt(16), v = hex.substring(8, 12).toInt(16))
            }
        }
        return out
    }

    fun colourHex(h: Int, s: Int, v: Int) = "%04x%04x%04x".format(h.coerceIn(0, 360), s.coerceIn(0, 1000), v.coerceIn(10, 1000))
}

/**
 * Owns the bulb connection. UI calls are optimistic: state changes in the same frame, writes are
 * merged (a slider drag becomes one write per ~120 ms) and replies older than the latest local
 * write are dropped, so the UI never snaps back mid-gesture.
 */
class BulbRepository(
    private val scope: CoroutineScope,
    private val kv: KeyValue,
    private val credentials: () -> Pair<String, String>?,
    private val linkFactory: (suspend (devId: String, key: String, ip: String) -> BulbLink)? = null,
    private val discover: (suspend (devId: String, key: String) -> String?)? = null,
    private val wifi: android.net.wifi.WifiManager? = null,
) : BulbController {

    private val _state = MutableStateFlow(BulbState(ip = kv.getString(K_IP)))
    override val state: StateFlow<BulbState> = _state.asStateFlow()

    private val pending = LinkedHashMap<String, Any>()
    private val wake = Channel<Unit>(Channel.CONFLATED)
    /** Bumped when the address is set by hand: the running cycle is dropped and restarted. */
    private val addressChanged = MutableStateFlow(0L)
    private var writeSeq = 0L
    private var job: Job? = null

    override fun start() {
        if (job?.isActive == true) return
        job = scope.launch {
            // collectLatest: a manual save cancels whatever is running (a long scan) right away.
            addressChanged.collectLatest { cycle() }
        }
    }

    override fun stop() {
        job?.cancel()
        job = null
    }

    /** The escape hatch: the user typed the address because discovery cannot hear this network. */
    fun setAddress(ip: String) {
        kv.putString(K_IP, ip)
        addressChanged.value = System.currentTimeMillis()
    }

    override fun setPower(on: Boolean) = write(mapOf(BulbDps.POWER to on)) { it.copy(power = on) }

    override fun setLevel(level: Int) {
        val l = level.coerceIn(10, 1000)
        val s = _state.value
        if (s.colour) write(mapOf(BulbDps.COLOUR to BulbDps.colourHex(s.h, s.s, l), BulbDps.POWER to true)) { it.copy(v = l, power = true) }
        else write(mapOf(BulbDps.BRIGHT to l, BulbDps.POWER to true)) { it.copy(brightness = l, power = true) }
    }

    override fun setColour(h: Int, s: Int) {
        val v = _state.value.let { if (it.colour) it.v else it.brightness }
        write(mapOf(BulbDps.MODE to BulbState.MODE_COLOUR, BulbDps.COLOUR to BulbDps.colourHex(h, s, v), BulbDps.POWER to true)) {
            it.copy(mode = BulbState.MODE_COLOUR, h = h, s = s, v = v, power = true)
        }
    }

    override fun setTemp(temp: Int) {
        val t = temp.coerceIn(0, 1000)
        write(mapOf(BulbDps.MODE to BulbState.MODE_WHITE, BulbDps.TEMP to t, BulbDps.POWER to true)) {
            it.copy(mode = BulbState.MODE_WHITE, temp = t, power = true)
        }
    }

    private fun write(dps: Map<String, Any>, optimistic: (BulbState) -> BulbState) {
        synchronized(pending) {
            writeSeq++
            pending.putAll(dps)
        }
        _state.update(optimistic)
        wake.trySend(Unit)
    }

    private suspend fun cycle() {
        var failures = 0
        while (scope.isActive) {
            val creds = credentials()
            if (creds == null) { _state.update { it.copy(online = false, searching = false) }; delay(10_000); continue }
            val (devId, key) = creds
            // Read fresh every cycle: the address may have been set by hand mid-flight.
            var ip = kv.getString(K_IP)
            if (ip == null || failures >= 2) {
                _state.update { it.copy(searching = true) }
                // Android drops UDP broadcasts without a multicast lock; the bulb announces by broadcast.
                val lock = wifi?.createMulticastLock("pixeldock-tuya")?.apply {
                    setReferenceCounted(false)
                    runCatching { acquire() }
                }
                try {
                    val found = (discover ?: { d, k -> TuyaLan(d, k).discover() })(devId, key)
                    // Only a real find is persisted; a failed search must never clobber a manual address.
                    if (found != null) {
                        ip = found
                        kv.putString(K_IP, found)
                    }
                } finally {
                    runCatching { lock?.release() }
                }
            }
            if (ip == null) { failures++; delay(5_000); continue }
            try {
                val link = (linkFactory ?: ::tuyaLink)(devId, key, ip)
                try {
                    failures = 0
                    session(link, ip)
                } finally { link.close() }
            } catch (e: TuyaException.KeyRejected) {
                _state.update { it.copy(online = false, searching = false, keyLooksWrong = true) }
                delay(30_000)
            } catch (e: Exception) {
                failures++
                _state.update { it.copy(online = false, searching = failures < 2) }
                delay((1_000L shl failures.coerceAtMost(4)).coerceAtMost(15_000))
            }
        }
    }

    /** Runs until the link fails: flushes writes as they arrive, polls status every 4 s otherwise. */
    private suspend fun session(link: BulbLink, ip: String) {
        refresh(link)
        _state.update { it.copy(online = true, searching = false, keyLooksWrong = false, ip = ip) }
        while (true) {
            val woke = withTimeoutOrNull(4_000) { wake.receive() } != null
            if (woke) delay(120) // merge a burst of slider events into one write
            val (batch, seq) = synchronized(pending) { (LinkedHashMap(pending) to writeSeq).also { pending.clear() } }
            if (batch.isNotEmpty()) {
                val reply = link.set(batch)
                if (synchronized(pending) { writeSeq == seq }) _state.update { BulbDps.apply(it, reply) }
            } else {
                refresh(link)
            }
        }
    }

    private suspend fun refresh(link: BulbLink) {
        val seq = synchronized(pending) { writeSeq }
        val dps = link.status()
        if (synchronized(pending) { writeSeq == seq && pending.isEmpty() }) _state.update { BulbDps.apply(it, dps) }
    }

    private suspend fun tuyaLink(devId: String, key: String, ip: String): BulbLink {
        val session = TuyaLan(devId, key).connect(ip)
        return object : BulbLink {
            override suspend fun status() = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { session.status() }
            override suspend fun set(dps: Map<String, Any>) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { session.set(dps) }
            override fun close() = session.close()
        }
    }

    companion object {
        const val K_IP = "bulb_ip"
        const val K_DEV = "bulb_dev_id"
        const val K_KEY = "bulb_local_key"
    }
}
