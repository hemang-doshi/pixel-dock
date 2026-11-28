package dev.pixeldock.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandHorizontally
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bedtime
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.SportsEsports
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.pixeldock.system.Battery
import dev.pixeldock.system.rememberNow
import dev.pixeldock.ui.components.BatteryRing
import dev.pixeldock.ui.components.Pill
import dev.pixeldock.ui.components.ProgressRing
import dev.pixeldock.ui.components.glass
import dev.pixeldock.ui.components.pressScale
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

val Mode.icon: ImageVector
    get() = when (this) {
        Mode.AMBIENT -> Icons.Rounded.Schedule
        Mode.FOCUS -> Icons.Rounded.Timer
        Mode.GAMING -> Icons.Rounded.SportsEsports
        Mode.SPOTIFY -> Icons.Rounded.GraphicEq
        Mode.LIGHT -> Icons.Rounded.Lightbulb
    }

/**
 * Floating glass dock. The selected item grows into icon + label (dock-style); a running focus
 * timer draws a tiny ring around its icon so it is visible from every page.
 */
@Composable
fun ModeDock(
    selected: Int,
    focusProgress: (() -> Float)?,
    accent: () -> Color,
    nightPref: String,
    onNight: () -> Unit,
    onSelect: (Int) -> Unit,
) {
    Row(
        Modifier
            .testTag("dock")
            .glass(Pill, blur = true)
            .height(60.dp)
            .padding(6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Mode.entries.forEachIndexed { i, m ->
            DockItem(m, i == selected, accent, if (m == Mode.FOCUS) focusProgress else null) { onSelect(i) }
        }
        Box(Modifier.padding(horizontal = 6.dp).size(1.dp, 26.dp).background(Ink.Hairline))
        val source = remember { MutableInteractionSource() }
        Box(
            Modifier
                .pressScale(source)
                .size(48.dp)
                .clip(Pill)
                .clickable(source, ripple(), role = Role.Switch, onClick = onNight)
                .semantics { contentDescription = "Night mode: $nightPref" },
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                when (nightPref) { "on" -> Icons.Rounded.Bedtime; "off" -> Icons.Rounded.LightMode; else -> Icons.Rounded.BrightnessAuto },
                contentDescription = null,
                tint = if (nightPref == "on") Color(0xFFFF8A80) else Ink.Secondary,
                modifier = Modifier.size(22.dp),
            )
        }
    }
}

@Composable
private fun DockItem(mode: Mode, selected: Boolean, accent: () -> Color, progress: (() -> Float)?, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (selected) Color.White.copy(alpha = 0.14f) else Color.Transparent, label = "dockBg")
    val fg by animateColorAsState(if (selected) Ink.Text else Ink.Tertiary, label = "dockFg")
    Row(
        Modifier
            .pressScale(source)
            .height(48.dp)
            .clip(Pill)
            .background(bg)
            .clickable(source, ripple(), role = Role.Tab, onClick = onClick)
            .padding(horizontal = 13.dp)
            .semantics { contentDescription = mode.label },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(26.dp), contentAlignment = Alignment.Center) {
            if (progress != null) {
                ProgressRing(progress, listOf(Moods.Ember.accent, Moods.Ember.a), Modifier.size(30.dp), stroke = 2.dp, glow = false, head = false, track = Color.Transparent)
            }
            Icon(mode.icon, contentDescription = null, tint = fg, modifier = Modifier.size(if (progress != null) 16.dp else 22.dp))
        }
        AnimatedVisibility(
            visible = selected,
            enter = expandHorizontally(spring(0.8f, 420f)) + fadeIn(),
            exit = shrinkHorizontally(spring(0.9f, 520f)) + fadeOut(),
        ) {
            Row {
                Spacer(Modifier.width(8.dp))
                Text(mode.label, style = Styles.pillLabel)
            }
        }
    }
}

/** Top-right: small time and battery, shown with the dock on non-clock pages. */
@Composable
fun StatusCluster(battery: Battery?) {
    val now by rememberNow(15_000)
    Row(
        Modifier.glass(Pill, blur = true).height(40.dp).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(SimpleDateFormat("H:mm", Locale.getDefault()).format(Date(now)), style = Styles.label.copy(fontFamily = Inter))
        if (battery != null) {
            Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
                BatteryRing(battery.percent, battery.charging, Modifier.size(28.dp))
                Text(
                    if (battery.charging) "⚡" else "${battery.percent}",
                    style = Styles.eyebrow.copy(letterSpacing = 0.sp, color = Ink.Text, fontSize = 10.sp),
                )
            }
        }
    }
}
