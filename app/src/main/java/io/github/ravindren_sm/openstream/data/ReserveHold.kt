package io.github.ravindren_sm.openstream.data

/**
 * "Fewer stalls": a live window here holds only about 22 s, so starting at its oldest point gives at most that much video in
 * hand. Waiting before the first picture, while newer pieces keep arriving, adds the waiting time to the cushion (and to how
 * far behind live the channel plays). Plain Kotlin.
 */
object ReserveHold {
    /** Video to have in hand before starting. */
    const val TARGET_MS = 40_000L
    /** Start anyway after this long (a slow or very high bitrate stream may never reach the target). */
    const val MAX_WAIT_MS = 35_000L

    fun ready(bufferedMs: Long, waitedMs: Long): Boolean = bufferedMs >= TARGET_MS || waitedMs >= MAX_WAIT_MS

    /** Roughly how much longer, for the message on screen. */
    fun secondsLeft(bufferedMs: Long, waitedMs: Long): Long =
        ((minOf(TARGET_MS - bufferedMs, MAX_WAIT_MS - waitedMs) + 999) / 1000).coerceAtLeast(1)
}
