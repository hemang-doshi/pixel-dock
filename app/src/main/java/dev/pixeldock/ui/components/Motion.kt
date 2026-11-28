package dev.pixeldock.ui.components

import android.view.HapticFeedbackConstants
import android.os.Build
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset

/**
 * Text whose digits roll vertically when they change — the odometer feel used by the clock,
 * the focus timer and the FPS readout. Each digit sits in a fixed-width cell (the widest digit),
 * so proportional faces like Sora don't make the line jitter.
 */
@Composable
fun RollingText(
    text: String,
    style: TextStyle,
    modifier: Modifier = Modifier,
    down: Boolean = false,
) {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val cell = remember(style, density) {
        with(density) { "0123456789".maxOf { measurer.measure(it.toString(), style).size.width }.toDp() }
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        text.forEachIndexed { i, ch ->
            key(i) {
                val digit = ch.isDigit()
                AnimatedContent(
                    targetState = ch,
                    transitionSpec = {
                        val dir = if (down) -1 else 1
                        val spec = spring<IntOffset>(dampingRatio = 0.82f, stiffness = 260f)
                        (slideInVertically(spec) { h -> h * dir } + fadeIn()) togetherWith
                            (slideOutVertically(spec) { h -> -h * dir } + fadeOut()) using SizeTransform(clip = true)
                    },
                    contentAlignment = Alignment.Center,
                    label = "digit",
                ) { c ->
                    Box(if (digit) Modifier.width(cell) else Modifier, contentAlignment = Alignment.Center) {
                        Text(c.toString(), style = style, softWrap = false)
                    }
                }
            }
        }
    }
}

/** Thin wrapper over the platform haptics, which are richer than Compose's two constants. */
class Haptics(private val view: android.view.View) {
    fun tick() = view.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
    fun click() = view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
    fun confirm() = view.performHapticFeedback(
        if (Build.VERSION.SDK_INT >= 30) HapticFeedbackConstants.CONFIRM else HapticFeedbackConstants.LONG_PRESS,
    )
    fun heavy() = view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
}

@Composable
fun rememberHaptics(): Haptics {
    val view = LocalView.current
    return remember(view) { Haptics(view) }
}

/** A soft system chime for focus completion. Silent if the device has none. */
fun playChime(context: android.content.Context) {
    runCatching {
        val uri = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION) ?: return
        android.media.RingtoneManager.getRingtone(context, uri)?.play()
    }
}
