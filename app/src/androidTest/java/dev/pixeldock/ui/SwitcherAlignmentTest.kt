package dev.pixeldock.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * The dock sits on the screen's centre axis. Rendered directly rather than through the activity:
 * at a 1.5 s auto-hide the real dock is gone before a test can measure it.
 */
@RunWith(AndroidJUnit4::class)
class SwitcherAlignmentTest {
    @get:Rule val rule = createComposeRule()

    @Test fun dockIsCentred() {
        rule.setContent {
            DockTheme {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
                    ModeDock(
                        selected = 0,
                        focusProgress = null,
                        accent = { Moods.Midnight.accent },
                        nightPref = "auto",
                        onNight = {},
                        onSelect = {},
                    )
                }
            }
        }
        val root = rule.onRoot().getUnclippedBoundsInRoot()
        val dock = rule.onNodeWithTag("dock", useUnmergedTree = true).getUnclippedBoundsInRoot()
        val rootMid = (root.left + root.right) / 2
        val dockMid = (dock.left + dock.right) / 2
        assertTrue("dock centre ${dockMid} vs screen ${rootMid}", abs((dockMid - rootMid).value) <= 1.5f)
    }
}
