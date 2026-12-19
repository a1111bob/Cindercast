package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.LiveChannel

/**
 * Collapses duplicate live channel feeds into single [ChannelGroup] entries (using [ChannelGroup] from
 * `SearchCatalog.kt`) and ranks feeds so working highest-quality streams come first (`4K/UHD -> FHD -> HD -> SD -> other`).
 * Also supports incremental collapsing that preserves first-seen row order for large paged groups
 * (`> ChannelSorting.CAP`) so rows above focus never shift.
 */
object ChannelGrouping {
    private val QUALITY_TAG = Regex(
        "(?<![A-Za-z0-9])(4K|UHD|2160[pi]|FULL\\s?HD|FHD|1080[pi]|HD|720p|SD|576p|480p)(?![A-Za-z0-9])",
        RegexOption.IGNORE_CASE,
    )

    /** Quality rank: `4K/UHD (4) -> FHD (3) -> HD (2) -> SD (1) -> other (0)`. */
    fun qualityRank(name: String): Int {
        var best = 0
        for (m in QUALITY_TAG.findAll(name)) {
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

    fun groupKey(channel: LiveChannel): String = ChannelVersions.key(channel.name).ifEmpty { channel.id }

    fun rankFeeds(feeds: List<LiveChannel>, brokenIds: Set<String> = emptySet()): List<LiveChannel> =
        feeds.sortedWith(
            compareBy<LiveChannel> { it.id in brokenIds }
                .thenByDescending { qualityRank(it.name) }
                .thenBy { it.number.toIntOrNull() ?: Int.MAX_VALUE }
                .thenBy { it.id },
        )

    /**
     * Groups [channels] by [groupKey] in first-seen group order, ranking feeds inside each group
     * with working feeds (not in [healthRegistry.brokenIds]) first, then `4K/UHD -> FHD -> HD -> SD -> other`,
     * then channel number.
     */
    fun group(
        channels: List<LiveChannel>,
        healthRegistry: StreamHealthRegistry? = null,
    ): List<ChannelGroup> {
        if (channels.isEmpty()) return emptyList()
        val broken = healthRegistry?.brokenIds().orEmpty()
        val byKey = LinkedHashMap<String, MutableList<LiveChannel>>()
        for (ch in channels) {
            byKey.getOrPut(groupKey(ch)) { ArrayList(2) }.add(ch)
        }
        return byKey.map { (key, list) ->
            val ranked = rankFeeds(list, broken)
            ChannelGroup(key = key, best = ranked.first(), feeds = ranked)
        }
    }

    /**
     * Incrementally collapses [newChannels] into [existing] while strictly preserving first-seen `group.key`
     * order so rows above focus never shift on large paged groups (`> ChannelSorting.CAP`).
     */
    fun collapseIncremental(
        existing: List<ChannelGroup>,
        newChannels: List<LiveChannel>,
        healthRegistry: StreamHealthRegistry? = null,
    ): List<ChannelGroup> {
        if (newChannels.isEmpty()) return existing
        val broken = healthRegistry?.brokenIds().orEmpty()
        val map = LinkedHashMap<String, MutableList<LiveChannel>>(existing.size + newChannels.size)
        val seenIds = HashMap<String, HashSet<String>>(existing.size + newChannels.size)
        for (g in existing) {
            val list = ArrayList(g.feeds)
            map[g.key] = list
            seenIds[g.key] = list.mapTo(HashSet()) { it.id }
        }
        for (ch in newChannels) {
            val k = groupKey(ch)
            val list = map.getOrPut(k) { ArrayList(2) }
            val ids = seenIds.getOrPut(k) { HashSet() }
            if (ids.add(ch.id)) {
                list.add(ch)
            }
        }
        return map.map { (key, list) ->
            val ranked = rankFeeds(list, broken)
            ChannelGroup(key = key, best = ranked.first(), feeds = ranked)
        }
    }
}
