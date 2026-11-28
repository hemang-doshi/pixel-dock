package dev.pixeldock.features.light

import androidx.compose.ui.graphics.Color
import dev.pixeldock.ui.hsv
import dev.pixeldock.ui.whiteFor
import kotlinx.coroutines.flow.StateFlow

/** Tuya DP view of the bulb. Ranges follow the device: 10..1000 and 0..1000. */
data class BulbState(
    val online: Boolean = false,
    val searching: Boolean = true,
    val power: Boolean = false,
    val mode: String = MODE_WHITE,
    val brightness: Int = 600,
    val temp: Int = 300,
    val h: Int = 30,
    val s: Int = 1000,
    val v: Int = 1000,
    val keyLooksWrong: Boolean = false,
    val ip: String? = null,
) {
    val colour get() = mode == MODE_COLOUR

    /** 0..1 level as the user sees it, whichever mode is active. */
    val level: Float get() = ((if (colour) v else brightness) / 1000f).coerceIn(0.01f, 1f)

    /** What the room looks like — used to tint the Light page and the orb. */
    val displayColor: Color get() = if (colour) hsv(h.toFloat(), s / 1000f) else whiteFor(temp)

    companion object {
        const val MODE_WHITE = "white"
        const val MODE_COLOUR = "colour"
    }
}

interface BulbController {
    val state: StateFlow<BulbState>
    fun setPower(on: Boolean)
    fun setLevel(level: Int)
    fun setColour(h: Int, s: Int)
    fun setTemp(temp: Int)
    fun start()
    fun stop()
}
