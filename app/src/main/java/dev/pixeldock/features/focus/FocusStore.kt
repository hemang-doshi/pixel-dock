package dev.pixeldock.features.focus

import dev.pixeldock.system.KeyValue
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.time.Instant
import java.time.ZoneId
import kotlin.math.max

data class FocusState(
    val durationMs: Long,
    val deadlineEpochMs: Long?,
    val pausedRemainingMs: Long?,
    val todaySessions: Int,
    val todayMinutes: Int,
) {
    val running get() = deadlineEpochMs != null
    val paused get() = pausedRemainingMs != null
    val idle get() = !running && !paused

    fun remainingMs(now: Long): Long =
        deadlineEpochMs?.let { max(0, it - now) } ?: pausedRemainingMs ?: durationMs

    /** Elapsed fraction 0..1. */
    fun progress(now: Long): Float =
        if (idle) 0f else (1f - remainingMs(now).toFloat() / durationMs).coerceIn(0f, 1f)
}

/**
 * The focus timer. State is a deadline (epoch ms), so relaunches and reboots never drift; pausing
 * stores the remaining time instead. Completion is detected by [tick], including a deadline that
 * passed while the app was not running.
 */
class FocusStore(
    private val kv: KeyValue,
    private val clock: () -> Long = System::currentTimeMillis,
    private val dayOf: (Long) -> String = { Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).toLocalDate().toString() },
) {
    private val _state = MutableStateFlow(load())
    val state: StateFlow<FocusState> = _state.asStateFlow()

    fun select(minutes: Int) {
        if (!_state.value.idle) return
        kv.putLong(K_DURATION, minutes * 60_000L)
        publish()
    }

    fun start(minutes: Int) {
        kv.putLong(K_DURATION, minutes * 60_000L)
        kv.putLong(K_PAUSED, null)
        kv.putLong(K_DEADLINE, clock() + minutes * 60_000L)
        publish()
    }

    fun start() = start((_state.value.durationMs / 60_000L).toInt())

    fun pause() {
        val s = _state.value
        if (!s.running) return
        kv.putLong(K_PAUSED, s.remainingMs(clock()))
        kv.putLong(K_DEADLINE, null)
        publish()
    }

    fun resume() {
        val paused = _state.value.pausedRemainingMs ?: return
        kv.putLong(K_DEADLINE, clock() + paused)
        kv.putLong(K_PAUSED, null)
        publish()
    }

    fun reset() {
        kv.putLong(K_DEADLINE, null)
        kv.putLong(K_PAUSED, null)
        publish()
    }

    /** Returns true exactly once, on the tick where a running session completes. */
    fun tick(): Boolean {
        val s = _state.value
        val deadline = s.deadlineEpochMs ?: run { rollDay(); return false }
        if (clock() < deadline) return false
        rollDay(dayOf(deadline))
        kv.putLong(K_SESSIONS, (kv.getLong(K_SESSIONS) ?: 0) + 1)
        kv.putLong(K_MINUTES, (kv.getLong(K_MINUTES) ?: 0) + s.durationMs / 60_000L)
        kv.putLong(K_DEADLINE, null)
        publish()
        return true
    }

    private fun rollDay(day: String = dayOf(clock())) {
        if (kv.getString(K_DAY) == day) return
        kv.putString(K_DAY, day)
        kv.putLong(K_SESSIONS, 0)
        kv.putLong(K_MINUTES, 0)
        publish()
    }

    private fun publish() { _state.value = load() }

    private fun load(): FocusState {
        val today = kv.getString(K_DAY) == dayOf(clock())
        return FocusState(
            durationMs = kv.getLong(K_DURATION) ?: 25 * 60_000L,
            deadlineEpochMs = kv.getLong(K_DEADLINE),
            pausedRemainingMs = kv.getLong(K_PAUSED),
            todaySessions = if (today) (kv.getLong(K_SESSIONS) ?: 0).toInt() else 0,
            todayMinutes = if (today) (kv.getLong(K_MINUTES) ?: 0).toInt() else 0,
        )
    }

    companion object {
        const val K_DURATION = "focus_duration"
        const val K_DEADLINE = "focus_deadline"
        const val K_PAUSED = "focus_paused"
        const val K_DAY = "focus_day"
        const val K_SESSIONS = "focus_sessions"
        const val K_MINUTES = "focus_minutes"
    }
}
