package dev.pixeldock.features.focus

import dev.pixeldock.system.MemoryKeyValue
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FocusStoreTest {
    private var now = 1_000_000L
    private val kv = MemoryKeyValue()
    private fun store() = FocusStore(kv, clock = { now }, dayOf = { "d${it / 86_400_000L}" })

    @Test fun startWritesDeadlineAndRelaunchKeepsIt() {
        store().start(25)
        val deadline = now + 25 * 60_000L
        assertEquals(deadline, store().state.value.deadlineEpochMs)
        now += 60_000
        assertEquals(24 * 60_000L, store().state.value.remainingMs(now))
    }

    @Test fun resetClears() {
        val s = store()
        s.start(15)
        s.reset()
        assertNull(s.state.value.deadlineEpochMs)
        assertTrue(s.state.value.idle)
    }

    @Test fun pauseAndResumeKeepRemaining() {
        val s = store()
        s.start(25)
        now += 5 * 60_000
        s.pause()
        now += 10 * 60_000 // time passes while paused
        assertEquals(20 * 60_000L, s.state.value.remainingMs(now))
        s.resume()
        assertEquals(now + 20 * 60_000L, s.state.value.deadlineEpochMs)
    }

    @Test fun completionCountsOnce() {
        val s = store()
        s.start(25)
        now += 25 * 60_000
        assertTrue(s.tick())
        assertFalse(s.tick())
        assertEquals(1, s.state.value.todaySessions)
        assertEquals(25, s.state.value.todayMinutes)
    }

    @Test fun deadlinePassedWhileClosedStillCounts() {
        store().start(15)
        now += 60 * 60_000
        val relaunched = store()
        assertTrue(relaunched.tick())
        assertEquals(15, relaunched.state.value.todayMinutes)
    }
}
