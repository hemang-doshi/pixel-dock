package dev.pixeldock.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.produceState
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.distinctUntilChanged

data class Battery(val percent: Int, val charging: Boolean)

fun Context.batteryFlow(): Flow<Battery> = callbackFlow {
    fun read(i: Intent?): Battery {
        val level = i?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = i?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val status = i?.getIntExtra(BatteryManager.EXTRA_STATUS, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) level * 100 / scale else 0
        val charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        return Battery(pct, charging)
    }
    val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context?, i: Intent?) { trySend(read(i)) }
    }
    val sticky = registerReceiver(receiver, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    trySend(read(sticky))
    awaitClose { unregisterReceiver(receiver) }
}.distinctUntilChanged()

/** Ambient light in lux, or nothing on devices without a sensor. */
fun Context.luxFlow(): Flow<Float> = callbackFlow {
    val sm = getSystemService(Context.SENSOR_SERVICE) as SensorManager
    val sensor = sm.getDefaultSensor(Sensor.TYPE_LIGHT)
    val listener = object : SensorEventListener {
        override fun onSensorChanged(e: SensorEvent) { trySend(e.values[0]) }
        override fun onAccuracyChanged(s: Sensor?, a: Int) = Unit
    }
    if (sensor != null) sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_NORMAL)
    awaitClose { sm.unregisterListener(listener) }
}

/**
 * Hysteresis for night mode: dark must persist for [holdMs] before switching on, and light must
 * persist as long before switching off, so a passing shadow never flips the screen.
 */
class NightHysteresis(
    private val darkBelow: Float = 4f,
    private val lightAbove: Float = 12f,
    private val holdMs: Long = 15_000,
) {
    var night = false
        private set
    private var pendingSince: Long? = null

    fun update(lux: Float, now: Long): Boolean {
        val wantsFlip = if (night) lux > lightAbove else lux < darkBelow
        if (!wantsFlip) { pendingSince = null; return night }
        val since = pendingSince ?: now.also { pendingSince = it }
        if (now - since >= holdMs) { night = !night; pendingSince = null }
        return night
    }
}

/** Wall-clock that ticks exactly on each second boundary. */
@Composable
fun rememberNow(periodMs: Long = 1000): State<Long> = produceState(System.currentTimeMillis(), periodMs) {
    while (true) {
        val now = System.currentTimeMillis()
        value = now
        delay(periodMs - now % periodMs)
    }
}
