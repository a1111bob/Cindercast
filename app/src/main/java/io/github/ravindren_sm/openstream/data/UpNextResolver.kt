package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.profiles.ContinueItems
import io.github.ravindren_sm.openstream.profiles.ContinueTile
import io.github.ravindren_sm.openstream.profiles.ProfileRepository
import io.github.ravindren_sm.openstream.profiles.db.HistoryEntity
import io.github.ravindren_sm.openstream.provider.PortalText
import io.github.ravindren_sm.openstream.provider.VodItem
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

/**
 * Plain-Kotlin cross-season "Up Next" resolution over a show's [HistoryEntity] rows and season/episode lists.
 *
 * - Suppresses "Up Next" whenever any unfinished episode (`completed == false`) exists for the show.
 * - Otherwise walks [NextEpisodeLogic.next] from the latest completed episode, skipping ALL episodes already
 *   marked `completed == true`, and returns the first genuinely unwatched episode across seasons.
 */
object UpNextLogic {
    fun latestCompleted(showId: String, historyRows: List<HistoryEntity>): HistoryEntity? {
        val episodeRows = historyRows.filter {
            NextEpisodeLogic.parseKey(it.resumeKey)?.first == showId
        }
        if (episodeRows.any { !it.completed }) return null
        return episodeRows
            .filter { it.completed }
            .maxByOrNull { it.updatedAt }
    }

    fun resolveFromHistory(
        showId: String,
        historyRows: List<HistoryEntity>,
        seasons: List<SeasonRef>,
        episodesOf: (SeasonRef) -> List<EpisodeRef>?,
        resolvePlayCmd: (SeasonRef, EpisodeRef) -> String? = { _, ep -> ep.item.playableCmd },
    ): ContinueTile? {
        val latest = latestCompleted(showId, historyRows) ?: return null
        val (_, startSeasonId, startEpisodeId) = NextEpisodeLogic.parseKey(latest.resumeKey) ?: return null
        val completedKeys = historyRows
            .filter { it.completed && NextEpisodeLogic.parseKey(it.resumeKey)?.first == showId }
            .mapTo(HashSet()) { it.resumeKey }

        var curSeasonId = startSeasonId
        var curEpisodeId = startEpisodeId
        val visited = HashSet<String>()
        while (visited.add("$curSeasonId/$curEpisodeId")) {
            val candidate = NextEpisodeLogic.next(seasons, curSeasonId, curEpisodeId, episodesOf) ?: return null
            val key = ResumeKeys.episode(showId, candidate.season.item.id, candidate.episode.item.id)
            if (key !in completedKeys) {
                val cmd = resolvePlayCmd(candidate.season, candidate.episode) ?: return null
                val seasonName = PortalText.decodeEntities(candidate.season.item.name).trim()
                val epName = PortalText.decodeEntities(candidate.episode.item.name).trim()
                return ContinueTile(
                    resumeKey = key,
                    kind = "EPISODE",
                    titleId = showId,
                    title = latest.title,
                    subtitle = "$seasonName · $epName",
                    posterUri = latest.posterUri ?: candidate.episode.item.posterUri,
                    playCmd = cmd,
                    progress = 0f,
                    timeLeft = "Up next",
                    positionMs = 0L,
                    completed = false,
                    isUpNext = true,
                )
            }
            curSeasonId = candidate.season.item.id
            curEpisodeId = candidate.episode.item.id
        }
        return null
    }
}

/**
 * Resolves cross-season "Up Next" tiles asynchronously with a per-session in-memory cache keyed by
 * `(profileId, showId, latestCompletedKey)`.
 */
class UpNextResolver(
    private val catalog: VodCatalog,
    private val historyForTitle: suspend (profileId: Long, showId: String) -> List<HistoryEntity>,
) {
    constructor(catalog: VodCatalog, repo: ProfileRepository) : this(catalog, repo::historyForTitle)

    data class CacheKey(val profileId: Long, val showId: String, val latestCompletedKey: String)
    private class CachedTile(val tile: ContinueTile?)

    private val cache = ConcurrentHashMap<CacheKey, CachedTile>()
    private val invalidationEpoch = AtomicLong(0L)

    fun cacheKey(profileId: Long, showId: String, historyRows: List<HistoryEntity>): CacheKey? {
        val latest = UpNextLogic.latestCompleted(showId, historyRows) ?: return null
        return CacheKey(profileId, showId, latest.resumeKey)
    }

    fun peekCached(key: CacheKey): ContinueTile? = cache[key]?.tile
    fun hasCached(key: CacheKey): Boolean = cache.containsKey(key)
    fun clearCache() {
        invalidationEpoch.incrementAndGet()
        cache.clear()
    }

    fun invalidateShow(profileId: Long, showId: String) {
        invalidationEpoch.incrementAndGet()
        val it = cache.keys.iterator()
        while (it.hasNext()) {
            val k = it.next()
            if (k.profileId == profileId && k.showId == showId) it.remove()
        }
    }

    suspend fun resolveForShow(
        profileId: Long,
        showId: String,
        unfinishedTitleKeys: Set<String> = emptySet(),
    ): ContinueTile? {
        if (profileId <= 0L) return null
        if (ContinueItems.titleKey("EPISODE", showId) in unfinishedTitleKeys) return null
        val startEpoch = invalidationEpoch.get()
        val rows = historyForTitle(profileId, showId)
        val key = cacheKey(profileId, showId, rows) ?: return null
        cache[key]?.let { return it.tile }

        val latest = UpNextLogic.latestCompleted(showId, rows) ?: return null
        val show = VodItem(
            id = showId,
            name = latest.title,
            isSeries = true,
            isSeason = false,
            isEpisode = false,
            cmd = null,
            episodeNumbers = emptyList(),
            posterUri = latest.posterUri,
        )
        val seasons = (catalog.seasons(show) as? CatalogResult.Ok)?.value?.map(::SeasonRef) ?: return null
        val epCache = HashMap<String, List<EpisodeRef>?>()
        val tile = UpNextLogic.resolveFromHistory(
            showId = showId,
            historyRows = rows,
            seasons = seasons,
            episodesOf = { season -> epCache.getOrPut(season.item.id) { allEpisodes(show, season.item) } },
            resolvePlayCmd = { season, ep ->
                ep.item.playableCmd ?: (catalog.files(show, season.item, ep.item) as? CatalogResult.Ok)
                    ?.value?.firstOrNull { it.playableCmd != null }?.playableCmd
            },
        )
        if (invalidationEpoch.get() == startEpoch) {
            cache[key] = CachedTile(tile)
        }
        return tile
    }

    /**
     * Resolves "Up Next" tiles for recently finished episodes whose shows are not already represented in [continueTiles].
     */
    suspend fun resolveAll(
        profileId: Long,
        finishedRows: List<HistoryEntity>,
        continueTiles: List<ContinueTile>,
        max: Int = ContinueItems.MAX_TILES,
    ): List<ContinueTile> {
        if (profileId <= 0L) return emptyList()
        val unfinishedTitleKeys = continueTiles.mapTo(HashSet()) { it.titleKey }
        val candidateShowIds = finishedRows
            .filter { it.kind == "EPISODE" && ContinueItems.titleKey("EPISODE", it.titleId) !in unfinishedTitleKeys }
            .map { it.titleId }
            .distinct()
        val budget = (max - continueTiles.size).coerceAtLeast(0)
        if (budget == 0 || candidateShowIds.isEmpty()) return emptyList()

        val out = ArrayList<ContinueTile>()
        for (showId in candidateShowIds) {
            if (out.size >= budget) break
            val tile = runCatching { resolveForShow(profileId, showId, unfinishedTitleKeys) }.getOrNull()
            if (tile != null) out += tile
        }
        return out
    }

    private fun allEpisodes(show: VodItem, season: VodItem): List<EpisodeRef>? {
        val out = mutableListOf<VodItem>()
        for (page in 1..MAX_PAGES) {
            val r = catalog.episodes(show, season, page) as? CatalogResult.Ok
                ?: return if (out.isEmpty()) null else out.map(::EpisodeRef)
            val known = out.mapTo(HashSet()) { it.id }
            out += r.value.items.filter { it.id !in known }
            if (!r.value.hasMore(out.size)) break
        }
        return out.map(::EpisodeRef)
    }

    private companion object {
        const val MAX_PAGES = 10
    }
}
