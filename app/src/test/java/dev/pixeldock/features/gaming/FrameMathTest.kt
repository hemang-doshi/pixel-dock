package dev.pixeldock.features.gaming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameMathTest {
    @Test fun steady60() {
        val s = FrameMath.stats(List(600) { 16.667f })!!
        assertEquals(60f, s.avgFps, 0.1f)
        assertEquals(60f, s.low1, 0.1f)
        assertEquals(0, s.stutters)
    }

    @Test fun hitchesDragTheLowsNotTheAverage() {
        val times = List(990) { 16.667f } + List(10) { 50f } // 1% of frames at 50 ms
        val s = FrameMath.stats(times)!!
        assertTrue("avg ${s.avgFps}", s.avgFps > 55f)
        assertEquals(20f, s.low01, 0.5f)
        assertEquals(10, s.stutters)
    }

    @Test fun tooFewFramesIsNull() = assertNull(FrameMath.stats(listOf(16f, 17f)))

    @Test fun decodesFrameArrays() {
        val g = GameStats.decode("""{"game":"T","bundleId":"x","fps":60,"frameTimes":[16.7,16.6,33.4],"gpuTimes":[9.1,9.0,20.2],"gpuMemMB":812,"memMB":2310,"thermal":"fair"}""")!!
        assertEquals(listOf(16.7f, 16.6f, 33.4f), g.frameTimes)
        assertEquals(3, g.gpuTimes.size)
        assertEquals("fair", g.thermal)
        assertEquals(812.0, g.gpuMemMB!!, 0.01)
    }
}
