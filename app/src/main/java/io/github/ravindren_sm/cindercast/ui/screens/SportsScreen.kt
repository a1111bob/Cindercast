package io.github.ravindren_sm.cindercast.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.CatalogResult
import io.github.ravindren_sm.cindercast.data.GameGroup
import io.github.ravindren_sm.cindercast.data.GameGroups
import io.github.ravindren_sm.cindercast.data.GamesSearch
import io.github.ravindren_sm.cindercast.data.GuideLoader
import io.github.ravindren_sm.cindercast.data.League
import io.github.ravindren_sm.cindercast.data.Leagues
import io.github.ravindren_sm.cindercast.data.LiveCatalog
import io.github.ravindren_sm.cindercast.data.LivePlayback
import io.github.ravindren_sm.cindercast.data.PagedChannels
import io.github.ravindren_sm.cindercast.data.SportsLogic
import io.github.ravindren_sm.cindercast.data.SportsReminderLogic
import io.github.ravindren_sm.cindercast.data.VodCategory
import io.github.ravindren_sm.cindercast.data.VodKind
import io.github.ravindren_sm.cindercast.provider.EpgProgramme
import io.github.ravindren_sm.cindercast.provider.LiveChannel
import io.github.ravindren_sm.cindercast.provider.LiveGenre
import io.github.ravindren_sm.cindercast.provider.PortalText
import io.github.ravindren_sm.cindercast.ui.components.ChannelPreview
import io.github.ravindren_sm.cindercast.ui.components.FocusVariant
import io.github.ravindren_sm.cindercast.ui.components.OsFocusable
import io.github.ravindren_sm.cindercast.ui.components.onMenuKey
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.enterAt
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** One line of the Sports rail. */
sealed interface SportsEntry {
    val label: String
    /** A league's games (found in the channel guides by the games search). */
    data class Games(val league: League) : SportsEntry { override val label get() = league.label }
    /** A live channel group about sport. */
    data class Live(val genre: LiveGenre) : SportsEntry { override val label: String = PortalText.decodeEntities(genre.title) }
    /** An on-demand category about sport; Select opens it in Movies or Shows. */
    data class OnDemand(val kind: VodKind, val category: VodCategory) : SportsEntry { override val label: String = PortalText.decodeEntities(category.title) }
}

/** What the Sports tab keeps while the viewer is elsewhere (held by the app shell, like the Live TV state). */
class SportsState(private val catalog: LiveCatalog, loader: GuideLoader, saveGames: (String) -> Unit = {}) {
    var selected: Int by mutableIntStateOf(0)
        private set
    var channels: PagedChannels by mutableStateOf(PagedChannels { CatalogResult.Failed(LiveCatalog.NOT_CONNECTED) })
        private set
    /** One search of the channel guides finds the games of every league. */
    val games = GamesSearch(catalog, loader, save = saveGames)
    val railState = LazyListState()
    val listState = LazyListState()
    /** The game whose channels are on screen (a [GameGroup] key), or null for the list of games. */
    var openGame: String? by mutableStateOf(null)
    val feedState = LazyListState()

    /** The NFL team channels, one per team (quality copies dropped), by name; empty until [loadTeamChannels] has run. */
    var teamChannels: List<LiveChannel> by mutableStateOf(emptyList())
        private set
    private var teamChannelsLoaded = false

    /**
     * Reads the team channels once per app run: every channel of the groups named NFL ("SPORTS | NFL"), or, with no such group,
     * the portal's name search for "NFL". A few page requests; blocks, so call it from a background coroutine.
     */
    fun loadTeamChannels(genres: List<LiveGenre>) {
        if (teamChannelsLoaded) return
        /** Every page of one listing, or null when a page could not be read. */
        fun readAll(fetch: (Int) -> CatalogResult<io.github.ravindren_sm.cindercast.provider.LiveChannelPage>): List<LiveChannel>? {
            val out = ArrayList<LiveChannel>()
            for (page in 1..20) {
                when (val r = fetch(page)) {
                    is CatalogResult.Ok -> { out += r.value.items; if (!r.value.hasMore(out.size) || r.value.items.isEmpty()) break }
                    is CatalogResult.Failed -> return null
                }
            }
            return out
        }
        val groups = genres.filter { it.id != LiveCatalog.ALL_ID && SportsLogic.isNflChannel(it.title) }
        val lists = if (groups.isNotEmpty()) groups.map { g -> readAll { p -> catalog.channels(g.id, p) } } else listOf(readAll { p -> catalog.search("NFL", p) })
        teamChannels = lists.filterNotNull().flatten().filter { SportsLogic.isTeamChannel(it.name) }
            .distinctBy { SportsLogic.channelKey(it.name) }
            .sortedBy { SportsLogic.channelKey(it.name) }
        // A failed read (no connection yet) is tried again the next time the tab is shown.
        teamChannelsLoaded = lists.none { it == null }
    }

    /** Shows rail entry [index]: a live group's channels, or a league's games. On-demand entries are opened by the shell. */
    fun select(index: Int, entry: SportsEntry) {
        selected = index
        openGame = null
        if (entry is SportsEntry.Live) channels = PagedChannels { page -> catalog.channels(entry.genre.id, page) }
        listState.requestScrollToItem(0)
    }
}

/** The rail: each league's games, then the live sports groups, then the on-demand sports categories (movies, then shows). */
fun sportsEntries(genres: List<LiveGenre>, movieCategories: List<VodCategory>, showCategories: List<VodCategory>): List<SportsEntry> =
    League.entries.map<League, SportsEntry> { SportsEntry.Games(it) } +
        genres.filter { it.id != LiveCatalog.ALL_ID && SportsLogic.isSports(it.title) }.map { SportsEntry.Live(it) } +
        movieCategories.filter { SportsLogic.isSports(it.title) }.map { SportsEntry.OnDemand(VodKind.MOVIES, it) } +
        showCategories.filter { SportsLogic.isSports(it.title) }.map { SportsEntry.OnDemand(VodKind.SHOWS, it) }

fun sportsRailFocusId(i: Int) = "sports-rail-$i"
fun sportsRowFocusId(i: Int) = "sports-row-$i"
const val SPORTS_MORE_ID = "sports-nfl-more"

/**
 * Sports: the live sports groups with what is on now and next on each channel, league game searches across guides
 * (with Menu-key reminder toggles and bell badges on upcoming games), and the on-demand sports categories.
 */
@Composable
fun SportsScreen(
    state: SportsState,
    entries: List<SportsEntry>,
    /** Every live group the viewer may see (not only the sports ones): the networks carrying most NFL games sit in general groups. */
    allGenres: List<LiveGenre>,
    loading: Boolean,
    loader: GuideLoader,
    /** Resolves a channel to a stream for the preview inset. */
    playback: LivePlayback,
    connected: Boolean,
    memory: FocusMemory,
    onOpenChannel: (channels: List<LiveChannel>, index: Int) -> Unit,
    onOpenGameChannel: ((channels: List<LiveChannel>, index: Int) -> Unit)? = null,
    onOpenOnDemand: (SportsEntry.OnDemand) -> Unit,
    reminderIds: Set<String> = emptySet(),
    onToggleReminder: (LiveChannel, EpgProgramme) -> Unit = { _, _ -> },
    hiddenCategoryIds: Set<String> = emptySet(),
    modifier: Modifier = Modifier,
) {
    var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); nowSec = System.currentTimeMillis() / 1000 } }

    val visibleEntries = remember(entries, hiddenCategoryIds) {
        if (hiddenCategoryIds.isEmpty()) entries
        else entries.filterNot { e ->
            (e is SportsEntry.Live && e.genre.id in hiddenCategoryIds) ||
                (e is SportsEntry.OnDemand && e.category.id in hiddenCategoryIds)
        }
    }
    val visibleGenres = remember(allGenres, hiddenCategoryIds) {
        if (hiddenCategoryIds.isEmpty()) allGenres else allGenres.filterNot { it.id in hiddenCategoryIds }
    }
    val entry = visibleEntries.getOrNull(state.selected) ?: SportsEntry.Games(League.NFL)

    Row(
        modifier.fillMaxSize()
            // Down from the tab bar lands on the rail entry being shown.
            .enterAt(memory, setOf(FocusDirection.Down, FocusDirection.Right)) { sportsRailFocusId(state.selected) }
            .padding(horizontal = Spacing.SafeHorizontal, vertical = Spacing.S2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.S4),
    ) {
        Column(Modifier.width(440.dp).fillMaxHeight()) {
            if (visibleEntries.size <= 1 && loading) Text(if (connected) "Loading sports groups…" else "Waiting for the portal connection…", style = Tokens.BodyLarge, color = Tokens.TextSecondary)
            LazyColumn(
                state = state.railState, verticalArrangement = Arrangement.spacedBy(Spacing.S1),
                modifier = Modifier.enterAt(memory) { sportsRailFocusId(state.selected) },
            ) {
                itemsIndexed(visibleEntries, key = { i, e -> "$i:${e.label}" }, contentType = { _, _ -> "sports-entry" }) { i, e ->
                    val prev = visibleEntries.getOrNull(i - 1)
                    // Section headings where the kind of entry changes.
                    val heading = when {
                        e is SportsEntry.Games && prev == null -> "Games in the guide"
                        e is SportsEntry.Live && prev !is SportsEntry.Live -> "Live channels"
                        e is SportsEntry.OnDemand && prev !is SportsEntry.OnDemand -> "On demand"
                        else -> null
                    }
                    Column {
                        heading?.let { Text(it, style = Tokens.Body, color = Tokens.TextSecondary, modifier = Modifier.padding(top = Spacing.S2, bottom = Spacing.S1, start = Spacing.S2)) }
                        OsFocusable(
                            id = sportsRailFocusId(i), memory = memory, variant = FocusVariant.ROW, modifier = Modifier.fillMaxWidth(),
                            onSelect = { if (e is SportsEntry.OnDemand) onOpenOnDemand(e) else state.select(i, e) },
                        ) { _ ->
                            // Games found for a league (or, with none, how many shows), so the rail says where something is on.
                            val found = if (e is SportsEntry.Games) remember(state.games.listings, nowSec) { Leagues.forLeague(state.games.current(nowSec), e.league) } else emptyList()
                            val gameCount = if (e is SportsEntry.Games && e.league == League.NFL) remember(found) { GameGroups.group(found).size } else found.count { it.game }
                            val countText = when { gameCount > 0 -> "  ·  $gameCount"; found.isNotEmpty() -> "  ·  ${found.size} shows"; else -> "" }
                            Text(
                                e.label + if (e is SportsEntry.OnDemand) "  ›" else countText, style = Tokens.BodyLarge, maxLines = 1,
                                color = if (i == state.selected) Tokens.AccentPrimary else Tokens.TextPrimary,
                                modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1 + 4.dp),
                            )
                        }
                    }
                }
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight()) {
            when (entry) {
                is SportsEntry.Games -> GamesPane(
                    entry.league, state, visibleGenres, connected, nowSec, memory, playback,
                    reminderIds, onToggleReminder, onOpenChannel, onOpenGameChannel ?: onOpenChannel,
                )
                is SportsEntry.Live -> LivePane(state, loader, playback, nowSec, memory, onOpenChannel)
                is SportsEntry.OnDemand -> Unit
            }
        }
    }
}

@Composable
private fun ColumnScope.LivePane(state: SportsState, loader: GuideLoader, playback: LivePlayback, nowSec: Long, memory: FocusMemory, onOpenChannel: (List<LiveChannel>, Int) -> Unit) {
    val paged = state.channels
    val listState = state.listState
    LaunchedEffect(paged) {
        if (paged.items.isEmpty() && !paged.exhausted) withContext(Dispatchers.IO) { paged.loadNext() }
        snapshotFlow { (listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) to paged.items.size }.collect { (last, loaded) ->
            if (loaded > 0 && last >= loaded - 4 && !paged.exhausted && paged.error == null) withContext(Dispatchers.IO) { paged.loadNext() }
        }
    }
    // The channel under focus, shown live in the inset beside the list.
    var previewed: LiveChannel? by remember(paged) { mutableStateOf(null) }
    // Which channels of this group have a guide: when the first several have none, say so once instead of on every row.
    val hasGuide = remember(paged) { androidx.compose.runtime.mutableStateMapOf<String, Boolean>() }
    val noGuideAtAll = hasGuide.size >= 6 && hasGuide.values.none { it }
    Text(paged.total?.let { "%,d channels · what is on now and next".format(it) } ?: " ", style = Tokens.Body, color = Tokens.TextSecondary, modifier = Modifier.padding(bottom = Spacing.S1))
    if (noGuideAtAll) Text(
        "The provider gives no programme guide for these channels, so what is showing is not known. Channels named like this are usually " +
            "numbered slots the provider fills with a match only while one is on, and the name does not say which. Open one to see; " +
            "Up and Down step to the next.",
        style = Tokens.Body, color = Tokens.StatusWarning, modifier = Modifier.padding(bottom = Spacing.S1),
    )
    when {
        paged.items.isEmpty() && paged.error != null -> Text(paged.error!!, style = Tokens.BodyLarge, color = Tokens.StatusError)
        paged.items.isEmpty() && paged.exhausted -> Text("No channels in this group.", style = Tokens.BodyLarge, color = Tokens.TextSecondary)
        paged.items.isEmpty() -> Text("Loading channels…", style = Tokens.BodyLarge, color = Tokens.TextSecondary)
        else -> Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Spacing.S3)) {
            LazyColumn(
                state = listState, verticalArrangement = Arrangement.spacedBy(Spacing.S1),
                modifier = Modifier.weight(1f).fillMaxHeight().enterAt(memory) { sportsRowFocusId(listState.firstVisibleItemIndex) },
            ) {
                itemsIndexed(paged.items, key = { _, c -> c.id }, contentType = { _, _ -> "sports-ch" }) { i, ch ->
                    ChannelGuideRow(
                        sportsRowFocusId(i), ch, loader, nowSec, memory, onGuide = { has -> hasGuide[ch.id] = has }, quietWhenEmpty = noGuideAtAll,
                        onFocusChange = { f -> if (f) previewed = ch else if (previewed?.id == ch.id) previewed = null },
                    ) { onOpenChannel(paged.items, i) }
                }
            }
            // The empty space beside the list: a small muted live picture of the channel under focus.
            Column(Modifier.width(PREVIEW_WIDTH).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Spacing.S1)) {
                ChannelPreview(previewed, playback)
                Text(
                    if (previewed != null) "Live picture, no sound. Select opens the channel full screen." else "Move to a channel to see what it shows.",
                    style = Tokens.Body, color = Tokens.TextSecondary,
                )
            }
        }
    }
}

@Composable
private fun ColumnScope.GamesPane(
    league: League,
    state: SportsState,
    allGenres: List<LiveGenre>,
    connected: Boolean,
    nowSec: Long,
    memory: FocusMemory,
    playback: LivePlayback,
    reminderIds: Set<String>,
    onToggleReminder: (LiveChannel, EpgProgramme) -> Unit,
    onOpenChannel: (List<LiveChannel>, Int) -> Unit,
    onOpenGameChannel: (List<LiveChannel>, Int) -> Unit,
) {
    val search = state.games
    var more by remember { mutableIntStateOf(0) }
    val context = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(connected, allGenres.size) {
        if (connected && allGenres.isNotEmpty() && (search.running || search.due())) withContext(Dispatchers.IO) { search.refresh(allGenres) }
    }
    LaunchedEffect(more) {
        if (more > 0 && connected && allGenres.isNotEmpty()) withContext(Dispatchers.IO) { search.extend(allGenres) }
    }
    val updated = if (search.finishedAt > 0) "Updated ${dayAndTime(context, search.finishedAt / 1000, nowSec)}" else ""
    val status = when {
        (search.stale(nowSec) || search.progressive) && !connected -> "Waiting for portal connection…"
        search.stale(nowSec) || search.progressive -> "Checking guides (${search.checked} of ${search.queued})"
        search.running -> if (updated.isNotEmpty()) "$updated (refreshing ${search.checked} of ${search.queued})" else "Refreshing (${search.checked} of ${search.queued})"
        updated.isNotEmpty() -> updated
        else -> "Sports guide ready"
    }
    Text(status, style = Tokens.Body, color = Tokens.TextSecondary, maxLines = 2, modifier = Modifier.padding(bottom = Spacing.S1))
    val list = remember(search.listings, nowSec, league) { Leagues.forLeague(search.current(nowSec), league) }
    // NFL: one row per game, however many channels carry it; the game's page lists them.
    val games = remember(list, league) { if (league == League.NFL) GameGroups.group(list) else emptyList() }
    val singles = if (league == League.NFL) list.filter { !it.game } else list
    val rows: List<GamesRow> = games.map { GamesRow.Game(it) } + singles.map { GamesRow.Single(it) }
    val channels = rows.map { it.listing.channel }
    LaunchedEffect(league, connected, allGenres.size) {
        if (league == League.NFL && connected && allGenres.isNotEmpty()) withContext(Dispatchers.IO) { state.loadTeamChannels(allGenres) }
    }
    val teams = if (league == League.NFL) state.teamChannels else emptyList()
    var previewed: LiveChannel? by remember(league) { mutableStateOf(null) }
    val scope = rememberCoroutineScope()
    val open = games.firstOrNull { it.key == state.openGame }
    if (open != null) {
        GamePage(open, teams, state, nowSec, memory, playback, reminderIds, onToggleReminder, onOpenGameChannel) {
            val row = games.indexOfFirst { it.key == open.key }.coerceAtLeast(0)
            state.openGame = null
            scope.launch { androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { }; memory.tryFocus(sportsRowFocusId(row)) }
        }
        return
    }
    LaunchedEffect(list.size, league) {
        if (memory.focusedId?.startsWith("sports-row-") != true) state.listState.scrollToItem(0)
    }
    if (list.isEmpty() && search.finishedAt > 0L && !search.running) Text("No ${league.label} games in the guide right now.", style = Tokens.BodyLarge, color = Tokens.TextPrimary, modifier = Modifier.padding(bottom = Spacing.S2))
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Spacing.S3)) {
    LazyColumn(
        state = state.listState, verticalArrangement = Arrangement.spacedBy(Spacing.S1),
        modifier = Modifier.weight(1f).fillMaxHeight().enterAt(memory) { if (rows.isEmpty() && teams.isEmpty()) SPORTS_MORE_ID else sportsRowFocusId(state.listState.firstVisibleItemIndex.coerceAtMost(rows.size + teams.size - 1)) },
    ) {
        itemsIndexed(rows, key = { _, r -> r.key }, contentType = { _, _ -> "sports-game" }) { i, r ->
            val l = r.listing
            val game = (r as? GamesRow.Game)?.game
            val isGame = game != null || l.game
            val heading = when {
                i == 0 && isGame -> "Games"
                !isGame && (i == 0 || rows[i - 1] is GamesRow.Game || rows[i - 1].listing.game) -> if (rows.any { it is GamesRow.Game || it.listing.game }) "${league.label} shows" else "No games in the guide yet · ${league.label} shows"
                else -> null
            }
            val p = l.programme
            val hasReminder = p != null && SportsReminderLogic.reminderId(l.channel.id, p.startSec) in reminderIds
            val canRemind = p != null && (p.startSec > nowSec || hasReminder)
            Column {
            heading?.let { Text(it, style = Tokens.TitleMedium, color = Tokens.TextPrimary, modifier = Modifier.padding(top = if (i == 0) 0.dp else Spacing.S2, bottom = Spacing.S1)) }
            OsFocusable(
                id = sportsRowFocusId(i), memory = memory, variant = FocusVariant.ROW,
                modifier = Modifier.fillMaxWidth().onMenuKey {
                    if (canRemind && p != null) onToggleReminder(l.channel, p)
                },
                onSelect = {
                    if (game == null) onOpenChannel(channels, i) else {
                        state.openGame = game.key
                        state.feedState.requestScrollToItem(0)
                        scope.launch { androidx.compose.runtime.withFrameNanos { }; androidx.compose.runtime.withFrameNanos { }; memory.tryFocus(sportsRowFocusId(0)) }
                    }
                },
                onFocusChange = { f -> if (f) previewed = l.channel else if (previewed?.id == l.channel.id) previewed = null },
            ) { _ ->
                val live = game?.live ?: l.live
                val whenText = when {
                    p == null -> ""
                    live -> "Live now · until ${timeText(context, game?.stopSec ?: p.stopSec)}"
                    else -> "Starts ${timeText(context, game?.startSec ?: p.startSec)}"
                }
                val title = game?.title ?: p?.let { PortalText.decodeEntities(it.name) } ?: "Nothing listed right now"
                Row(Modifier.fillMaxWidth().height(96.dp).padding(horizontal = Spacing.S2), verticalAlignment = Alignment.CenterVertically) {
                    if (game == null) Column(Modifier.width(300.dp)) {
                        Text(l.channel.number, style = Tokens.Mono, color = Tokens.TextSecondary, maxLines = 1)
                        Text(PortalText.decodeEntities(l.channel.name), style = Tokens.BodyLarge, color = Tokens.TextPrimary, maxLines = 1)
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.S1)) {
                            Text(title, style = Tokens.BodyLarge, color = Tokens.TextPrimary, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                            if (hasReminder) {
                                Text("🔔", style = Tokens.BodyLarge, color = Tokens.StatusWarning, maxLines = 1)
                            }
                        }
                        Text(whenText, style = Tokens.Body, color = if (live) Tokens.AccentPrimary else Tokens.TextSecondary, maxLines = 1)
                    }
                    if (game != null) {
                        val count = game.feeds.size + ownChannels(game, teams).size
                        Text(if (count == 1) "1 channel  ›" else "$count channels  ›", style = Tokens.BodyLarge, color = Tokens.TextSecondary, maxLines = 1)
                    }
                }
            }
            }
        }
        itemsIndexed(teams, key = { _, c -> "team:${c.id}" }, contentType = { _, _ -> "sports-team" }) { j, ch ->
            val i = rows.size + j
            Column {
                if (j == 0) {
                    Text("Team channels", style = Tokens.TitleMedium, color = Tokens.TextPrimary, modifier = Modifier.padding(top = if (i == 0) 0.dp else Spacing.S2))
                    Text(
                        "The provider gives these no guide, so a game on one is not listed above. Move down the list: the picture on the right shows which have a game on.",
                        style = Tokens.Body, color = Tokens.TextSecondary, modifier = Modifier.padding(bottom = Spacing.S1),
                    )
                }
                OsFocusable(
                    id = sportsRowFocusId(i), memory = memory, variant = FocusVariant.ROW, modifier = Modifier.fillMaxWidth(), onSelect = { onOpenChannel(teams, j) },
                    onFocusChange = { f -> if (f) previewed = ch else if (previewed?.id == ch.id) previewed = null },
                ) { _ ->
                    Row(Modifier.fillMaxWidth().height(72.dp).padding(horizontal = Spacing.S2), verticalAlignment = Alignment.CenterVertically) {
                        Text(ch.number, style = Tokens.Mono, color = Tokens.TextSecondary, maxLines = 1, modifier = Modifier.width(120.dp))
                        Text(PortalText.decodeEntities(ch.name), style = Tokens.BodyLarge, color = Tokens.TextPrimary, maxLines = 1)
                    }
                }
            }
        }
        if (search.finishedAt > 0L && !search.running && !search.extended) item(key = "more") {
            Box(Modifier.padding(top = Spacing.S2)) {
                OsFocusable(id = SPORTS_MORE_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = { more++ }) { _ ->
                    Text("Check more channels (the other sports groups, slower)", style = Tokens.Body, color = Tokens.TextPrimary,
                        modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1))
                }
            }
        }
    }
    // The empty space beside the list: a small muted live picture of the channel under focus.
    Column(Modifier.width(PREVIEW_WIDTH).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Spacing.S1)) {
        ChannelPreview(previewed, playback)
        Text(
            if (previewed != null) "Live picture, no sound. Select opens the channel · Menu sets reminder." else "Move to a game to see what the channel shows.",
            style = Tokens.Body, color = Tokens.TextSecondary,
        )
    }
    }
}

/** A row of the games list: a game on one or more channels, or a single listing. */
private sealed interface GamesRow {
    val listing: SportsLogic.NflListing
    val key: String
    class Game(val game: GameGroup) : GamesRow { override val listing get() = game.feeds.first(); override val key get() = "game:${game.key}" }
    class Single(override val listing: SportsLogic.NflListing) : GamesRow { override val key get() = "${listing.channel.id}:${listing.programme?.startSec}" }
}

/** The two teams' own channels that the guide did not already list for [game]. */
private fun ownChannels(game: GameGroup, teamChannels: List<LiveChannel>): List<LiveChannel> =
    teamChannels.filter { c -> SportsLogic.teamsIn(c.name).any { it in game.teams } && game.feeds.none { it.channel.id == c.id } }

/**
 * The channels carrying one game, then the two teams' own channels. Up and Down in the player step through this list.
 * Back returns to the games.
 */
@Composable
private fun ColumnScope.GamePage(
    game: GameGroup,
    teamChannels: List<LiveChannel>,
    state: SportsState,
    nowSec: Long,
    memory: FocusMemory,
    playback: LivePlayback,
    reminderIds: Set<String>,
    onToggleReminder: (LiveChannel, EpgProgramme) -> Unit,
    onOpenChannel: (List<LiveChannel>, Int) -> Unit,
    onBack: () -> Unit,
) {
    androidx.activity.compose.BackHandler { onBack() }
    val own = ownChannels(game, teamChannels)
    val channels = game.feeds.map { it.channel } + own
    var previewed: LiveChannel? by remember(game.key) { mutableStateOf(null) }
    Text(game.title, style = Tokens.TitleMedium, color = Tokens.TextPrimary, maxLines = 1)
    Text("Choose a channel. Back returns to the games.", style = Tokens.Body, color = Tokens.TextSecondary, modifier = Modifier.padding(bottom = Spacing.S1))
    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Spacing.S3)) {
        LazyColumn(
            state = state.feedState, verticalArrangement = Arrangement.spacedBy(Spacing.S1),
            modifier = Modifier.weight(1f).fillMaxHeight().enterAt(memory) { sportsRowFocusId(state.feedState.firstVisibleItemIndex) },
        ) {
            itemsIndexed(channels, key = { i, c -> "$i:${c.id}" }, contentType = { _, _ -> "sports-feed" }) { i, ch ->
                val programme = game.feeds.getOrNull(i)?.programme
                val hasReminder = programme != null && SportsReminderLogic.reminderId(ch.id, programme.startSec) in reminderIds
                val canRemind = programme != null && (programme.startSec > nowSec || hasReminder)
                OsFocusable(
                    id = sportsRowFocusId(i), memory = memory, variant = FocusVariant.ROW,
                    modifier = Modifier.fillMaxWidth().onMenuKey { if (canRemind && programme != null) onToggleReminder(ch, programme) },
                    onSelect = { onOpenChannel(channels, i) },
                    onFocusChange = { f -> if (f) previewed = ch else if (previewed?.id == ch.id) previewed = null },
                ) { _ ->
                    Row(Modifier.fillMaxWidth().height(80.dp).padding(horizontal = Spacing.S2), verticalAlignment = Alignment.CenterVertically) {
                        Text(ch.number, style = Tokens.Mono, color = Tokens.TextSecondary, maxLines = 1, modifier = Modifier.width(120.dp))
                        Column(Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.S1)) {
                                Text(PortalText.decodeEntities(ch.name), style = Tokens.BodyLarge, color = Tokens.TextPrimary, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                                if (hasReminder) {
                                    Text("🔔", style = Tokens.BodyLarge, color = Tokens.StatusWarning, maxLines = 1)
                                }
                            }
                            Text(programme?.let { PortalText.decodeEntities(it.name) } ?: "Team channel", style = Tokens.Body, color = Tokens.TextSecondary, maxLines = 1)
                        }
                    }
                }
            }
        }
        Column(Modifier.width(PREVIEW_WIDTH).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Spacing.S1)) {
            ChannelPreview(previewed, playback)
            Text("Live picture, no sound. Select opens the channel full screen.", style = Tokens.Body, color = Tokens.TextSecondary)
        }
    }
}

/** Width of the preview inset beside a channel list (a 16:9 box of this width). */
private val PREVIEW_WIDTH = 520.dp

/** "8:31 PM" today, otherwise "Wed 8:31 PM" (a stale check can be days old). */
private fun dayAndTime(context: android.content.Context, sec: Long, nowSec: Long): String {
    val day = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
    val sameDay = day.format(java.util.Date(sec * 1000)) == day.format(java.util.Date(nowSec * 1000))
    val time = timeText(context, sec)
    return if (sameDay) time else java.text.SimpleDateFormat("EEE", java.util.Locale.getDefault()).format(java.util.Date(sec * 1000)) + " " + time
}
