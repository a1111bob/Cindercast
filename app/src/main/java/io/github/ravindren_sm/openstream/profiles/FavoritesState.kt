package io.github.ravindren_sm.openstream.profiles

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ravindren_sm.openstream.data.ChannelGroup
import io.github.ravindren_sm.openstream.data.ChannelGrouping
import io.github.ravindren_sm.openstream.data.StreamHealthRegistry
import io.github.ravindren_sm.openstream.profiles.db.FavoriteEntity
import io.github.ravindren_sm.openstream.provider.LiveChannel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * The current profile's favorites, held in memory so every screen can show a heart and toggle it at once. The
 * database is the source of truth: each change is written there and the list re-read. Writes run on [scope].
 */
class FavoritesState(
    private val repo: ProfileRepository,
    private val profileId: () -> Long,
    private val scope: CoroutineScope,
) {
    var all: List<FavoriteEntity> by mutableStateOf(emptyList())
        private set
    private var keys: Set<String> by mutableStateOf(emptySet())

    fun isFavorite(kind: String, refId: String) = "$kind/$refId" in keys
    fun channels(): List<FavoriteEntity> = FavoriteItems.channelsInOrder(all)
    fun ofKind(kind: String): List<FavoriteEntity> = all.filter { it.kind == kind }

    /** Favorite channels collapsed by name into [ChannelGroup]s picking the best working feed (`4K -> FHD -> HD`). */
    fun channelGroups(healthRegistry: StreamHealthRegistry? = null): List<ChannelGroup> =
        ChannelGrouping.group(channels().map(FavoriteItems::toChannel), healthRegistry)

    fun isChannelGroupFavorite(feeds: List<LiveChannel>): Boolean = feeds.any { isFavorite(Kinds.CHANNEL, it.id) }

    /** Re-reads from the database (blocking off the main thread is the caller's business: this suspends). */
    suspend fun reload() {
        val id = profileId()
        val rows = if (id > 0) repo.allFavorites(id) else emptyList()
        all = rows
        keys = rows.mapTo(HashSet()) { "${it.kind}/${it.refId}" }
    }

    /** Adds the item if it is not a favorite, removes it if it is. [details] is what is needed to open it again. */
    fun toggle(kind: String, refId: String, name: String, posterUri: String?, details: FavoriteEntity) {
        val id = profileId()
        if (id <= 0) return
        val add = !isFavorite(kind, refId)
        // Update the heart and list at once; the database write follows.
        keys = if (add) keys + "$kind/$refId" else keys - "$kind/$refId"
        if (!add) {
            all = all.filterNot { it.kind == kind && it.refId == refId }
        }
        scope.launch {
            repo.setFavorite(id, kind, refId, name, posterUri, add, details)
            reload()
        }
    }

    /** Removes every feed in a collapsed [ChannelGroup.feeds] from favorites so no duplicate copy lingers behind. */
    fun removeChannelGroup(feeds: List<LiveChannel>) {
        val id = profileId()
        if (id <= 0 || feeds.isEmpty()) return
        val dropIds = feeds.mapTo(HashSet()) { it.id }
        val dropKeys = feeds.mapTo(HashSet()) { "${Kinds.CHANNEL}/${it.id}" }
        keys = keys - dropKeys
        all = all.filterNot { it.kind == Kinds.CHANNEL && it.refId in dropIds }
        scope.launch {
            for (ch in feeds) {
                repo.setFavorite(id, Kinds.CHANNEL, ch.id, ch.name, null, false)
            }
            reload()
        }
    }

    fun toggleChannel(c: LiveChannel) = toggle(Kinds.CHANNEL, c.id, c.name, null, FavoriteItems.ofChannel(c))
    fun toggleVod(v: io.github.ravindren_sm.openstream.provider.VodItem) {
        val d = FavoriteItems.ofVod(v)
        toggle(d.kind, v.id, v.name, v.posterUri, d)
    }
    fun isChannel(c: LiveChannel) = isFavorite(Kinds.CHANNEL, c.id)
    fun isVod(v: io.github.ravindren_sm.openstream.provider.VodItem) = isFavorite(FavoriteItems.kindOf(v), v.id)
}
