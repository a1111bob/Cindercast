package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.PortalText

/**
 * A portal usually carries one channel several times, once per picture quality ("ESPN HD", "ESPN FHD", "ESPN 4K"). These are
 * the player's choice of resolution when a stream itself has only one. Plain Kotlin.
 */
object ChannelVersions {
    private val QUALITY = Regex(
        "(?<![A-Za-z0-9])(4K|UHD|FULL\\s?HD|FHD|HD|SD|HEVC|H\\.?265|2160[pi]|1080[pi]|720p|576p|480p|(50|60)\\s?FPS)(?![A-Za-z0-9+])",
        RegexOption.IGNORE_CASE,
    )
    private val OTHER = Regex("[^\\p{L}\\p{N}+&]+")

    /** The name without its quality words; "+" stays, so "ESPN" and "ESPN+" differ. Empty when nothing else is left. */
    fun key(name: String): String = OTHER.replace(QUALITY.replace(PortalText.decodeEntities(name), " "), " ").trim().lowercase()

    /** [current] and every other channel with the same key, in channel number order. Just [current] when there is none. */
    fun of(current: LiveChannel, all: List<LiveChannel>): List<LiveChannel> {
        val k = key(current.name)
        if (k.isEmpty()) return listOf(current)
        val others = all.filter { it.id != current.id && key(it.name) == k }
        return (others + current).sortedWith(compareBy({ it.number.toIntOrNull() ?: Int.MAX_VALUE }, { it.id }))
    }
}
