package dev.pixeldock.tuya

import java.nio.ByteBuffer
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

sealed class TuyaException(msg: String, cause: Throwable? = null) : Exception(msg, cause) {
    class KeyRejected(msg: String = "local key rejected") : TuyaException(msg)
    class Unreachable(msg: String, cause: Throwable? = null) : TuyaException(msg, cause)
    class Protocol(msg: String) : TuyaException(msg)
}

object Cmd {
    const val SESS_KEY_NEG_START = 3
    const val SESS_KEY_NEG_RESP = 4
    const val SESS_KEY_NEG_FINISH = 5
    const val CONTROL = 7
    const val STATUS = 8
    const val HEART_BEAT = 9
    const val CONTROL_NEW = 0x0d
    const val DP_QUERY_NEW = 0x10

    /** Commands sent without the "3.5" + 12 NUL version header. */
    val NO_VERSION_HEADER = setOf(0x0a, DP_QUERY_NEW, 0x12, HEART_BEAT, SESS_KEY_NEG_START, SESS_KEY_NEG_RESP, SESS_KEY_NEG_FINISH, 0x40)
}

class TuyaMessage(val seq: Int, val cmd: Int, val payload: ByteArray, val retcode: Int? = null)

/** AES-GCM primitives for protocol 3.5. Port of tinytuya `crypto_helper.AESCipher` (BSD-3). */
object TuyaCrypto {
    private val random = SecureRandom()

    fun nonce(n: Int): ByteArray = ByteArray(n).also { random.nextBytes(it) }

    /** Returns `iv ‖ ciphertext ‖ tag`. */
    fun encrypt(key: ByteArray, iv: ByteArray, plain: ByteArray, aad: ByteArray?): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        if (aad != null) c.updateAAD(aad)
        return iv + c.doFinal(plain)
    }

    /** [cipherAndTag] is `ciphertext ‖ tag`. Throws [TuyaException.KeyRejected] on a bad tag. */
    fun decrypt(key: ByteArray, iv: ByteArray, cipherAndTag: ByteArray, aad: ByteArray?): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        if (aad != null) c.updateAAD(aad)
        return try { c.doFinal(cipherAndTag) } catch (e: AEADBadTagException) { throw TuyaException.KeyRejected("GCM tag mismatch") }
    }

    fun hmac(key: ByteArray, data: ByteArray): ByteArray =
        Mac.getInstance("HmacSHA256").run { init(SecretKeySpec(key, "HmacSHA256")); doFinal(data) }

    /** 3.5 session key: AES-GCM(realKey, local XOR remote, iv = local[:12]) bytes 12..28 of `iv‖ct‖tag`. */
    fun sessionKey(realKey: ByteArray, local: ByteArray, remote: ByteArray): ByteArray {
        val xor = ByteArray(16) { (local[it].toInt() xor remote[it].toInt()).toByte() }
        return encrypt(realKey, local.copyOfRange(0, 12), xor, null).copyOfRange(12, 28)
    }
}

/**
 * 0x6699 framing: `prefix(4) ‖ 0x0000(2) ‖ seq(4) ‖ cmd(4) ‖ len(4) ‖ iv(12) ‖ ct ‖ tag(16) ‖ 0x9966(4)`.
 * The AAD is header bytes 4..18. There is no CRC trailer. Port of tinytuya `message_helper` (BSD-3).
 */
object TuyaFrame {
    const val PREFIX = 0x00006699
    const val SUFFIX = 0x00009966
    const val HEADER = 18

    fun pack(key: ByteArray, seq: Int, cmd: Int, payload: ByteArray, iv: ByteArray = TuyaCrypto.nonce(12)): ByteArray {
        val length = 12 + payload.size + 16
        val header = ByteBuffer.allocate(HEADER).putInt(PREFIX).putShort(0).putInt(seq).putInt(cmd).putInt(length).array()
        val body = TuyaCrypto.encrypt(key, iv, payload, header.copyOfRange(4, HEADER))
        return header + body + ByteBuffer.allocate(4).putInt(SUFFIX).array()
    }

    /** Total frame size from a header, or null if [buf] doesn't start with a valid one yet. */
    fun frameLength(buf: ByteArray, from: Int = 0): Int? {
        if (buf.size - from < HEADER) return null
        val bb = ByteBuffer.wrap(buf, from, HEADER)
        if (bb.int != PREFIX) throw TuyaException.Protocol("bad prefix")
        bb.short; bb.int; bb.int
        val len = bb.int
        if (len !in 28..65_536) throw TuyaException.Protocol("bad length $len")
        return HEADER + len + 4
    }

    /**
     * Decode one frame. [stripRetcode]: device→client replies carry a 4-byte return code ahead of
     * the payload; `null` means "strip only if it looks like one" (UDP broadcasts).
     */
    fun unpack(key: ByteArray, frame: ByteArray, stripRetcode: Boolean? = true): TuyaMessage {
        val bb = ByteBuffer.wrap(frame)
        if (bb.int != PREFIX) throw TuyaException.Protocol("bad prefix")
        bb.short
        val seq = bb.int
        val cmd = bb.int
        val len = bb.int
        if (frame.size < HEADER + len + 4) throw TuyaException.Protocol("short frame")
        val iv = frame.copyOfRange(HEADER, HEADER + 12)
        val ct = frame.copyOfRange(HEADER + 12, HEADER + len)
        var plain = TuyaCrypto.decrypt(key, iv, ct, frame.copyOfRange(4, HEADER))
        var retcode: Int? = null
        val strip = when (stripRetcode) {
            true -> plain.size >= 4
            false -> false
            null -> plain.size > 4 && plain[0] != '{'.code.toByte() && plain[4] == '{'.code.toByte()
        }
        if (strip) {
            retcode = ByteBuffer.wrap(plain, 0, 4).int
            plain = plain.copyOfRange(4, plain.size)
        }
        return TuyaMessage(seq, cmd, plain, retcode)
    }

    private val V35 = "3.5".toByteArray()

    fun withVersionHeader(cmd: Int, payload: ByteArray): ByteArray =
        if (cmd in Cmd.NO_VERSION_HEADER) payload else V35 + ByteArray(12) + payload

    fun stripVersionHeader(payload: ByteArray): ByteArray =
        if (payload.size >= 15 && payload.copyOfRange(0, 3).contentEquals(V35)) payload.copyOfRange(15, payload.size) else payload
}
