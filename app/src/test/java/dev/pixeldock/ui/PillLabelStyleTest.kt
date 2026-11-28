package dev.pixeldock.ui

import androidx.compose.ui.unit.isUnspecified
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The pill labels sit off-centre when Compose's font padding is left on, and *also* when the line
 * height is trimmed below the em box — that pulled the glyphs ~9 dp high on the Pixel 2. These
 * assertions pin the style that measured correct on the panel.
 */
class PillLabelStyleTest {
    @Test fun pillLabelHasNoTrimmedLineHeight() {
        val s = Styles.pillLabel
        assertTrue("an explicit line height reintroduces the high-glyph bug", s.lineHeight.isUnspecified)
    }

    @Test fun pillLabelIsTheUILabelWeight() {
        val s = Styles.pillLabel
        assertEquals("SemiBold reads as a button label", 600, s.fontWeight?.weight)
        assertEquals(17f, s.fontSize.value, 0.01f)
    }
}
