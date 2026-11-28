package dev.pixeldock.features.light

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.unit.sp
import dev.pixeldock.ui.Ink
import dev.pixeldock.ui.Mono
import dev.pixeldock.ui.PageEnv
import dev.pixeldock.ui.Sora
import dev.pixeldock.ui.Styles
import dev.pixeldock.ui.components.Pill
import dev.pixeldock.ui.components.Segmented
import dev.pixeldock.ui.components.glass
import dev.pixeldock.ui.components.glowDot
import dev.pixeldock.ui.components.pressScale
import dev.pixeldock.ui.components.rememberHaptics
import dev.pixeldock.ui.hsv
import dev.pixeldock.ui.whiteFor
import kotlinx.coroutines.launch
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class Scene(val name: String, val h: Int, val s: Int)

private val scenes = listOf(
    Scene("Sunset", 18, 920), Scene("Amber", 36, 1000), Scene("Rose", 335, 650),
    Scene("Lavender", 268, 520), Scene("Ocean", 200, 860), Scene("Forest", 138, 720),
)

private data class WhitePreset(val name: String, val temp: Int)

private val whites = listOf(WhitePreset("Candle", 0), WhitePreset("Warm", 260), WhitePreset("Soft", 560), WhitePreset("Day", 1000))

@Composable
fun LightPage(bulb: BulbController, s: BulbState, env: PageEnv, onSetAddress: (String) -> Unit = {}) {
    val haptics = rememberHaptics()
    val usable = s.online
    val dim by animateFloatAsState(if (usable) 1f else 0.45f, tween(500), label = "dim")
    var tab by remember(s.colour) { mutableIntStateOf(if (s.colour) 1 else 0) }
    var editing by remember { mutableStateOf(false) }

    val orb: @Composable () -> Unit = {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Orb(s, onToggle = { haptics.confirm(); bulb.setPower(!s.power) }, enabled = usable)
            Spacer(Modifier.height(10.dp))
            AnimatedContent(
                statusLine(s),
                transitionSpec = { (fadeIn() + slideInVertically { it / 2 }) togetherWith (fadeOut() + slideOutVertically { -it / 2 }) },
                label = "status",
            ) { Text(it, style = Styles.caption.copy(color = if (s.keyLooksWrong) Color(0xFFFF8A80) else Ink.Secondary)) }
            // Discovery is a broadcast; some networks filter it, so the address can be given once.
            if (!s.online && !s.keyLooksWrong) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "Set address",
                    style = Styles.caption.copy(fontSize = 14.sp, color = Ink.Tertiary),
                    modifier = Modifier
                        .clip(Pill)
                        .clickable { haptics.click(); editing = true }
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
        }
    }
    val slider: @Composable () -> Unit = {
        CapsuleSlider(
            value = s.level,
            color = s.displayColor,
            enabled = usable,
            onChange = { bulb.setLevel((it * 1000).roundToInt()) },
            onTick = { haptics.tick() },
        )
    }
    val panel: @Composable () -> Unit = {
        Column(Modifier.width(300.dp).alpha(dim)) {
            Segmented(listOf("White", "Colour"), tab, { haptics.click(); tab = it }, Modifier.fillMaxWidth())
            Spacer(Modifier.height(18.dp))
            AnimatedContent(tab, transitionSpec = { fadeIn(tween(250)) togetherWith fadeOut(tween(150)) }, label = "tab") { t ->
                if (t == 0) WhiteControls(s, usable, onTemp = { bulb.setTemp(it) }, onTick = { haptics.tick() })
                else ColourControls(s, usable, onColour = { h, sat -> bulb.setColour(h, sat) }, onTick = { haptics.tick() })
            }
        }
    }

    if (env.landscape) {
        Row(
            Modifier.fillMaxSize().padding(start = 32.dp, end = 32.dp, top = 20.dp, bottom = 72.dp), // dock lane stays clear
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Box(Modifier.weight(1f), contentAlignment = Alignment.Center) { orb() }
            Box(Modifier.alpha(dim)) { slider() }
            Spacer(Modifier.width(28.dp))
            panel()
        }
    } else {
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(28.dp, Alignment.CenterVertically),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(28.dp)) { orb(); Box(Modifier.alpha(dim)) { slider() } }
            panel()
        }
    }

    if (editing) {
        AddressDialog(onDismiss = { editing = false }, onSave = { onSetAddress(it); editing = false })
    }
}

/**
 * The escape hatch for networks that filter the bulb's discovery broadcast: type the address once.
 * Only offered while offline, so it never competes with the normal controls.
 */
@Composable
private fun AddressDialog(onDismiss: () -> Unit, onSave: (String) -> Unit) {
    // The stored address is the one that failed; start clean rather than showing it back.
    var value by remember { mutableStateOf("") }
    val valid = Regex("""^\d{1,3}(\.\d{1,3}){3}$""").matches(value.trim())
    Dialog(onDismissRequest = onDismiss) {
        Column(
            Modifier.glass(RoundedCornerShape(28.dp), blur = true).width(380.dp).padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Bulb address", style = Styles.title.copy(fontSize = 22.sp))
            Text(
                "Your network hides the bulb's broadcast, so give its IP once. It is in the router's device list.",
                style = Styles.caption.copy(fontSize = 14.sp, color = Ink.Secondary),
            )
            BasicTextField(
                value = value,
                onValueChange = { v -> value = v.filter { it.isDigit() || it == '.' }.take(15) },
                singleLine = true,
                textStyle = TextStyle(fontFamily = Mono, fontWeight = FontWeight.Medium, fontSize = 20.sp, color = Ink.Text),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                cursorBrush = SolidColor(Ink.Text),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(Ink.FillStrong)
                    .padding(horizontal = 14.dp, vertical = 12.dp),
            )
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Text(
                    "Cancel",
                    style = Styles.pillLabel.copy(color = Ink.Tertiary),
                    modifier = Modifier.clip(Pill).clickable(onClick = onDismiss).padding(12.dp),
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    "Save",
                    style = Styles.pillLabel.copy(color = if (valid) Ink.Text else Ink.Faint),
                    modifier = Modifier.clip(Pill).clickable(enabled = valid) { onSave(value.trim()) }.padding(12.dp),
                )
            }
        }
    }
}

private fun statusLine(s: BulbState) = when {
    s.keyLooksWrong -> "Key looks wrong — update local.properties"
    !s.online && s.searching -> "Looking for the bulb…"
    !s.online -> "Bulb unreachable · retrying"
    !s.power -> "Off · tap to switch on"
    else -> "${(s.level * 100).roundToInt()}% · ${if (s.colour) "Colour" else "White"}"
}

// ---------------------------------------------------------------------------- orb

@Composable
private fun Orb(s: BulbState, onToggle: () -> Unit, enabled: Boolean) {
    val lit = s.online && s.power
    val color by animateColorAsState(if (s.online) s.displayColor else Color(0xFF5A5F6E), tween(600), label = "orb")
    val glow by animateFloatAsState(if (lit) 0.35f + 0.65f * s.level else 0f, spring(0.9f, 90f), label = "glow")
    val breathe = rememberInfiniteTransition(label = "orbBreathe")
    val pulse by breathe.animateFloat(0.96f, 1.04f, infiniteRepeatable(tween(3200), RepeatMode.Reverse), label = "orbPulse")
    val searchPulse by breathe.animateFloat(0.2f, 0.6f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "search")
    val bounce = remember { Animatable(1f) }
    val scope = rememberCoroutineScope()
    val source = remember { MutableInteractionSource() }

    Box(
        Modifier
            .size(220.dp)
            .scale(bounce.value)
            .pressScale(source)
            .clip(CircleShape)
            .clickable(source, null, enabled = enabled, role = Role.Switch) {
                scope.launch { bounce.snapTo(0.9f); bounce.animateTo(1f, spring(0.4f, 300f)) }
                onToggle()
            }
            .semantics { contentDescription = "Lamp"; stateDescription = if (s.power) "On" else "Off" },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val r = size.minDimension / 2
            val c = center
            if (glow > 0.01f) {
                val halo = r * (0.92f + 0.08f * pulse)
                drawCircle(
                    Brush.radialGradient(
                        0f to color.copy(alpha = 0.55f * glow), 0.55f to color.copy(alpha = 0.18f * glow), 1f to Color.Transparent,
                        center = c, radius = halo,
                    ),
                    halo, c,
                )
            }
            val body = r * 0.44f
            val highlight = Offset(c.x - body * 0.35f, c.y - body * 0.45f)
            if (lit) {
                drawCircle(
                    Brush.radialGradient(
                        0f to Color.White, 0.35f to lerp(Color.White, color, 0.55f), 1f to lerp(color, Color.Black, 0.25f),
                        center = highlight, radius = body * 1.6f,
                    ),
                    body, c,
                )
            } else {
                drawCircle(
                    Brush.radialGradient(listOf(Color.White.copy(alpha = 0.14f), Color.White.copy(alpha = 0.03f)), highlight, body * 1.6f),
                    body, c,
                )
                drawCircle(Color.White.copy(alpha = if (s.online) 0.18f else searchPulse * 0.5f), body, c, style = Stroke(1.5.dp.toPx()))
            }
        }
        if (!lit) {
            Icon(Icons.Rounded.PowerSettingsNew, null, tint = Ink.Secondary, modifier = Modifier.size(34.dp))
        } else {
            Text(
                "${(s.level * 100).roundToInt()}",
                style = TextStyle(fontFamily = Sora, fontWeight = FontWeight.SemiBold, fontSize = 30.sp, color = Color.Black.copy(alpha = 0.55f)),
            )
        }
    }
}

// ---------------------------------------------------------------------------- brightness capsule

@Composable
private fun CapsuleSlider(value: Float, color: Color, enabled: Boolean, onChange: (Float) -> Unit, onTick: () -> Unit) {
    var drag by remember { mutableFloatStateOf(-1f) }
    val shown by animateFloatAsState(if (drag >= 0f) drag else value, spring(1f, if (drag >= 0f) 10_000f else 200f), label = "cap")
    val fill by animateColorAsState(color, tween(500), label = "capColor")
    val latest by rememberUpdatedState(onChange)
    val heightDp = 248.dp
    Box(
        Modifier
            .size(84.dp, heightDp)
            .glass(RoundedCornerShape(30.dp))
            .semantics { contentDescription = "Brightness"; stateDescription = "${(value * 100).roundToInt()} percent" }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                fun at(y: Float) = (1f - y / size.height).coerceIn(0.01f, 1f)
                var lastStep = -1
                fun update(v: Float) {
                    drag = v; latest(v)
                    val step = (v * 10).toInt()
                    if (step != lastStep) { lastStep = step; onTick() }
                }
                detectVerticalDragGestures(
                    onDragStart = { update(at(it.y)) },
                    onDragEnd = { drag = -1f },
                    onDragCancel = { drag = -1f },
                ) { change, _ -> change.consume(); update(at(change.position.y)) }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { latest((1f - it.y / size.height).coerceIn(0.01f, 1f)); onTick() }
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val h = size.height * shown
            drawRect(
                Brush.verticalGradient(listOf(lerp(fill, Color.White, 0.35f), fill), startY = size.height - h, endY = size.height),
                topLeft = Offset(0f, size.height - h),
            )
        }
        Column(Modifier.fillMaxHeight().padding(vertical = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceBetween) {
            Text("${(shown * 100).roundToInt()}%", style = Styles.label.copy(fontSize = 15.sp, color = if (shown > 0.88f) Color.Black.copy(alpha = 0.7f) else Ink.Text))
            Icon(Icons.Rounded.LightMode, null, tint = if (shown > 0.12f) Color.Black.copy(alpha = 0.55f) else Ink.Secondary, modifier = Modifier.size(24.dp))
        }
    }
}

// ---------------------------------------------------------------------------- white

@Composable
private fun WhiteControls(s: BulbState, enabled: Boolean, onTemp: (Int) -> Unit, onTick: () -> Unit) {
    var drag by remember { mutableFloatStateOf(-1f) }
    val t = if (drag >= 0) drag else s.temp / 1000f
    val latest by rememberUpdatedState(onTemp)
    Column {
        Text("TEMPERATURE", style = Styles.eyebrow)
        Spacer(Modifier.height(10.dp))
        Box(
            Modifier
                .fillMaxWidth()
                .height(56.dp)
                .clip(RoundedCornerShape(28.dp))
                .background(Brush.horizontalGradient(listOf(whiteFor(0), whiteFor(500), whiteFor(1000))))
                .border(1.dp, Color.White.copy(alpha = 0.2f), RoundedCornerShape(28.dp))
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    fun at(x: Float) = (x / size.width).coerceIn(0f, 1f)
                    var lastStep = -1
                    fun update(v: Float) {
                        drag = v; latest((v * 1000).roundToInt())
                        val st = (v * 10).toInt(); if (st != lastStep) { lastStep = st; onTick() }
                    }
                    detectHorizontalDragGestures(onDragStart = { update(at(it.x)) }, onDragEnd = { drag = -1f }, onDragCancel = { drag = -1f }) { c, _ -> c.consume(); update(at(c.position.x)) }
                }
                .semantics { contentDescription = "Colour temperature" },
        ) {
            Thumb(t, whiteFor((t * 1000).roundToInt()), showOn = !s.colour)
        }
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            whites.forEach { w ->
                val selected = !s.colour && kotlin.math.abs(s.temp - w.temp) < 60
                PresetDot(w.name, whiteFor(w.temp), selected, enabled, Modifier.weight(1f)) { onTick(); onTemp(w.temp) }
            }
        }
    }
}

@Composable
private fun Thumb(fraction: Float, color: Color, showOn: Boolean) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxSize()) {
        val x = (maxWidth - 44.dp) * fraction + 6.dp
        Box(
            Modifier
                .offset(x = x, y = 6.dp)
                .size(44.dp)
                .clip(CircleShape)
                .background(Color.White)
                .padding(4.dp)
                .clip(CircleShape)
                .background(if (showOn) color else Color.White.copy(alpha = 0.0f)),
        )
    }
}

// ---------------------------------------------------------------------------- colour

@Composable
private fun ColourControls(s: BulbState, enabled: Boolean, onColour: (Int, Int) -> Unit, onTick: () -> Unit) {
    var dragHue by remember { mutableFloatStateOf(-1f) }
    val hue = if (dragHue >= 0) dragHue else s.h.toFloat()
    val latest by rememberUpdatedState(onColour)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
        Box(
            Modifier
                .size(150.dp)
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    fun hueAt(p: Offset): Float {
                        val deg = Math.toDegrees(atan2((p.y - size.height / 2).toDouble(), (p.x - size.width / 2).toDouble())).toFloat() + 90f
                        return (deg + 360f) % 360f
                    }
                    var lastStep = -1
                    fun update(h: Float) {
                        dragHue = h; latest(h.roundToInt(), if (s.colour) s.s else 1000)
                        val st = (h / 15).toInt(); if (st != lastStep) { lastStep = st; onTick() }
                    }
                    detectDragGestures(onDragStart = { update(hueAt(it)) }, onDragEnd = { dragHue = -1f }, onDragCancel = { dragHue = -1f }) { c, _ -> c.consume(); update(hueAt(c.position)) }
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    detectTapGestures {
                        val deg = Math.toDegrees(atan2((it.y - size.height / 2).toDouble(), (it.x - size.width / 2).toDouble())).toFloat() + 90f
                        onTick(); latest(((deg + 360f) % 360f).roundToInt(), if (s.colour) s.s else 1000)
                    }
                }
                .semantics { contentDescription = "Hue" },
            contentAlignment = Alignment.Center,
        ) {
            Canvas(Modifier.fillMaxSize()) {
                val sw = 20.dp.toPx()
                val r = size.minDimension / 2 - sw / 2 - 4.dp.toPx()
                val hues = (0..12).map { hsv(it * 30f + 90f, 1f) } // sweep starts at 3 o'clock = hue 90
                drawCircle(Brush.sweepGradient(hues, center), r, center, style = Stroke(sw))
                // Thumb on the ring; sweepGradient starts at 3 o'clock, our hue 0 is at 12.
                val a = Math.toRadians((hue - 90f).toDouble())
                val p = Offset(center.x + (r * cos(a)).toFloat(), center.y + (r * sin(a)).toFloat())
                if (s.colour || dragHue >= 0) glowDot(hsv(hue, 1f), p, 14.dp.toPx(), 0.7f)
                drawCircle(Color.White, sw * 0.62f, p)
                drawCircle(hsv(hue, 1f), sw * 0.45f, p)
            }
            Box(
                Modifier.size(64.dp).clip(CircleShape).background(if (s.colour || dragHue >= 0) hsv(hue, (if (s.colour) s.s else 1000) / 1000f) else Color.White.copy(alpha = 0.06f)),
            )
        }
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            scenes.chunked(2).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    row.forEach { sc ->
                        val selected = s.colour && kotlin.math.abs(s.h - sc.h) <= 6 && kotlin.math.abs(s.s - sc.s) <= 60
                        Swatch(sc.name, hsv(sc.h.toFloat(), sc.s / 1000f), selected, enabled) { onTick(); onColour(sc.h, sc.s) }
                    }
                }
            }
        }
    }
}

@Composable
private fun Swatch(name: String, color: Color, selected: Boolean, enabled: Boolean, onClick: () -> Unit) {
    val ring by animateFloatAsState(if (selected) 1f else 0f, spring(0.6f, 500f), label = "swatch")
    val source = remember { MutableInteractionSource() }
    Box(
        Modifier
            .pressScale(source)
            .size(52.dp)
            .clip(CircleShape)
            .border((2.5f * ring).dp, Color.White, CircleShape)
            .padding((5f * ring).dp)
            .clip(CircleShape)
            .background(Brush.linearGradient(listOf(lerp(color, Color.White, 0.25f), color)))
            .clickable(source, null, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .semantics { contentDescription = name },
    )
}

@Composable
private fun PresetDot(name: String, color: Color, selected: Boolean, enabled: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val bg by animateColorAsState(if (selected) Color.White.copy(alpha = 0.16f) else Color.Transparent, label = "preset")
    Column(
        modifier
            .pressScale(source)
            .clip(RoundedCornerShape(18.dp))
            .background(bg)
            .clickable(source, null, enabled = enabled, role = Role.RadioButton, onClick = onClick)
            .padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(28.dp).clip(CircleShape).background(color).border(1.dp, Color.White.copy(alpha = 0.3f), CircleShape))
        Spacer(Modifier.height(6.dp))
        Text(name, style = Styles.caption.copy(fontSize = 13.sp, color = if (selected) Ink.Text else Ink.Secondary))
    }
}
