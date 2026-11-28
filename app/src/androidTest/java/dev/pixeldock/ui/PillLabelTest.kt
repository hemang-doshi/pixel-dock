package dev.pixeldock.ui

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.test.ext.junit.runners.AndroidJUnit4
import dev.pixeldock.ui.components.Segmented
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import kotlin.math.abs

/**
 * The White/Colour labels read low when Compose's font padding is left on. Node bounds were already
 * symmetric, so this measures the glyphs themselves: the layout's line height (padding trimmed) and
 * where the cap-height centre sits inside it.
 */
@RunWith(AndroidJUnit4::class)
class PillLabelTest {
    @get:Rule val rule = createComposeRule()

    @Test fun segmentedLabelsAreTightAndOpticallyCentred() {
        rule.setContent { DockTheme { Segmented(listOf("White", "Colour"), 0, {}) } }
        val labels = rule.onAllNodesWithTag("segText", useUnmergedTree = true)
        val pills = rule.onAllNodesWithTag("segOption", useUnmergedTree = true)
        val density = rule.density

        repeat(2) { i ->
            val layouts = mutableListOf<TextLayoutResult>()
            labels[i].performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            val layout = layouts.single()

            // With font padding off the line box is ascent+descent (~1.21 em ≈ 20 dp), not the
            // ~21–22 dp padded box; the glyph centring below is the assertion that matters.
            assertTrue(
                "label $i line height ${layout.size.height}px",
                layout.size.height <= with(density) { 21.dp.toPx() },
            )

            // Cap height is a good proxy for where the glyphs actually sit.
            val cap = with(density) { 17.sp.toPx() } * 0.72f
            val opticalCentre = layout.firstBaseline - cap / 2
            val boxCentre = layout.size.height / 2f
            val off = abs(opticalCentre - boxCentre)
            assertTrue(
                "label $i glyphs are ${with(density) { off.toDp() }} off centre",
                off <= with(density) { 1.5.dp.toPx() },
            )

            // And the text box itself is centred in its pill.
            val text = labels[i].getUnclippedBoundsInRoot()
            val pill = pills[i].getUnclippedBoundsInRoot()
            val boxOff = ((text.top + text.bottom) / 2 - (pill.top + pill.bottom) / 2).value
            assertTrue("label $i box is $boxOff dp off centre", abs(boxOff) <= 1.5f)
        }
    }
}
