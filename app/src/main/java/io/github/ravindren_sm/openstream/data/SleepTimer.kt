package io.github.ravindren_sm.openstream.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Quick sleep timer presets shared across Live TV and VOD playback. */
enum class SleepTimerPreset(val label: String, val durationMs: Long) {
    OFF("Off", 0L),
    M30("30 min", 30 * 60_000L),
    M60("60 min", 60 * 60_000L),
    M90("90 min", 90 * 60_000L),
}

/**
 * Shared sleep timer controller for [LivePlayerScreen] and [VodPlayerScreen].
 * Calling [tick] decrements [remainingMs] and returns `true` when the timer expires (resetting to [SleepTimerPreset.OFF]).
 */
class SleepTimerController {
    var preset: SleepTimerPreset by mutableStateOf(SleepTimerPreset.OFF)
        private set
    var remainingMs: Long? by mutableStateOf(null)
        private set

    fun select(preset: SleepTimerPreset) {
        this.preset = preset
        this.remainingMs = if (preset == SleepTimerPreset.OFF) null else preset.durationMs
    }

    fun cycle(): SleepTimerPreset {
        val entries = SleepTimerPreset.entries
        val next = entries[(preset.ordinal + 1) % entries.size]
        select(next)
        return next
    }

    /** Advances the countdown by [elapsedMs]. Returns `true` exactly when the timer expires. */
    fun tick(elapsedMs: Long): Boolean {
        if (preset == SleepTimerPreset.OFF) return false
        val current = remainingMs ?: return false
        if (elapsedMs <= 0L) return false
        val next = (current - elapsedMs).coerceAtLeast(0L)
        return if (next == 0L) {
            preset = SleepTimerPreset.OFF
            remainingMs = null
            true
        } else {
            remainingMs = next
            false
        }
    }

    /** Human-readable countdown (e.g. "29:45" or "1:29:00"), or null when off. */
    fun formatRemaining(): String? {
        val ms = remainingMs ?: return null
        val totalSec = ((ms + 999L) / 1000L).coerceAtLeast(0L)
        val hours = totalSec / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return if (hours > 0) "%d:%02d:%02d".format(hours, mins, secs) else "%02d:%02d".format(mins, secs)
    }

    companion object {
        const val STOPPED_MESSAGE = "Sleep timer stopped playback"
    }
}
