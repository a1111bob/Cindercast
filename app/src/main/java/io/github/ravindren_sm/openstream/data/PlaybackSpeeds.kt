package io.github.ravindren_sm.openstream.data

import kotlin.math.abs

/** Supported VOD playback speeds and formatting helpers. */
object PlaybackSpeeds {
    val OPTIONS: List<Float> = listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f)

    fun label(speed: Float): String = when {
        abs(speed - 0.5f) < 0.01f -> "0.5x"
        abs(speed - 0.75f) < 0.01f -> "0.75x"
        abs(speed - 1.0f) < 0.01f -> "1.0x"
        abs(speed - 1.25f) < 0.01f -> "1.25x"
        abs(speed - 1.5f) < 0.01f -> "1.5x"
        abs(speed - 2.0f) < 0.01f -> "2.0x"
        else -> "${speed}x"
    }

    fun indexOf(speed: Float): Int =
        OPTIONS.indices.minByOrNull { abs(OPTIONS[it] - speed) } ?: 2

    fun next(current: Float): Float = OPTIONS[(indexOf(current) + 1) % OPTIONS.size]
}
