package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.profiles.FavoritesState
import io.github.ravindren_sm.openstream.profiles.ProfileRepository
import io.github.ravindren_sm.openstream.profiles.db.CatalogIndexDao
import io.github.ravindren_sm.openstream.profiles.db.CatalogTitleEntity

/**
 * Gathers the text the device already has for [SuggestionEngine]: the profile's recent searches, favorites and watch
 * history, the channel names (once the channel list has been read), and the local title index. No portal request.
 */
class SearchSources(
    private val repo: ProfileRepository,
    private val favorites: FavoritesState,
    private val index: CatalogIndexDao,
    private val channelNames: () -> List<String>,
) {
    suspend fun suggestions(
        profileId: Long,
        query: String,
        kids: KidsRules? = null,
        allowedCategoryIds: Set<String>? = null,
        hiddenCategoryIds: Set<String> = emptySet(),
    ): List<Suggestion> {
        val policy = ContentPolicy(kids = kids, allowedCategoryIds = allowedCategoryIds, hiddenCategoryIds = hiddenCategoryIds)
        val q = SearchRanking.normalize(query)
        val sources = mutableMapOf<SuggestionSource, List<String>>()
        val recent = if (profileId > 0) repo.recentSearches(profileId, 8) else emptyList()
        sources[SuggestionSource.RECENT] = if (kids == null) recent else recent.filter { kids.allowsText(it) }
        if (q.isNotEmpty()) {
            val favs = favorites.all.map { it.name }
            val watched = if (profileId > 0) repo.recentlyWatched(profileId, 40).map { it.title } else emptyList()
            sources[SuggestionSource.FAVORITE] = if (kids == null) favs else favs.filter { kids.allowsText(it) }
            sources[SuggestionSource.WATCHED] = if (kids == null) watched else watched.filter { kids.allowsText(it) }
            sources[SuggestionSource.CHANNEL] = if (kids == null) channelNames() else emptyList()      // a Kids profile has no Live TV
            if (q.length >= 2) sources[SuggestionSource.TITLE] = titlesFor(q, policy)
        }
        return SuggestionEngine.suggest(query, sources)
    }

    suspend fun suggestions(profileId: Long, query: String, policy: ContentPolicy): List<Suggestion> =
        suggestions(profileId, query, policy.kids, policy.allowedCategoryIds, policy.hiddenCategoryIds)

    private suspend fun titlesFor(q: String, policy: ContentPolicy): List<String> {
        val allowed = policy.allowedCategoryIds
        if (allowed != null && allowed.isEmpty()) return emptyList()
        val esc = q.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")
        val kids = policy.kids
        val hasFilter = allowed != null || policy.hiddenCategoryIds.isNotEmpty() || kids != null
        val fetchLimit = if (hasFilter) FILTERED_INDEX_SCAN_LIMIT else MAX_TITLE_ROWS
        val rows: List<CatalogTitleEntity> = index.match("$esc%", "% $esc%", fetchLimit)
        // Whole-name starts first, so the 60-row cut does not hide them behind word matches.
        return rows.filter { row ->
            policy.passesCategory(row.categoryId) &&
                (kids == null || kids.allows(row.name, row.age, row.genres, row.id))
        }.sortedBy { if (it.nameKey.startsWith(q)) 0 else 1 }.take(MAX_TITLE_ROWS).map { it.name }
    }

    private companion object {
        const val MAX_TITLE_ROWS = 60
        const val FILTERED_INDEX_SCAN_LIMIT = 5_000
    }
}
