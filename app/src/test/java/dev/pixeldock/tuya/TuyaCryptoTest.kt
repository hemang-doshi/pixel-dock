package dev.pixeldock.tuya

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test

/** Vectors produced by tinytuya 1.21.1 itself (see test resources), with a dummy key. */
class TuyaCryptoTest {
    private val v: Map<String, String> = javaClass.getResource("/tuya_vector.json")!!.readText()
        .let { Regex("\"(\\w+)\":\\s*\"([^\"]*)\"").findAll(it).associate { m -> m.groupValues[1] to m.groupValues[2] } }

    private fun hex(s: String) = s.chunked(2).map { it.toInt(16).toByte() }.toByteArray()
    private val key = v.getValue("key").toByteArray()
    private val iv = v.getValue("iv").toByteArray()

    @Test fun packMatchesTinytuyaByteForByte() {
        val frame = TuyaFrame.pack(key, seq = 1, cmd = Cmd.DP_QUERY_NEW, payload = "{}".toByteArray(), iv = iv)
        assertArrayEquals(hex(v.getValue("queryFrame")), frame)
    }

    @Test fun sessionKeyDerivationMatches() {
        val sk = TuyaCrypto.sessionKey(key, hex(v.getValue("local")), hex(v.getValue("remote")))
        assertArrayEquals(hex(v.getValue("sessionKey")), sk)
    }

    @Test fun decodesDeviceStatusReply() {
        val frame = hex(v.getValue("statusReply"))
        assertEquals(frame.size, TuyaFrame.frameLength(frame))
        val msg = TuyaFrame.unpack(hex(v.getValue("sessionKey")), frame)
        assertEquals(Cmd.STATUS, msg.cmd)
        assertEquals(0, msg.retcode)
        val dps = TuyaLan.parseDps(String(TuyaFrame.stripVersionHeader(msg.payload)))
        assertEquals(true, dps["20"])
        assertEquals(640, dps["22"])
    }

    @Test(expected = TuyaException.KeyRejected::class)
    fun tamperedTagThrows() {
        val frame = TuyaFrame.pack(key, 1, Cmd.DP_QUERY_NEW, "{}".toByteArray(), iv)
        frame[frame.size - 6] = (frame[frame.size - 6].toInt() xor 1).toByte()
        TuyaFrame.unpack(key, frame)
    }

    @Test fun roundTrip() {
        val plain = "hello bulb".toByteArray()
        val frame = TuyaFrame.pack(key, 9, Cmd.CONTROL_NEW, plain)
        assertArrayEquals(plain, TuyaFrame.unpack(key, frame, stripRetcode = false).payload)
    }
}
