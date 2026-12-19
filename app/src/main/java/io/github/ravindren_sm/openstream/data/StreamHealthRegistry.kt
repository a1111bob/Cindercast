package io.github.ravindren_sm.openstream.data

import java.util.concurrent.ConcurrentHashMap

/**
 * Session-scoped registry of live channel feed IDs that recently failed or stalled during playback.
 * Entries expire after [ttlMs] (default 5 minutes) so transient edge glitches recover automatically.
 * Thread-safe for concurrent player callbacks and channel-grouping reads.
 */
class StreamHealthRegistry(
    private val ttlMs: Long = DEFAULT_TTL_MS,
    private val nowMs: () -> Long = System::currentTimeMillis,
) {
    private val failed = ConcurrentHashMap<String, Long>()

    fun markFailed(channelId: String) {
        if (channelId.isBlank()) return
        failed[channelId] = nowMs()
    }

    fun markHealthy(channelId: String) {
        if (channelId.isBlank()) return
        failed.remove(channelId)
    }

    fun isBroken(channelId: String): Boolean {
        val failedAt = failed[channelId] ?: return false
        if (nowMs() - failedAt >= ttlMs) {
            failed.remove(channelId, failedAt)
            return false
        }
        return true
    }

    fun brokenIds(): Set<String> {
        val now = nowMs()
        val active = HashSet<String>()
        for ((id, failedAt) in failed.entries) {
            if (now - failedAt >= ttlMs) {
                failed.remove(id, failedAt)
            } else {
                active += id
            }
        }
        return active
    }

    fun clear() {
        failed.clear()
    }

    companion object {
        const val DEFAULT_TTL_MS = 5 * 60_000L
    }
}
