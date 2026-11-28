package dev.pixeldock.features.gaming

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GameStatsTest {
    @Test fun decodesEveryField() {
        val s = GameStats.decode("""{"game":"Forza Horizon 3","bundleId":"local.fh3.launcher","fps":59.9,"cpu":31.2,"gpu":44.0,"sessionSeconds":412,"iconPngBase64":"AAA"}""")!!
        assertEquals("Forza Horizon 3", s.game)
        assertEquals(59.9, s.fps!!, 0.001)
        assertEquals(44.0, s.gpu!!, 0.001)
        assertEquals(412L, s.sessionSeconds)
        assertEquals("AAA", s.iconPngBase64)
    }

    @Test fun missingFpsIsNullNotAnError() {
        val s = GameStats.decode("""{"game":"TotK","bundleId":"x","fps":null,"cpu":12,"sessionSeconds":3}""")!!
        assertNull(s.fps)
        assertNull(s.gpu)
    }

    @Test fun malformedOrIdleIsNull() {
        assertNull(GameStats.decode("not json"))
        assertNull(GameStats.decode("""{"game":null}"""))
    }

    @Test fun pausedStateDecodesAndDefaultsToPlaying() {
        assertEquals(true, GameStats.decode("""{"game":"TotK","bundleId":"x","state":"paused","sessionSeconds":90}""")!!.paused)
        assertEquals(false, GameStats.decode("""{"game":"TotK","bundleId":"x","sessionSeconds":90}""")!!.paused)
    }
}
