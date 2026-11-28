package dev.pixeldock.features.light

import dev.pixeldock.system.MemoryKeyValue
import dev.pixeldock.tuya.TuyaException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BulbRepositoryTest {
    private class FakeLink(var dps: Map<String, Any?>) : BulbLink {
        var gate: CompletableDeferred<Unit>? = null
        val writes = mutableListOf<Map<String, Any>>()
        override suspend fun status(): Map<String, Any?> { gate?.await(); return dps }
        override suspend fun set(dps: Map<String, Any>): Map<String, Any?> { writes += dps; return dps }
        override fun close() = Unit
    }

    private val kv = MemoryKeyValue().apply { putString(BulbRepository.K_IP, "10.0.0.2") }

    @Test fun optimisticWriteIsImmediate() {
        val repo = BulbRepository(TestScope(), kv, credentials = { null })
        repo.setPower(true)
        assertTrue(repo.state.value.power)
        repo.setColour(200, 800)
        assertEquals(BulbState.MODE_COLOUR, repo.state.value.mode)
        assertEquals(200, repo.state.value.h)
    }

    @Test fun staleStatusReplyIsDropped() = runTest {
        val link = FakeLink(mapOf("20" to false, "22" to 300))
        val repo = BulbRepository(backgroundScope, kv, { "dev" to "key" }, linkFactory = { _, _, _ -> link })
        repo.start()
        runCurrent()
        assertTrue(repo.state.value.online)

        link.gate = CompletableDeferred()
        advanceTimeBy(4_100) // poll starts and blocks on the gate
        repo.setPower(true)  // newer local write while the poll is in flight
        link.gate!!.complete(Unit)
        runCurrent()
        assertTrue("stale 'off' reply must not override the newer write", repo.state.value.power)
        advanceTimeBy(200)
        assertEquals(true, link.writes.last()["20"])
    }

    @Test fun burstOfSliderEventsBecomesOneWrite() = runTest {
        val link = FakeLink(mapOf("20" to true, "21" to "white", "22" to 500))
        val repo = BulbRepository(backgroundScope, kv, { "dev" to "key" }, linkFactory = { _, _, _ -> link })
        repo.start(); runCurrent()
        (1..10).forEach { repo.setLevel(it * 90) }
        advanceTimeBy(300)
        assertEquals(1, link.writes.size)
        assertEquals(900, link.writes.single()["22"])
    }

    @Test fun rejectedKeyFlagsAndGoesOffline() = runTest {
        val repo = BulbRepository(backgroundScope, kv, { "dev" to "key" }, linkFactory = { _, _, _ -> throw TuyaException.KeyRejected() })
        repo.start(); runCurrent()
        assertTrue(repo.state.value.keyLooksWrong)
        assertFalse(repo.state.value.online)
    }

    @Test fun colourHexMatchesDeviceFormat() {
        assertEquals("00c803e801f4", BulbDps.colourHex(200, 1000, 500))
        val s = BulbDps.apply(BulbState(), mapOf("24" to "00c803e801f4", "21" to "colour"))
        assertEquals(200, s.h); assertEquals(1000, s.s); assertEquals(500, s.v)
    }
    @Test fun aFailedSearchNeverClobbersTheSavedAddress() = runTest {
        var searches = 0
        val fresh = MemoryKeyValue()
        val repo = BulbRepository(
            backgroundScope, fresh, { "dev" to "key" },
            linkFactory = { _, _, _ -> FakeLink(mapOf("20" to true)) },
            discover = { _, _ -> searches++; null },
        )
        repo.start()
        advanceTimeBy(12_000)
        runCurrent()
        assertTrue("discovery must be tried while there is no address", searches >= 2)

        // A manual save mid-flight: the restarted cycle must use it, and the next failed
        // search must not write the old in-memory value back over it.
        repo.setAddress("10.0.0.9")
        advanceTimeBy(12_000)
        runCurrent()
        assertEquals("10.0.0.9", fresh.getString(BulbRepository.K_IP))
        assertTrue(repo.state.value.online)
    }

    @Test fun aManualAddressIsUsedRightAway() = runTest {
        var usedIp: String? = null
        val fresh = MemoryKeyValue()
        val repo = BulbRepository(
            backgroundScope, fresh, { "dev" to "key" },
            linkFactory = { _, _, ip -> usedIp = ip; FakeLink(mapOf("20" to true)) },
            discover = { _, _ -> null },
        )
        repo.start()
        advanceTimeBy(12_000)
        runCurrent()
        assertTrue("nothing to dial until the address is known", usedIp == null)
        repo.setAddress("10.0.0.9")
        runCurrent()
        assertEquals("the restarted cycle must dial the new address", "10.0.0.9", usedIp)
        assertTrue(repo.state.value.online)
    }
}
