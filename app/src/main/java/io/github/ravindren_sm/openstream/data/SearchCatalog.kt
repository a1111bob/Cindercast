package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.PortalText
import io.github.ravindren_sm.openstream.provider.VodItem

/** A deduplicated live channel from Search, grouping quality/backup copies under one card. */
class ChannelGroup(val key: String, val best: LiveChannel, val feeds: List<LiveChannel>) {
    val count: Int get() = feeds.size
}

/** A live or upcoming programme/game found in cached guides, with every channel carrying it. */
class ProgramHit(val title: String, val subtitle: String, val live: Boolean, val feeds: List<LiveChannel>)

/** What a search found, grouped for the screen. [channelsFailed] means the channel list could not be read (movies and shows still count). */
class SearchResults(
    val movies: List<TitleGroup>,
    val shows: List<TitleGroup>,
    val channels: List<LiveChannel>,
    val channelsFailed: Boolean = false,
    /** A line to show with the results, for example that only some matching categories were searched. */
    val note: String? = null,
    /** Nothing passed the filters, so these are the matches without them. */
    val relaxed: Boolean = false,
    val channelGroups: List<ChannelGroup> = SearchRanking.groupChannels(channels),
    val programs: List<ProgramHit> = emptyList(),
) {
    val isEmpty get() = movies.isEmpty() && shows.isEmpty() && channels.isEmpty() && programs.isEmpty()
}

/** Ordering and matching rules for search results. Plain Kotlin, tested without Android. */
object SearchRanking {
    const val MIN_QUERY = 2
    const val MAX_CHANNELS = 30

    private val WHITESPACE_REGEX = Regex("\\s+")
    private val TRAILING_TAG_REGEX = Regex("\\s*[(\\[][^)\\]]*[)\\]]\\s*$")

    /** The text as the viewer would compare it: HTML entities decoded, lower case, spaces collapsed. */
    fun normalize(text: String): String = PortalText.decodeEntities(text).lowercase().trim().replace(WHITESPACE_REGEX, " ")

    /** The exact title first, then titles that start with the query, then those containing it, then the rest (the portal matched them on other fields). Order within a group is kept. */
    fun rank(items: List<VodItem>, query: String, personal: Personalization? = null): List<VodItem> {
        val q = normalize(query)
        fun group(item: VodItem): Int {
            val name = normalize(item.name)
            // The exact title (ignoring a trailing "(Hindi)" or "[4K]" style tag) before longer names that start the same.
            val bare = name.replace(TRAILING_TAG_REGEX, "").trim()
            return when { name == q || bare == q -> 0; name.startsWith(q) -> 1; q in name -> 2; else -> 3 }
        }
        // Relevance first (starts with, contains, other); inside each group what the viewer watches comes first; then the portal's order.
        val scores = if (personal == null || personal.isEmpty) null else items.associateWith { personal.score(it) }
        return items.withIndex()
            .sortedWith(compareBy({ group(it.value) }, { -(scores?.get(it.value) ?: 0.0) }, { it.index }))
            .map { it.value }
    }

    /**
     * Whether the viewer can see why [item] matched [query]: every word of the query appears in its name, cast, director or
     * description. The portal also matches fields it does not send, which put unrelated titles among the results.
     */
    fun explains(item: VodItem, query: String): Boolean {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        if (words.isEmpty()) return true
        val name = normalize(item.name)
        val others = listOfNotNull(item.actors, item.director, item.description).joinToString(" ") { normalize(it) }
        // In the name a word may match anywhere ("leg" while typing "legend"); in people and the description it must begin a
        // word, so "lego" does not match the director López-Gallego.
        return words.all { it in name || startsAWord(others, it) }
    }

    /** True when [word] begins a word of [text] (both already normalized). */
    private fun startsAWord(text: String, word: String): Boolean =
        Regex("(^|[^\\p{L}\\p{N}])" + Regex.escape(word)).containsMatchIn(text)

    /** Where the query was found when it is not in the name ("Cast", "Director", "Description"), or null when the name shows it. */
    fun matchReason(item: VodItem, query: String): String? {
        val words = normalize(query).split(' ').filter { it.isNotEmpty() }
        fun has(t: String?) = t != null && normalize(t).let { n -> words.any { startsAWord(n, it) } }
        if (words.isEmpty() || words.all { it in normalize(item.name) }) return null
        return when { has(item.actors) -> "Cast"; has(item.director) -> "Director"; has(item.description) -> "Description"; else -> null }
    }

    /** Channels the portal found for [query]: its order is kept, but names starting with the text come first and the list is capped. */
    fun matchChannelsFromServer(found: List<LiveChannel>, query: String): List<LiveChannel> {
        val q = normalize(query)
        return found.distinctBy { it.id }.sortedBy { if (normalize(it.name).startsWith(q)) 0 else 1 }.take(MAX_CHANNELS)
    }

    /** Pre-normalized channel entry so repeated searches avoid decoding entities and running regexes across ~5,000 channels. */
    class NormalizedChannel(val channel: LiveChannel, val normalizedName: String, val numberInt: Int?)

    /** Channels whose name contains the query, or whose number equals it, name matches starting-with first; at most [MAX_CHANNELS]. */
    fun matchChannels(all: List<LiveChannel>, query: String): List<LiveChannel> =
        matchNormalizedChannels(all.map { NormalizedChannel(it, normalize(it.name), it.number.trim().toIntOrNull()) }, query)

    fun matchNormalizedChannels(all: List<NormalizedChannel>, query: String): List<LiveChannel> {
        val q = normalize(query)
        if (q.length < MIN_QUERY && q.toIntOrNull() == null) return emptyList()
        val byNumber = q.toIntOrNull()?.let { n -> all.filter { it.numberInt == n }.map { it.channel } }.orEmpty()
        val byName = all.filter { it.normalizedName.contains(q) }
            .sortedBy { if (it.normalizedName.startsWith(q)) 0 else 1 }      // stable: keeps the portal's order inside each group
            .map { it.channel }
        return (byNumber + byName).distinctBy { it.id }.take(MAX_CHANNELS)
    }

    /** Groups duplicate quality/backup copies of a channel under one card, picking the highest-quality feed first. */
    fun groupChannels(channels: List<LiveChannel>): List<ChannelGroup> {
        if (channels.isEmpty()) return emptyList()
        fun qualityRank(name: String): Int = when (ChannelNames.parse(PortalText.decodeEntities(name)).quality?.name?.uppercase()) {
            "4K", "UHD", "2160P" -> 4
            "FHD", "FULL HD", "1080P", "1080I" -> 3
            "HD", "720P" -> 2
            "SD", "576P", "480P" -> 1
            else -> 0
        }
        val grouped = LinkedHashMap<String, MutableList<LiveChannel>>()
        for (ch in channels) {
            val k = ChannelVersions.key(ch.name).ifEmpty { ch.id }
            grouped.getOrPut(k) { mutableListOf() }.add(ch)
        }
        return grouped.entries.map { (k, feeds) ->
            val ordered = feeds.sortedWith(compareByDescending<LiveChannel> { qualityRank(it.name) }.thenBy { it.number.toIntOrNull() ?: Int.MAX_VALUE })
            ChannelGroup(k, ordered.first(), ordered)
        }
    }
}

/** Debug-only observer of search steps: counts and which path was used, never the typed text. Set by the debug Application. */
object SearchHooks {
    @Volatile var onEvent: ((String) -> Unit)? = null
    internal fun event(text: String) { onEvent?.invoke(text) }
}

/**
 * Search over the portal: titles through the portal's own `search` parameter (a few pages), channels by filtering the
 * list of all channels, which is read once per portal and kept for the session. Blocking: call off the main thread.
 */
class SearchCatalog(private val session: PortalSession, private val maxPages: Int = 3) {
    @Volatile private var channelCache: List<LiveChannel>? = null
    @Volatile private var normalizedChannelCache: List<SearchRanking.NormalizedChannel>? = null
    /** Set once the portal has shown it ignores `search` on the channel list, so later searches skip that request. */
    @Volatile private var serverChannelSearchIgnored = false

    /**
     * Searches titles and channels (channels only when no filter is on, since channels have no category, genre or rating).
     *
     * Language and category filters: the portal is first asked once for all categories and the answer is narrowed here by
     * each title's `category_id`, so every matching category counts (asking one category per request could only cover a
     * few). Portals that do not send `category_id` are asked one category at a time, up to six. Genre and rating filters
     * are applied here to what the portal returns.
     *
     * When filters leave nothing but the text alone matches something, those unfiltered matches are returned with
     * [SearchResults.relaxed] set, so the viewer sees that the title exists and that the filters hid it.
     */
    fun search(query: String, filters: SearchFilters = SearchFilters(), categories: List<VodCategory> = emptyList(), policy: ContentPolicy = ContentPolicy(), personal: Personalization? = null, enrich: (List<VodItem>) -> List<VodItem> = { it }, cachedPrograms: (String) -> List<ProgramHit> = { emptyList() }): CatalogResult<SearchResults> {
        if (policy.allowedCategoryIds != null && policy.allowedCategoryIds.isEmpty()) {
            return CatalogResult.Ok(SearchResults(emptyList(), emptyList(), emptyList(), note = "No categories are allowed for this profile."))
        }
        val first = searchOnce(query, filters, categories, policy, personal, enrich, cachedPrograms)
        if (!filters.isActive) return first
        val r = (first as? CatalogResult.Ok)?.value ?: return first
        if (!(r.movies.isEmpty() && r.shows.isEmpty())) return first
        val loose = (searchOnce(query, SearchFilters(), categories, policy, personal, enrich, cachedPrograms) as? CatalogResult.Ok)?.value ?: return first
        if (loose.isEmpty) return first
        SearchHooks.event("relaxed movies=${loose.movies.size} shows=${loose.shows.size}")
        return CatalogResult.Ok(SearchResults(loose.movies, loose.shows, loose.channels, loose.channelsFailed, note = loose.note, relaxed = true, programs = loose.programs))
    }

    private fun searchOnce(query: String, filters: SearchFilters, categories: List<VodCategory>, policy: ContentPolicy, personal: Personalization?, enrich: (List<VodItem>) -> List<VodItem>, cachedPrograms: (String) -> List<ProgramHit>): CatalogResult<SearchResults> {
        val q = query.trim()
        val effectiveAllowed = policy.allowedCategoryIds?.minus(policy.hiddenCategoryIds)
        if (effectiveAllowed != null && effectiveAllowed.isEmpty()) {
            return CatalogResult.Ok(SearchResults(emptyList(), emptyList(), emptyList(), note = "No categories are allowed for this profile."))
        }
        val permittedCategories = categories.filter { policy.passesCategory(it.id) }
        if (categories.isNotEmpty() && permittedCategories.isEmpty()) {
            return CatalogResult.Ok(SearchResults(emptyList(), emptyList(), emptyList(), note = "No category matches the language and category choices."))
        }
        if (filters.categoryIds.isNotEmpty() && effectiveAllowed != null && (filters.categoryIds intersect effectiveAllowed).isEmpty()) {
            return CatalogResult.Ok(SearchResults(emptyList(), emptyList(), emptyList(), note = "No category matches the language and category choices."))
        }
        if (filters.categoryIds.isNotEmpty() && filters.categoryIds.all { it in policy.hiddenCategoryIds }) {
            return CatalogResult.Ok(SearchResults(emptyList(), emptyList(), emptyList(), note = "No category matches the language and category choices."))
        }
        val plan = if (effectiveAllowed != null) {
            val targetCategoryIds = if (filters.categoryIds.isNotEmpty()) filters.categoryIds intersect effectiveAllowed else effectiveAllowed
            val planCategories = if (permittedCategories.isNotEmpty()) permittedCategories else targetCategoryIds.map { VodCategory(it, "") }
            FilterRules.plan(planCategories, filters.copy(categoryIds = targetCategoryIds))
        } else {
            FilterRules.plan(permittedCategories, filters)
        }
        if (plan.none) return CatalogResult.Ok(SearchResults(emptyList(), emptyList(), emptyList(), note = "No category matches the language and category choices."))
        val titles = mutableListOf<VodItem>()
        val resolvedCategory = HashMap<String, String>()
        val hinted = HashSet<String>()                    // ids of titles from a category whose name mentions English subtitles
        val subsCategories = permittedCategories.filter { FilterRules.mentionsEnglishSubtitles(it.title) }.mapTo(HashSet()) { it.id }
        var note: String? = null
        var truncated = false                             // the portal had more pages than were read

        /** Reads up to [pages] pages for [category] into [titles]: null if not connected, false if the first request failed. */
        fun read(category: String, pages: Int, onPage: (VodItem) -> Unit = {}): Boolean? {
            var fetched = 0
            val known = titles.mapTo(HashSet()) { it.id }
            for (page in 1..pages) {
                var parsed: io.github.ravindren_sm.openstream.provider.VodPage? = null
                val result = session.withSession { m -> m.call { c -> val (r, p) = c.vodSearch(q, page, category); parsed = p; r } } ?: return null
                val p = parsed
                if (!result.ok || p == null) return page > 1                // keep what was read after page 1
                p.items.forEach { item ->
                    if (category != "*" && item.categoryId == null) resolvedCategory.putIfAbsent(item.id, category)
                }
                titles += p.items.filter { known.add(it.id) }
                p.items.forEach(onPage)
                fetched += p.items.size
                if (!p.hasMore(fetched)) return true
                if (page == pages) truncated = true
            }
            return true
        }

        if (filters.scope != SearchScope.LIVE) {
            if (plan.ids == null) {
                when (read("*", maxPages)) { null -> return CatalogResult.Failed(LiveCatalog.NOT_CONNECTED); false -> return CatalogResult.Failed(NO_RESULTS); true -> Unit }
                titles.retainAll { policy.passesCategory(it.categoryId) }
            } else {
                // One global search, narrowed by category here.
                when (read("*", GLOBAL_PAGES)) { null -> return CatalogResult.Failed(LiveCatalog.NOT_CONNECTED); false -> return CatalogResult.Failed(NO_RESULTS); true -> Unit }
                val carriesCategory = titles.isNotEmpty() && titles.all { it.categoryId != null }
                if (carriesCategory || titles.isEmpty()) {
                    titles.retainAll { it.categoryId in plan.allIds && policy.passesCategory(it.categoryId) }
                    titles.forEach { if (it.categoryId in subsCategories) hinted += it.id }
                    if (truncated) note = "The portal found more matches than were read; type more of the name to narrow it."
                    SearchHooks.event("filtered globally categories=${plan.allIds.size}")
                } else {
                    // This portal does not say which category a title is in: ask the matching categories one at a time.
                    titles.clear()
                    for (category in plan.ids) {
                        if (!policy.passesCategory(category)) continue
                        val mentionsSubs = category in subsCategories
                        if (read(category, 2) { if (mentionsSubs) hinted += it.id } == null) return CatalogResult.Failed(LiveCatalog.NOT_CONNECTED)
                    }
                    if (plan.capped) note = "Searched the first ${plan.ids.size} of ${plan.matching} matching categories."
                }
            }
        }
        fun matchesQuality(name: String, q: String?): Boolean = when (q) {
            null -> true
            "4K" -> Regex("(?i)\\b(4K|UHD|2160[pi]?)\\b").containsMatchIn(name)
            "FHD" -> Regex("(?i)\\b(FHD|FULL\\s?HD|1080[pi]?)\\b").containsMatchIn(name)
            "HD" -> Regex("(?i)\\b(HD|720p?)\\b").containsMatchIn(name)
            else -> true
        }
        // The profile's rating floor applies unless the viewer chose a rating filter for this search.
        val enriched = enrich(titles).filter { SearchRanking.explains(it, q) }
        val kept = enriched.filter {
            val effectiveCatId = it.categoryId ?: resolvedCategory[it.id]
            FilterRules.passes(it, filters, categoryHint = it.id in hinted) &&
                policy.passesAudience(it) &&
                policy.passesCategory(effectiveCatId) &&
                (filters.minRating != null || policy.passes(it.shownRating?.value)) &&
                matchesQuality(it.name, filters.quality)
        }
        val ranked = SearchRanking.rank(kept, q, personal)
        val vodOnlyFilters = filters.genres.isNotEmpty() || filters.categoryIds.isNotEmpty() || filters.minRating != null || filters.minRottenTomatoes != null || filters.englishSubtitles
        val allowLive = !policy.isKids && (filters.scope == SearchScope.ALL || filters.scope == SearchScope.LIVE) && !vodOnlyFilters
        val (rawChannels, failed) = if (allowLive) findChannels(q) else emptyList<LiveChannel>() to false
        val channels = rawChannels.filter { ch ->
            matchesQuality(ch.name, filters.quality) &&
                (filters.languages.isEmpty() || FilterRules.languagesIn(ch.name).any { it in filters.languages })
        }
        val programs = if (allowLive) cachedPrograms(q) else emptyList()
        val movies = if (filters.scope == SearchScope.ALL || filters.scope == SearchScope.MOVIES) TitleMerge.group(ranked.filter { !it.isSeries }) else emptyList()
        val shows = if (filters.scope == SearchScope.ALL || filters.scope == SearchScope.SHOWS) TitleMerge.group(ranked.filter { it.isSeries }) else emptyList()
        SearchHooks.event("titles=${titles.size} kept=${kept.size} movies=${movies.size} shows=${shows.size} channels=${channels.size} programs=${programs.size} channelsFailed=$failed")
        return CatalogResult.Ok(SearchResults(movies = movies, shows = shows, channels = channels, channelsFailed = failed, note = note, programs = programs))
    }

    /**
     * Channels for [q]: first the portal's own `search` on the channel list (small answers). It is trusted only if it
     * answers with nothing, or with at least one channel whose name contains the text; a list that ignores the
     * parameter looks like the first page of everything. Otherwise the full channel list is filtered on the device.
     * Returns the channels and whether searching them failed altogether.
     */
    private fun findChannels(q: String): Pair<List<LiveChannel>, Boolean> {
        var page1: io.github.ravindren_sm.openstream.provider.LiveChannelPage? = null
        val first = if (serverChannelSearchIgnored) null else session.withSession { m -> m.call { c -> val (r, p) = c.channelsSearch(q, 1); page1 = p; r } }
        val p1 = page1
        if (first != null && first.ok && p1 != null) {
            val needle = SearchRanking.normalize(q)
            val honoured = p1.items.isEmpty() || p1.items.any { SearchRanking.normalize(it.name).contains(needle) }
            if (honoured) {
                val found = p1.items.toMutableList()
                if (p1.hasMore(found.size)) {
                    var p2: io.github.ravindren_sm.openstream.provider.LiveChannelPage? = null
                    val second = session.withSession { m -> m.call { c -> val (r, p) = c.channelsSearch(q, 2); p2 = p; r } }
                    if (second != null && second.ok) p2?.let { page -> found += page.items.filter { n -> found.none { it.id == n.id } } }
                }
                SearchHooks.event("channels path=server total=${p1.totalItems}")
                return SearchRanking.matchChannelsFromServer(found, q) to false
            }
            serverChannelSearchIgnored = true
            SearchHooks.event("channels path=server-ignored total=${p1.totalItems}")
        } else if (!serverChannelSearchIgnored) SearchHooks.event("channels path=server-failed")
        val all = allNormalizedChannels()
        SearchHooks.event("channels path=client all=${all?.size ?: -1}")
        return if (all == null) emptyList<LiveChannel>() to true else SearchRanking.matchNormalizedChannels(all, q) to false
    }


    /** The channel names read so far (empty until the channel list has been downloaded). */
    fun cachedChannelNames(): List<String> = channelCache?.map { it.name }.orEmpty()

    /** The other quality versions of [current] (see [ChannelVersions]); null if the channel list could not be read. Blocking. */
    fun versionsOf(current: LiveChannel): List<LiveChannel>? = allChannels()?.let { ChannelVersions.of(current, it) }

    /** Reads the channel list ahead of the first search so channel names can be suggested. Blocking. */
    fun warmChannels() { allChannels() }

    /** All channels, from the cache or one request; null if they could not be read (the next search tries again). */
    private fun allChannels(): List<LiveChannel>? {
        channelCache?.let { return it }
        var parsed: List<LiveChannel>? = null
        val result = session.withSession { m -> m.call { c -> val (r, l) = c.allChannels(); parsed = l; r } } ?: return null
        SearchHooks.event("all channels: " + result.summary.joinToString("; "))   // a count or a short reason, never content
        return parsed?.takeIf { result.ok }?.also { list ->
            channelCache = list
            normalizedChannelCache = list.map { SearchRanking.NormalizedChannel(it, SearchRanking.normalize(it.name), it.number.trim().toIntOrNull()) }
        }
    }

    private fun allNormalizedChannels(): List<SearchRanking.NormalizedChannel>? {
        normalizedChannelCache?.let { return it }
        allChannels()
        return normalizedChannelCache
    }

    companion object {
        const val NO_RESULTS = "The portal did not answer the search."
        /** Pages of the global answer read when a language or category filter is on (the portal sends about 14 per page). */
        const val GLOBAL_PAGES = 6
    }
}
