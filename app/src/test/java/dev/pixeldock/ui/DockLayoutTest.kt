package dev.pixeldock.ui

import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.junit.Assert.assertEquals
import org.junit.Test

class DockLayoutTest {
    @Test
    fun grid_matches_the_design_system() {
        assertEquals(8.dp, DockLayout.unit)
        assertEquals(16.dp, DockLayout.gap)
        assertEquals(24.dp, DockLayout.margin)
        assertEquals(32.dp, DockLayout.outerRadius)
        assertEquals(16.dp, DockLayout.innerRadius)
    }

    @Test
    fun type_never_goes_below_eighteen() {
        assertEquals(18.sp, DockType.caption)
        assertEquals(22.sp, DockType.body)
        assertEquals(128.sp, DockType.display)
    }
}
