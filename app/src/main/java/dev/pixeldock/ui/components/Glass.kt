package dev.pixeldock.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.material3.ripple
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeChild
import dev.pixeldock.ui.Ink
import dev.pixeldock.ui.Styles

/** The page layer that floating glass blurs. Null where no backdrop is available. */
val LocalHaze = staticCompositionLocalOf<HazeState?> { null }

val Pill = RoundedCornerShape(percent = 50)

private val glassEdge = Brush.verticalGradient(
    listOf(Color.White.copy(alpha = 0.26f), Color.White.copy(alpha = 0.06f), Color.White.copy(alpha = 0.10f)),
)

/**
 * Frosted glass. With [blur] the backdrop is really blurred (Haze, API 31+); otherwise it is a
 * translucent fill — used for controls that sit inside the blurred layer itself.
 */
@Composable
fun Modifier.glass(shape: Shape = Pill, blur: Boolean = false, tint: Float = 0.07f): Modifier {
    val haze = LocalHaze.current
    val base = this.clip(shape)
    val filled = if (blur && haze != null) {
        base.hazeChild(
            state = haze,
            style = HazeStyle(
                backgroundColor = Color.Black,
                tint = HazeTint(Color(0xFF16161C).copy(alpha = 0.55f)),
                blurRadius = 28.dp,
                noiseFactor = 0.06f,
            ),
        )
    } else {
        base.background(Color.White.copy(alpha = tint))
    }
    return filled.border(1.dp, glassEdge, shape)
}

/** A press-scale used by every tappable surface: 0.96 with a spring, like a physical key. */
@Composable
fun Modifier.pressScale(source: MutableInteractionSource): Modifier {
    val pressed by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (pressed) 0.95f else 1f, spring(0.6f, 600f), label = "press")
    return this.scale(s)
}

@Composable
fun GlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    shape: Shape = Pill,
    fill: Brush? = null,
    enabled: Boolean = true,
    contentPadding: PaddingValues = PaddingValues(horizontal = 24.dp),
    content: @Composable RowScope.() -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    Row(
        modifier = modifier
            .pressScale(source)
            .height(56.dp)
            .then(if (fill != null) Modifier.clip(shape).background(fill) else Modifier.glass(shape))
            .clickable(source, ripple(color = Color.White), enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(contentPadding),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
        content = content,
    )
}

/** Selectable chip on glass. Selected chips fill with the accent. */
@Composable
fun GlassChip(
    text: String,
    selected: Boolean,
    accent: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    val source = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (selected) accent.copy(alpha = 0.95f) else Color.White.copy(alpha = 0.07f), label = "chip")
    val fg by animateColorAsState(if (selected) Ink.Black else Ink.Text, label = "chipText")
    Box(
        modifier = modifier
            .pressScale(source)
            .height(48.dp)
            .clip(Pill)
            .background(bg)
            .border(1.dp, if (selected) Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent)) else glassEdge, Pill)
            .selectable(selected, enabled = enabled, role = Role.RadioButton, interactionSource = source, indication = ripple(), onClick = onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, style = Styles.pillLabel.copy(color = fg))
    }
}

/** Segmented control with a sliding glass thumb. */
@Composable
fun Segmented(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    androidx.compose.foundation.layout.BoxWithConstraints(modifier.height(48.dp).glass()) {
        val w = maxWidth / options.size
        // A bouncy spring overshoots past the ends, and a negative start padding throws
        // ("Padding must be non-negative"), so keep the thumb inside the track.
        val animated by androidx.compose.animation.core.animateDpAsState(w * selected, spring(0.75f, 420f), label = "seg")
        val track = (w - 8.dp).coerceAtLeast(0.dp)
        val x = animated.coerceIn(0.dp, track)
        Box(
            Modifier
                .padding(4.dp)
                .padding(start = x)
                .size(w - 8.dp, 40.dp)
                .clip(Pill)
                .background(Color.White.copy(alpha = 0.16f)),
        )
        Row(Modifier.matchParentSize(), verticalAlignment = Alignment.CenterVertically) {
            options.forEachIndexed { i, label ->
                Box(
                    Modifier
                        .weight(1f)
                        .clip(Pill)
                        .selectable(i == selected, role = Role.Tab, onClick = { onSelect(i) })
                        .padding(vertical = 4.dp)
                        .testTag("segOption"),
                    contentAlignment = Alignment.Center,
                ) {
                    val c by animateColorAsState(if (i == selected) Ink.Text else Ink.Tertiary, label = "segText")
                    Text(label, style = Styles.pillLabel.copy(color = c), modifier = Modifier.testTag("segText"))
                }
            }
        }
    }
}

