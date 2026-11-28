package dev.pixeldock.tuya

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import java.util.concurrent.atomic.AtomicReference
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.DatagramPacket
import java.net.InetAddress
import java.net.DatagramSocket
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket
import java.net.SocketTimeoutException
import java.security.MessageDigest

/**
 * Tuya protocol 3.5 over the LAN (TCP 6668), no cloud. A port of the parts of tinytuya
 * (`core/XenonDevice.py`, BSD-3) that a bulb needs: session-key negotiation, DP query, DP set.
 *
 * One [Session] is one TCP connection with a negotiated key. It is not thread-safe; the bulb
 * repository serialises access.
 */
private val privateVpnRanges = setOf("100.")

class TuyaLan(val devId: String, localKey: String) {
    private val realKey = localKey.toByteArray(Charsets.ISO_8859_1)

    inner class Session internal constructor(private val socket: Socket) : AutoCloseable {
        private val input: InputStream = socket.getInputStream()
        private val output: OutputStream = socket.getOutputStream()
        private var key = realKey
        private var seq = 1
        private val buf = ByteArrayOutputStream()

        internal fun negotiate() {
            val local = TuyaCrypto.nonce(16)
            send(Cmd.SESS_KEY_NEG_START, local)
            val resp = receive { it.cmd == Cmd.SESS_KEY_NEG_RESP }
            if (resp.payload.size < 48) throw TuyaException.Protocol("short negotiation reply")
            val remote = resp.payload.copyOfRange(0, 16)
            val check = TuyaCrypto.hmac(realKey, local)
            if (!check.contentEquals(resp.payload.copyOfRange(16, 48))) throw TuyaException.KeyRejected("negotiation HMAC mismatch")
            send(Cmd.SESS_KEY_NEG_FINISH, TuyaCrypto.hmac(realKey, remote))
            key = TuyaCrypto.sessionKey(realKey, local, remote)
        }

        fun status(): Map<String, Any?> {
            send(Cmd.DP_QUERY_NEW, "{}".toByteArray())
            val msg = receive { it.cmd == Cmd.DP_QUERY_NEW || it.cmd == Cmd.STATUS }
            return parseDps(String(TuyaFrame.stripVersionHeader(msg.payload)))
        }

        /** Sets DPs; returns whatever state the device pushes back (may be partial or empty). */
        fun set(dps: Map<String, Any>): Map<String, Any?> {
            val body = JSONObject()
                .put("protocol", 5)
                .put("t", System.currentTimeMillis() / 1000)
                .put("data", JSONObject().put("dps", JSONObject(dps)))
            send(Cmd.CONTROL_NEW, body.toString().toByteArray())
            val out = HashMap<String, Any?>()
            // ACK (cmd 13), usually followed by a STATUS push carrying the new values.
            runCatching { receive(timeoutMs = 1500) { it.cmd == Cmd.CONTROL_NEW } }
            runCatching {
                val push = receive(timeoutMs = 600) { it.cmd == Cmd.STATUS }
                out.putAll(parseDps(String(TuyaFrame.stripVersionHeader(push.payload))))
            }
            return out
        }

        private fun send(cmd: Int, payload: ByteArray) {
            output.write(TuyaFrame.pack(key, seq++, cmd, TuyaFrame.withVersionHeader(cmd, payload)))
            output.flush()
        }

        private fun receive(timeoutMs: Int = 5000, accept: (TuyaMessage) -> Boolean): TuyaMessage {
            socket.soTimeout = timeoutMs
            val deadline = System.currentTimeMillis() + timeoutMs
            val chunk = ByteArray(4096)
            while (true) {
                val bytes = buf.toByteArray()
                val len = TuyaFrame.frameLength(bytes)
                if (len != null && bytes.size >= len) {
                    buf.reset(); buf.write(bytes, len, bytes.size - len)
                    val msg = TuyaFrame.unpack(key, bytes.copyOfRange(0, len))
                    if (accept(msg)) return msg else continue
                }
                if (System.currentTimeMillis() > deadline) throw TuyaException.Unreachable("timeout")
                val n = try { input.read(chunk) } catch (e: SocketTimeoutException) { throw TuyaException.Unreachable("timeout", e) }
                if (n < 0) throw TuyaException.Unreachable("connection closed")
                buf.write(chunk, 0, n)
            }
        }

        override fun close() = runCatching { socket.close() }.let { }
    }

    suspend fun connect(ip: String, timeoutMs: Int = 4000): Session = withContext(Dispatchers.IO) {
        val socket = Socket()
        try {
            socket.tcpNoDelay = true
            socket.connect(InetSocketAddress(ip, 6668), timeoutMs)
        } catch (e: Exception) {
            runCatching { socket.close() }
            throw TuyaException.Unreachable("connect $ip failed", e)
        }
        val s = Session(socket)
        try { s.negotiate() } catch (e: Exception) { s.close(); throw e }
        s
    }

    /**
     * Finds the bulb. Announcements alone are not enough on networks that filter broadcast between
     * APs (seen on some mesh Wi-Fi networks), so this also **asks**: a small probe is broadcast
     * every 2 s and devices answer unicast. Responses may be plain JSON or 6699-framed.
     */
    suspend fun discover(timeoutMs: Int = 12_000): String? = withContext(Dispatchers.IO) {
        val udpKey = MessageDigest.getInstance("MD5").digest("yGAdlopoPVldABfn".toByteArray())
        val sockets = listOf(6667, 6666).mapNotNull { port ->
            runCatching { DatagramSocket(null).apply { reuseAddress = true; broadcast = true; bind(InetSocketAddress(port)); soTimeout = 400 } }.getOrNull()
        }
        try {
            val end = System.currentTimeMillis() + timeoutMs
            val pkt = DatagramPacket(ByteArray(2048), 2048)
            val probe = probePayload(devId).toByteArray()
            val targets = broadcastTargets(subnetBroadcast())
            val local = localAddresses()
            var nextProbe = 0L
            while (System.currentTimeMillis() < end) {
                if (System.currentTimeMillis() >= nextProbe) {
                    nextProbe = System.currentTimeMillis() + 2_000
                    sockets.firstOrNull()?.let { socket ->
                        for (target in targets) {
                            runCatching {
                                socket.send(DatagramPacket(probe, probe.size, InetAddress.getByName(target), 6667))
                            }
                        }
                    }
                }
                for (s in sockets) {
                    try { s.receive(pkt) } catch (_: SocketTimeoutException) { continue }
                    // Our own probe loops back on broadcast; never treat it as the device.
                    if (pkt.address.hostAddress in local) continue
                    val data = pkt.data.copyOf(pkt.length)
                    val text = String(data).trimEnd('\u0000')
                    val json = if (text.startsWith("{")) {
                        text
                    } else {
                        runCatching {
                            String(TuyaFrame.unpack(udpKey, data, stripRetcode = null).payload).trimEnd('\u0000')
                        }.getOrNull()
                    } ?: continue
                    val o = runCatching { JSONObject(json) }.getOrNull() ?: continue
                    if (o.optString("gwId") == devId || o.optString("id") == devId) {
                        return@withContext o.optString("ip").ifBlank { pkt.address.hostAddress }
                    }
                }
            }
            null
        } finally {
            sockets.forEach { it.close() }
        }
        scanLan()
    }

    /**
     * The Wi-Fi interface's IPv4 address. Must not be Tailscale's (100.x) — the VPN is up on this
     * phone, and scanning its subnet finds nothing while taking the whole budget.
     */
    private fun lanAddress(): java.net.InterfaceAddress? = runCatching {
        val all = NetworkInterface.getNetworkInterfaces().toList()
        val wifi = all.filter { it.name.startsWith("wlan") || it.name.startsWith("eth") }
        val candidates = wifi + all
        candidates.flatMap { it.interfaceAddresses }.firstOrNull {
            val host = it.address
            host is Inet4Address && !host.isLoopbackAddress && host.hostAddress?.let { ip -> ip !in privateVpnRanges } == true
        }
    }.getOrNull()

    /** The LAN's own broadcast address. */
    private fun subnetBroadcast(): String? = lanAddress()?.broadcast
        ?.takeIf { it is Inet4Address }
        ?.hostAddress

    /** This phone's own addresses, so a broadcast probe reflected back is not mistaken for a reply. */
    private fun localAddresses(): Set<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .flatMap { it.inetAddresses.toList() }
            .filter { it is Inet4Address }
            .mapNotNull { it.hostAddress }
            .toSet()
    }.getOrDefault(emptySet())

    /**
     * Last resort when nothing is broadcast: ask every host on the subnet, over TCP. Unicast gets
     * through networks that drop the bulb's discovery broadcast (seen here). The phone's own /24
     * goes first, then the rest, and the first host whose 3.5 handshake authenticates wins.
     */
    suspend fun scanLan(budgetMs: Long = 120_000): String? = withContext(Dispatchers.IO) {
        val local = lanAddress() ?: return@withContext null
        val localIp = local.address.hostAddress ?: return@withContext null
        val prefix = local.networkPrefixLength.toInt().coerceIn(16, 30)
        val hosts = subnetHosts(localIp, prefix).toList()
        // Own /24 first: a bulb is usually on the same AP as the phone.
        val near = hosts.filter { it.substringBeforeLast('.') == localIp.substringBeforeLast('.') }
        val far = hosts - near.toSet()
        val deadline = System.currentTimeMillis() + budgetMs
        val sem = Semaphore(224)
        val found = AtomicReference<String?>(null)
        coroutineScope {
            for (host in near + far) {
                if (found.get() != null || System.currentTimeMillis() > deadline) break
                launch {
                    sem.withPermit {
                        if (found.get() == null && portOpen(host)) found.compareAndSet(null, host)
                    }
                }
            }
        }
        android.util.Log.d("pixeldock", "scan $localIp/$prefix -> ${found.get()}")
        val candidate = found.get() ?: return@withContext null
        // The port being open is not proof; the session handshake is.
        runCatching { connect(candidate).close() }.fold(onSuccess = { candidate }, onFailure = { null })
    }

    private suspend fun portOpen(ip: String, timeoutMs: Int = 2_500): Boolean = withContext(Dispatchers.IO) {
        runCatching { Socket().use { it.connect(InetSocketAddress(ip, 6668), timeoutMs) } }.isSuccess
    }

    companion object {
        /** Unframed Tuya discovery probe; older and 3.5 devices answer it. */
        fun probePayload(devId: String, now: Long = System.currentTimeMillis() / 1000): String =
            """{"gwId":"$devId","devId":"$devId","uid":"$devId","t":"$now"}"""

        /** Where a probe goes: the subnet broadcast first, then the limited broadcast. */
        fun broadcastTargets(subnet: String?): List<String> =
            (listOfNotNull(subnet) + "255.255.255.255").distinct()

        /** Every usable host address in the subnet that contains [ip]. */
        fun subnetHosts(ip: String, prefix: Int): Sequence<String> {
            val base = ip.split('.').take(4).fold(0L) { acc, part -> (acc shl 8) or part.toLong() }
            val mask = if (prefix <= 0) 0L else (0xFFFFFFFFL shl (32 - prefix)) and 0xFFFFFFFFL
            val network = base and mask
            val size = 1L shl (32 - prefix)
            return (1L until size - 1).asSequence().map { longToIp(network + it) }
        }

        internal fun longToIp(value: Long): String =
            "${(value shr 24) and 255}.${(value shr 16) and 255}.${(value shr 8) and 255}.${value and 255}"
        /** Extracts `dps` from `{"dps":{...}}` or `{"data":{"dps":{...}}}`. */
        fun parseDps(json: String): Map<String, Any?> {
            val trimmed = json.trim().trimEnd('\u0000')
            if (trimmed.isEmpty() || !trimmed.startsWith("{")) return emptyMap()
            val o = JSONObject(trimmed)
            val dps = o.optJSONObject("dps") ?: o.optJSONObject("data")?.optJSONObject("dps") ?: return emptyMap()
            return dps.keys().asSequence().associateWith { dps.get(it) }
        }
    }
}
