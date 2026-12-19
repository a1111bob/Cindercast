package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.PortalText

/**
 * Ranks alternate feeds for a channel (`4K -> FHD -> HD -> SD`), skips broken feeds tracked in
 * [StreamHealthRegistry], and steps cleanly to the next untried alternate on stream errors or
 * stalls. Records failed feeds back into [healthRegistry].
 */
class StreamFallbackController(
    candidates: List<LiveChannel>,
    private val healthRegistry: StreamHealthRegistry = StreamHealthRegistry(),
) {
    private val pool = LinkedHashMap<String, LiveChannel>()
    private val triedIds = HashSet<String>()
    private var activeId: String? = null

    init {
        candidates.forEach { ch -> pool.putIfAbsent(ch.id, ch) }
        activeId = nextHealthyCandidate()?.id
    }

    /** Adds newly discovered candidate versions without resetting already-tried IDs. */
    fun addCandidates(more: List<LiveChannel>) {
        more.forEach { ch -> pool.putIfAbsent(ch.id, ch) }
        if (activeId == null) {
            activeId = nextHealthyCandidate()?.id
        }
    }

    /** Pins [channelId] as the currently playing candidate (when present in the candidate pool). */
    fun setCurrent(channelId: String) {
        if (channelId in pool) activeId = channelId
    }

    /** The current healthy untried feed, or null if all candidates have failed or are broken. */
    fun current(): LiveChannel? {
        val cur = activeId?.let { pool[it] }
        if (cur != null && cur.id !in triedIds && !healthRegistry.isBroken(cur.id)) {
            return cur
        }
        val next = nextHealthyCandidate()
        activeId = next?.id
        return next
    }

    /** True when at least one untried healthy alternate exists besides [current]. */
    fun hasAlternate(): Boolean {
        val curId = current()?.id
        val broken = healthRegistry.brokenIds()
        return pool.values.any { it.id != curId && it.id !in triedIds && it.id !in broken }
    }

    /**
     * Marks [failedId] as tried and failed in [healthRegistry], then advances to and returns the
     * next highest-ranked untried healthy candidate (`4K -> FHD -> HD -> SD`), or `null` if none remain.
     */
    fun advanceOnFailure(failedId: String): LiveChannel? {
        if (failedId.isNotBlank()) {
            triedIds += failedId
            healthRegistry.markFailed(failedId)
        }
        val next = nextHealthyCandidate()
        activeId = next?.id
        AppDiagnostics.log(DiagCategory.FALLBACK, "feed failed id=$failedId -> next=${next?.id ?: "none"}")
        return next
    }

    fun markHealthy(channelId: String) {
        healthRegistry.markHealthy(channelId)
    }

    private fun nextHealthyCandidate(): LiveChannel? {
        val broken = healthRegistry.brokenIds()
        return pool.values
            .filter { it.id !in triedIds && it.id !in broken }
            .sortedWith(CANDIDATE_ORDER)
            .firstOrNull()
    }

    companion object {
        /** Duration in `STATE_BUFFERING` (`playWhenReady == true`) without position progress before triggering fallback. */
        const val STALL_TIMEOUT_MS = 12_000L

        private val TERMINAL_HTTP = setOf(403, 404, 410, 500)

        fun isTerminalHttpStatus(status: Int?): Boolean = status != null && status in TERMINAL_HTTP

        private val QUALITY_TAG = Regex(
            "(?<![A-Za-z0-9])(4K|UHD|2160[pi]|FULL\\s?HD|FHD|1080[pi]|HD|720p|SD|576p|480p)(?![A-Za-z0-9])",
            RegexOption.IGNORE_CASE,
        )

        /** Quality rank: `4K/UHD/2160p (4) -> FHD/Full HD/1080p (3) -> HD/720p (2) -> SD/576p/480p (1) -> untagged (0)`. */
        fun qualityRank(name: String): Int {
            val decoded = PortalText.decodeEntities(name)
            var best = 0
            for (m in QUALITY_TAG.findAll(decoded)) {
                val rank = when (m.value.uppercase().replace(" ", "")) {
                    "4K", "UHD", "2160P", "2160I" -> 4
                    "FHD", "FULLHD", "1080P", "1080I" -> 3
                    "HD", "720P" -> 2
                    "SD", "576P", "480P" -> 1
                    else -> 0
                }
                if (rank > best) best = rank
            }
            return best
        }

        fun qualityRank(channel: LiveChannel): Int = qualityRank(channel.name)

        private fun is4kLabel(channel: LiveChannel): Boolean =
            ChannelNames.parse(PortalText.decodeEntities(channel.name)).quality == ChannelQuality.K4

        private val CANDIDATE_ORDER = Comparator<LiveChannel> { a, b ->
            val qDiff = qualityRank(b) - qualityRank(a)
            if (qDiff != 0) qDiff
            else {
                val k4Diff = (if (is4kLabel(b)) 1 else 0) - (if (is4kLabel(a)) 1 else 0)
                if (k4Diff != 0) k4Diff
                else {
                    val na = a.number.toIntOrNull() ?: Int.MAX_VALUE
                    val nb = b.number.toIntOrNull() ?: Int.MAX_VALUE
                    if (na != nb) na - nb else a.id.compareTo(b.id)
                }
            }
        }
    }
}
