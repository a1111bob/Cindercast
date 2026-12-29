package io.github.ravindren_sm.cindercast.ui.screens

import androidx.activity.compose.BackHandler
import io.github.ravindren_sm.cindercast.ui.focus.trapFocus
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import io.github.ravindren_sm.cindercast.data.HomeLayout
import io.github.ravindren_sm.cindercast.ui.components.PosterLoader
import io.github.ravindren_sm.cindercast.ui.focus.keepHorizontalFocus
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.ChannelGroup
import io.github.ravindren_sm.cindercast.data.ChannelGrouping
import io.github.ravindren_sm.cindercast.data.ChannelLogoUrl
import io.github.ravindren_sm.cindercast.data.ChannelNames
import io.github.ravindren_sm.cindercast.data.GuideLoader
import io.github.ravindren_sm.cindercast.data.LiveInfo
import io.github.ravindren_sm.cindercast.data.PinKinds
import io.github.ravindren_sm.cindercast.data.PinnedRow
import io.github.ravindren_sm.cindercast.data.PosterUrl
import io.github.ravindren_sm.cindercast.data.StreamHealthRegistry
import io.github.ravindren_sm.cindercast.nav.Route
import io.github.ravindren_sm.cindercast.profiles.ContinueTile
import io.github.ravindren_sm.cindercast.profiles.FavoriteItems
import io.github.ravindren_sm.cindercast.profiles.Kinds
import io.github.ravindren_sm.cindercast.profiles.db.CustomChannelGroupEntity
import io.github.ravindren_sm.cindercast.profiles.db.FavoriteEntity
import io.github.ravindren_sm.cindercast.provider.LiveChannel
import io.github.ravindren_sm.cindercast.provider.PortalText
import io.github.ravindren_sm.cindercast.ui.components.FocusVariant
import io.github.ravindren_sm.cindercast.ui.components.OsFocusable
import io.github.ravindren_sm.cindercast.ui.components.Poster
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.theme.Radii
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import io.github.ravindren_sm.cindercast.ui.components.onMenuKey

fun continueFocusId(index: Int) = "home-cw-$index"
fun recentFocusId(index: Int) = "home-rw-$index"
fun doorFocusId(index: Int) = "home-door-$index"
fun homeSavedFocusId(index: Int) = "home-saved-$index"
fun homePinFocusId(row: Int, index: Int) = "home-pin-$row-$index"
fun homeCustomGroupFocusId(row: Int, index: Int) = "home-cg-$row-$index"
fun homeSportFocusId(index: Int) = "home-sport-$index"
private fun menuFocusId(index: Int) = "home-menu-$index"

/** A live game card displayed on the Home "Live now in Sports" shelf. */
data class HomeSportCard(
    val key: String,
    val title: String,
    val networkBadge: String,
    val leagueLabel: String,
    val progress: Float,
    val channels: List<LiveChannel>,
)

/** A user-created custom channel group pinned to Home. */
data class PinnedCustomGroupRow(
    val group: CustomChannelGroupEntity,
    val channels: List<LiveChannel>,
)

/** The four doors every profile has. */
private val DOORS = listOf(Route.LIVE_TV to "Live TV", Route.MOVIES to "Movies", Route.SHOWS to "Shows", Route.SEARCH to "Search")

/** What the options menu can do to a tile. */
enum class TileAction { OPEN_SHOW, OPEN_MOVIE, PLAY_NOW, REMOVE, TOGGLE_WATCHED }

/** Metadata shown in the Option C Mantle Spotlight header and used for the subtle Home poster mood wash. */
private data class HomeSpotlight(
    val title: String,
    val subtitle: String? = null,
    val detailLine: String? = null,
    val progress: Float = 0f,
    val isLive: Boolean = false,
    val completed: Boolean = false,
    val posterUrl: String? = null,
)

const val HOME_SPOTLIGHT_TAG = "home-spotlight"

private fun ContinueTile.toSpotlight(portalUrl: String): HomeSpotlight {
    val isLive = kind == Kinds.CHANNEL
    val display = if (isLive) ChannelNames.parse(PortalText.decodeEntities(title)).display else PortalText.decodeEntities(title)
    return HomeSpotlight(
        title = display,
        subtitle = subtitle?.let(PortalText::decodeEntities),
        detailLine = timeLeft,
        progress = progress,
        isLive = isLive,
        completed = completed,
        posterUrl = PosterUrl.resolve(posterUri, portalUrl),
    )
}

/**
 * Home: "Continue watching" first (started and not finished, plus cross-season "Up next" cards), then "Recently watched"
 * (finished titles), favorite channels, pinned rows, pinned custom channel groups, saved searches, and the doors into the app.
 */
@Composable
fun HomeScreen(
    continueTiles: List<ContinueTile>?,
    recentTiles: List<ContinueTile>,
    favoriteChannels: List<io.github.ravindren_sm.cindercast.profiles.db.FavoriteEntity>,
    onOpenFavoriteChannel: (Int) -> Unit,
    /** Menu on a favorite channel tile: remove it from favorites. */
    onRemoveFavoriteChannel: (io.github.ravindren_sm.cindercast.profiles.db.FavoriteEntity) -> Unit = {},
    pinnedRows: List<PinnedRow>,
    onOpenPinnedTitle: (io.github.ravindren_sm.cindercast.provider.VodItem) -> Unit,
    onOpenPinnedChannel: (rowIndex: Int, channels: List<LiveChannel>, index: Int) -> Unit,
    portalUrl: String,
    memory: FocusMemory,
    onResume: (ContinueTile) -> Unit,
    onDoor: (Route) -> Unit,
    /** The profile's saved searches (empty when none, or for a Kids profile): a row of tiles that open the Saved tab on that search. */
    savedSearches: List<io.github.ravindren_sm.cindercast.data.SavedSearch> = emptyList(),
    onOpenSaved: (io.github.ravindren_sm.cindercast.data.SavedSearch) -> Unit = {},
    /** False for a Kids profile: no Live TV door. */
    liveAllowed: Boolean = true,
    onTileAction: (ContinueTile, TileAction) -> Unit,
    onOpenShow: (ContinueTile, String?) -> Unit = { _, _ -> },
    onOpenMovie: (ContinueTile, String?) -> Unit = { _, _ -> },
    onPlayNow: (ContinueTile, String?) -> Unit = { tile, _ -> onResume(tile) },
    pinnedCustomGroups: List<PinnedCustomGroupRow> = emptyList(),
    onOpenCustomGroupChannel: (rowIndex: Int, channels: List<LiveChannel>, index: Int) -> Unit = { _, _, _ -> },
    onOpenFavoriteChannelGroup: ((ChannelGroup, List<ChannelGroup>, Int) -> Unit)? = null,
    healthRegistry: StreamHealthRegistry? = null,
    guideLoader: GuideLoader? = null,
    liveSports: List<HomeSportCard> = emptyList(),
    onOpenLiveSport: (List<LiveChannel>, Int) -> Unit = { _, _ -> },
    homeLayout: HomeLayout = HomeLayout.SHELVES,
    posterMoodWash: Boolean = false,
    modifier: Modifier = Modifier,
) {
    var menuTile: ContinueTile? by remember { mutableStateOf(null) }
    var menuFocusIdBefore by remember { mutableStateOf<String?>(null) }
    var refocus by remember { mutableStateOf<List<String>?>(null) }
    var focusedSpotlight by remember { mutableStateOf<HomeSpotlight?>(null) }
    val favGroups = remember(favoriteChannels, healthRegistry) {
        ChannelGrouping.group(favoriteChannels.map(FavoriteItems::toChannel), healthRegistry)
    }
    val favEntitiesById = remember(favoriteChannels) { favoriteChannels.associateBy(FavoriteEntity::refId) }
    var nowPlayingById by remember(guideLoader) { mutableStateOf<Map<String, String>>(emptyMap()) }
    LaunchedEffect(guideLoader, favGroups) {
        val loader = guideLoader ?: return@LaunchedEffect
        val targets = favGroups.take(12).map { it.best }
        if (targets.isEmpty()) return@LaunchedEffect
        val nowSec = System.currentTimeMillis() / 1000L
        val seeded = HashMap<String, String>()
        for (ch in targets) {
            val progs = loader.peek(ch.id) ?: continue
            val title = LiveInfo.nowNext(progs, ch.name, nowSec)?.now?.name?.let(PortalText::decodeEntities)
            if (!title.isNullOrBlank()) seeded[ch.id] = title
        }
        if (seeded.isNotEmpty()) nowPlayingById = nowPlayingById + seeded
        val uncached = targets.filter { loader.peek(it.id) == null }
        if (uncached.isEmpty()) return@LaunchedEffect
        val fetched = withContext(Dispatchers.IO) {
            val out = HashMap<String, String>()
            val fetchNow = System.currentTimeMillis() / 1000L
            for (ch in uncached) {
                val progs = loader.load(ch) ?: continue
                val title = LiveInfo.nowNext(progs, ch.name, fetchNow)?.now?.name?.let(PortalText::decodeEntities)
                if (!title.isNullOrBlank()) out[ch.id] = title
            }
            out
        }
        if (fetched.isNotEmpty()) nowPlayingById = nowPlayingById + fetched
    }
    val visibleSports = if (liveAllowed) liveSports else emptyList()
    val empty = continueTiles.isNullOrEmpty() && visibleSports.isEmpty() && recentTiles.isEmpty() && favoriteChannels.isEmpty() &&
        pinnedRows.isEmpty() && pinnedCustomGroups.isEmpty() && savedSearches.isEmpty()
    val defaultSpotlight = remember(continueTiles, recentTiles, portalUrl) {
        continueTiles?.firstOrNull()?.toSpotlight(portalUrl) ?: recentTiles.firstOrNull()?.toSpotlight(portalUrl)
    }
    val spotlight = focusedSpotlight ?: defaultSpotlight
    val targetMood = if (posterMoodWash) {
        PosterLoader.moodColor(spotlight?.posterUrl) ?: Tokens.AccentPrimary
    } else Color.Transparent
    val animatedMood by animateColorAsState(
        targetValue = targetMood,
        animationSpec = tween(durationMillis = 220, easing = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)),
        label = "posterMoodWash",
    )

    // After the menu closes, put focus back where the viewer was (the tile may be gone: fall back to a door).
    LaunchedEffect(refocus) {
        val back = refocus ?: return@LaunchedEffect
        delay(300)                                    // let a changed row settle first
        androidx.compose.runtime.withFrameNanos { }
        memory.tryFocusFirst(*back.toTypedArray(), doorFocusId(0))
        refocus = null
    }
    LaunchedEffect(menuTile) {
        if (menuTile != null) { androidx.compose.runtime.withFrameNanos { }; memory.tryFocus(menuFocusId(0)) }
    }
    fun open(tile: ContinueTile, focusId: String) { menuFocusIdBefore = focusId; menuTile = tile }
    fun close(action: TileAction?) {
        val tile = menuTile ?: return
        menuTile = null
        when (action) {
            TileAction.OPEN_SHOW -> {
                onOpenShow(tile, menuFocusIdBefore)
                return
            }
            TileAction.OPEN_MOVIE -> {
                onOpenMovie(tile, menuFocusIdBefore)
                return
            }
            TileAction.PLAY_NOW -> {
                onPlayNow(tile, menuFocusIdBefore)
                return
            }
            // Follow the tile: marking it watched or not moves it to the first place of the other row.
            TileAction.TOGGLE_WATCHED -> refocus = listOf(if (tile.completed) continueFocusId(0) else recentFocusId(0))
            else -> refocus = listOfNotNull(menuFocusIdBefore)
        }
        if (action != null) onTileAction(tile, action)
    }
    BackHandler(enabled = menuTile != null) { close(null) }

    Box(
        modifier
            .fillMaxSize()
            .then(
                if (posterMoodWash) {
                    Modifier.drawBehind {
                        drawRect(
                            brush = Brush.radialGradient(
                                colors = listOf(animatedMood.copy(alpha = 0.16f), Color.Transparent),
                                center = Offset(size.width * 0.78f, size.height * 0.16f),
                                radius = size.width * 0.65f,
                            ),
                        )
                    }
                } else Modifier,
            ),
    ) {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = Spacing.SafeHorizontal, end = Spacing.SafeHorizontal, top = Spacing.S3, bottom = Spacing.S2),
            verticalArrangement = Arrangement.spacedBy(Spacing.S2),
        ) {
            if (homeLayout == HomeLayout.MANTLE_SPOTLIGHT) {
                HomeSpotlightHeader(spotlight = spotlight)
            }
            if (!continueTiles.isNullOrEmpty()) {
                Text("Continue watching", style = Tokens.TitleMedium, color = Tokens.TextPrimary)
                TileRow(
                    continueTiles, ::continueFocusId, 260.dp, portalUrl, memory, onResume, ::open,
                    onFocusTile = { t -> focusedSpotlight = t.toSpotlight(portalUrl) },
                    reserveSubtitle = true,
                )
            } else if (empty && continueTiles != null) {
                Text("Welcome to Cindercast", style = Tokens.TitleLarge, color = Tokens.TextPrimary)
                Text("Pick something to watch. Titles you start will appear here so you can carry on later.", style = Tokens.Body, color = Tokens.TextSecondary)
            }
            if (visibleSports.isNotEmpty()) {
                Text("Live now in Sports", style = Tokens.TitleMedium, color = Tokens.TextPrimary)
                LazyRow(
                    modifier = Modifier.keepHorizontalFocus(memory, homeSportFocusId(0)),
                    horizontalArrangement = Arrangement.spacedBy(Spacing.S3),
                    contentPadding = Spacing.CardRow,
                ) {
                    itemsIndexed(visibleSports, key = { _, s -> s.key }, contentType = { _, _ -> "home-sport" }) { i, card ->
                        HomeSportTile(
                            id = homeSportFocusId(i),
                            card = card,
                            memory = memory,
                            onSelect = { onOpenLiveSport(card.channels, 0) },
                            onFocusChange = { focused ->
                                if (focused) {
                                    focusedSpotlight = HomeSpotlight(
                                        title = card.title,
                                        subtitle = card.leagueLabel.takeIf { it.isNotBlank() },
                                        detailLine = card.networkBadge.takeIf { it.isNotBlank() },
                                        progress = card.progress,
                                        isLive = true,
                                    )
                                }
                            },
                        )
                    }
                }
            }
            if (recentTiles.isNotEmpty()) {
                Text("Recently watched", style = Tokens.TitleMedium, color = Tokens.TextPrimary)
                TileRow(
                    recentTiles, ::recentFocusId, 230.dp, portalUrl, memory, onResume, ::open,
                    onFocusTile = { t -> focusedSpotlight = t.toSpotlight(portalUrl) },
                    reserveSubtitle = false,
                )
            }
            if (favGroups.isNotEmpty()) {
                Text("Favorite channels", style = Tokens.TitleMedium, color = Tokens.TextPrimary)
                LazyRow(modifier = Modifier.keepHorizontalFocus(memory, homeFavChannelFocusId(0)), horizontalArrangement = Arrangement.spacedBy(Spacing.S3), contentPadding = Spacing.CardRow) {
                    itemsIndexed(favGroups, key = { _, g -> g.key }, contentType = { _, _ -> "fav-ch" }) { i, group ->
                        val best = group.best
                        val logoUrl = ChannelLogoUrl.resolve(best.logo, portalUrl)
                        val nowTitle = nowPlayingById[best.id]
                        // Menu removes all feeds in this grouped favorite; focus moves to its neighbour.
                        ChannelCard(
                            id = homeFavChannelFocusId(i),
                            number = best.number,
                            name = best.name,
                            memory = memory,
                            onSelect = {
                                if (onOpenFavoriteChannelGroup != null) {
                                    onOpenFavoriteChannelGroup(group, favGroups, i)
                                } else {
                                    val rawIdx = favoriteChannels.indexOfFirst { it.refId == best.id }.coerceAtLeast(0)
                                    onOpenFavoriteChannel(rawIdx)
                                }
                            },
                            modifier = Modifier.onMenuKey {
                                refocus = listOfNotNull(homeFavChannelFocusId(i), if (i > 0) homeFavChannelFocusId(i - 1) else null, continueFocusId(0))
                                group.feeds.forEach { feed ->
                                    favEntitiesById[feed.id]?.let(onRemoveFavoriteChannel)
                                }
                            },
                            feedCount = group.feeds.size,
                            logoUrl = logoUrl,
                            nowPlaying = nowTitle,
                            onFocusChange = { focused ->
                                if (focused) {
                                    val display = ChannelNames.parse(PortalText.decodeEntities(best.name)).display
                                    focusedSpotlight = HomeSpotlight(
                                        title = display,
                                        subtitle = nowTitle,
                                        detailLine = if (group.feeds.size > 1) "${group.feeds.size} feeds" else best.number.takeIf { it.isNotBlank() }?.let { "Ch $it" },
                                        isLive = true,
                                    )
                                }
                            },
                        )
                    }
                }
            }
            pinnedCustomGroups.forEachIndexed { r, cgRow ->
                if (cgRow.channels.isNotEmpty()) {
                    Text(cgRow.group.name, style = Tokens.TitleMedium, color = Tokens.TextPrimary)
                    LazyRow(
                        modifier = Modifier.keepHorizontalFocus(memory, homeCustomGroupFocusId(r, 0)),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.S3),
                        contentPadding = Spacing.CardRow,
                    ) {
                        itemsIndexed(cgRow.channels, key = { _, c -> "${cgRow.group.id}:${c.id}" }, contentType = { _, _ -> "cg-ch" }) { i, c ->
                            ChannelCard(
                                homeCustomGroupFocusId(r, i),
                                c.number,
                                c.name,
                                memory,
                                { onOpenCustomGroupChannel(r, cgRow.channels, i) },
                                logoUrl = ChannelLogoUrl.resolve(c.logo, portalUrl),
                            )
                        }
                    }
                }
            }
            pinnedRows.forEachIndexed { r, row ->
                val live = row.pin.kind == PinKinds.LIVE
                Text(if (live) "Live · ${PortalText.decodeEntities(row.pin.title)}" else "New in ${PortalText.decodeEntities(row.pin.title)}", style = Tokens.TitleMedium, color = Tokens.TextPrimary)
                when {
                    row.channels != null -> LazyRow(modifier = Modifier.keepHorizontalFocus(memory, homePinFocusId(r, 0)), horizontalArrangement = Arrangement.spacedBy(Spacing.S3), contentPadding = Spacing.CardRow) {
                        itemsIndexed(row.channels, key = { _, c -> c.id }, contentType = { _, _ -> "pin-ch" }) { i, c ->
                            ChannelCard(
                                homePinFocusId(r, i),
                                c.number,
                                c.name,
                                memory,
                                { onOpenPinnedChannel(r, row.channels, i) },
                                logoUrl = ChannelLogoUrl.resolve(c.logo, portalUrl),
                            )
                        }
                    }
                    row.titles != null -> LazyRow(modifier = Modifier.keepHorizontalFocus(memory, homePinFocusId(r, 0)), horizontalArrangement = Arrangement.spacedBy(Spacing.S3), contentPadding = Spacing.CardRow) {
                        itemsIndexed(row.titles, key = { _, v -> v.id }, contentType = { _, _ -> "pin-vod" }) { i, v ->
                            val vUrl = PosterUrl.resolve(v.posterUri, portalUrl)
                            OsFocusable(
                                id = homePinFocusId(r, i), memory = memory, variant = FocusVariant.CARD, modifier = Modifier.width(230.dp),
                                onSelect = { onOpenPinnedTitle(v) },
                                onFocusChange = { f ->
                                    if (f) focusedSpotlight = HomeSpotlight(
                                        title = PortalText.decodeEntities(v.name),
                                        subtitle = PortalText.decodeEntities(row.pin.title),
                                        posterUrl = vUrl,
                                    )
                                },
                            ) { _ ->
                                Column(Modifier.background(Tokens.Surface1)) {
                                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) { Poster(vUrl, Modifier.fillMaxSize(), targetWidthPx = 300) }
                                    Text(PortalText.decodeEntities(v.name), style = Tokens.Body, color = Tokens.TextPrimary, maxLines = 1, modifier = Modifier.padding(Spacing.S1))
                                }
                            }
                        }
                    }
                    row.failed -> Text("Could not load this row.", style = Tokens.Body, color = Tokens.StatusWarning)
                    else -> Text("Loading…", style = Tokens.Body, color = Tokens.TextSecondary)
                }
            }
            if (savedSearches.isNotEmpty()) {
                Text("Saved searches", style = Tokens.TitleMedium, color = Tokens.TextPrimary)
                LazyRow(modifier = Modifier.keepHorizontalFocus(memory, homeSavedFocusId(0)), horizontalArrangement = Arrangement.spacedBy(Spacing.S3), contentPadding = Spacing.CardRow) {
                    itemsIndexed(savedSearches, key = { _, s -> s.id }, contentType = { _, _ -> "saved" }) { i, s ->
                        OsFocusable(id = homeSavedFocusId(i), memory = memory, variant = FocusVariant.CARD, modifier = Modifier.width(300.dp), onSelect = { onOpenSaved(s) }) { _ ->
                            Column(Modifier.fillMaxWidth().background(Tokens.Surface1).padding(Spacing.S2), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(s.name, style = Tokens.BodyLarge, color = Tokens.TextPrimary, maxLines = 2)
                                Text(s.summary(), style = Tokens.Body, color = Tokens.TextSecondary, maxLines = 2)
                            }
                        }
                    }
                }
            }
            Text("Browse", style = Tokens.TitleMedium, color = Tokens.TextPrimary)
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S3), modifier = Modifier.fillMaxWidth().keepHorizontalFocus(memory, doorFocusId(0))) {
                DOORS.filter { liveAllowed || it.first != Route.LIVE_TV }.forEachIndexed { i, (route, label) ->
                    OsFocusable(id = doorFocusId(i), memory = memory, variant = FocusVariant.CARD, modifier = Modifier.weight(1f), onSelect = { onDoor(route) }) { _ ->
                        Box(Modifier.fillMaxWidth().height(if (empty) 160.dp else 100.dp).background(Tokens.Surface1), contentAlignment = Alignment.Center) {
                            Text(label, style = Tokens.TitleMedium, color = Tokens.TextPrimary)
                        }
                    }
                }
            }
            if (pinnedRows.isEmpty() && pinnedCustomGroups.isEmpty()) Text("Tip: press Menu on a category in Movies or Shows, or a group in Live TV, to show it here (a tick marks pinned ones).", style = Tokens.Body, color = Tokens.TextSecondary)
            val titles = !continueTiles.isNullOrEmpty() || recentTiles.isNotEmpty()
            val hint = when {
                titles && favoriteChannels.isNotEmpty() -> "Press Menu on a title for options, or on a favorite channel to remove it"
                titles -> "Press Menu on a title for options"
                favoriteChannels.isNotEmpty() -> "Press Menu on a favorite channel to remove it"
                else -> null
            }
            if (hint != null) Text(hint, style = Tokens.Body, color = Tokens.TextSecondary)
        }
        menuTile?.let { tile -> TileMenu(tile, memory, onChoose = ::close) }
    }
}

private fun sportAccentColor(label: String): Color {
    val l = label.lowercase()
    return when {
        "soccer" in l || "mls" in l || "epl" in l || "premier" in l || "uefa" in l || "fifa" in l || "la liga" in l || "serie a" in l -> Color(0xFF10B981)
        "cricket" in l || "ipl" in l || "test" in l || "odi" in l || "t20" in l -> Color(0xFFF59E0B)
        "basketball" in l || "nba" in l || "wnba" in l -> Color(0xFFF97316)
        "nfl" in l || "football" in l -> Color(0xFF38BDF8)
        "baseball" in l || "mlb" in l -> Color(0xFFEF4444)
        "hockey" in l || "nhl" in l -> Color(0xFF60A5FA)
        "tennis" in l || "atp" in l || "wta" in l -> Color(0xFF84CC16)
        "f1" in l || "formula" in l || "motor" in l || "nascar" in l || "racing" in l -> Color(0xFFE11D48)
        else -> Tokens.AccentPrimary
    }
}

@Composable
private fun HomeSportTile(
    id: String,
    card: HomeSportCard,
    memory: FocusMemory,
    onSelect: () -> Unit,
    onFocusChange: (Boolean) -> Unit,
) {
    val sportHint = "${card.leagueLabel} ${card.title} ${card.networkBadge}"
    val tint = remember(sportHint) { sportAccentColor(sportHint) }
    OsFocusable(
        id = id,
        memory = memory,
        variant = FocusVariant.CARD,
        onSelect = onSelect,
        onFocusChange = onFocusChange,
        modifier = Modifier.width(400.dp),
    ) { _ ->
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(220.dp)
                .background(
                    brush = Brush.linearGradient(
                        colors = listOf(tint.copy(alpha = 0.24f), Tokens.Surface1),
                    ),
                    shape = RoundedCornerShape(Radii.Sm),
                ),
        ) {
            // Subtle oversized sport emblem watermark on the right (Apple TV Sports card feel).
            io.github.ravindren_sm.cindercast.ui.components.OsSportIcon(
                leagueOrTitle = sportHint,
                tint = tint.copy(alpha = 0.26f),
                size = 112.dp,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = Spacing.S2, top = Spacing.S3),
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(Spacing.S2),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    if (card.networkBadge.isNotBlank()) {
                        Text(
                            text = card.networkBadge,
                            style = Tokens.Body.copy(fontWeight = FontWeight.Bold),
                            color = Tokens.TextPrimary,
                            maxLines = 1,
                            modifier = Modifier
                                .background(Tokens.BgCanvas.copy(alpha = 0.55f), RoundedCornerShape(Radii.Sm))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    if (card.channels.size > 1) {
                        Text(
                            text = "${card.channels.size} feeds",
                            style = Tokens.Body,
                            color = Tokens.TextSecondary,
                            maxLines = 1,
                            modifier = Modifier
                                .background(Tokens.BgCanvas.copy(alpha = 0.45f), RoundedCornerShape(Radii.Sm))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier
                            .background(Tokens.BgCanvas.copy(alpha = 0.78f), RoundedCornerShape(Radii.Sm))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    ) {
                        Box(
                            Modifier
                                .width(8.dp)
                                .height(8.dp)
                                .background(Tokens.StatusError, RoundedCornerShape(4.dp)),
                        )
                        Text(
                            text = "LIVE",
                            style = Tokens.Body.copy(fontWeight = FontWeight.Bold),
                            color = Tokens.TextPrimary,
                            maxLines = 1,
                        )
                    }
                }
                Column(
                    modifier = Modifier.fillMaxWidth(0.78f),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    if (card.leagueLabel.isNotBlank()) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            io.github.ravindren_sm.cindercast.ui.components.OsSportIcon(
                                leagueOrTitle = sportHint,
                                tint = tint,
                                size = 22.dp,
                            )
                            Text(
                                text = card.leagueLabel,
                                style = Tokens.Body.copy(fontWeight = FontWeight.SemiBold),
                                color = tint,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Text(
                        text = card.title,
                        style = Tokens.TitleMedium,
                        color = Tokens.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(4.dp)
                        .background(Tokens.SurfaceEmpty, RoundedCornerShape(2.dp)),
                ) {
                    Box(
                        Modifier
                            .fillMaxHeight()
                            .fillMaxWidth(card.progress.coerceIn(0f, 1f))
                            .background(Tokens.StatusError, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeSpotlightHeader(spotlight: HomeSpotlight?) {
    Box(
        modifier = Modifier
            .testTag(HOME_SPOTLIGHT_TAG)
            .fillMaxWidth()
            .height(276.dp),
    ) {
        if (spotlight?.posterUrl != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxWidth(0.54f)
                    .fillMaxHeight(),
            ) {
                Poster(spotlight.posterUrl, Modifier.fillMaxSize(), targetWidthPx = 600)
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.horizontalGradient(
                                colors = listOf(Tokens.BgCanvas, Tokens.BgCanvas.copy(alpha = 0.55f), Color.Transparent),
                            ),
                        ),
                )
                Box(
                    Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                colors = listOf(Color.Transparent, Tokens.BgCanvas.copy(alpha = 0.85f)),
                            ),
                        ),
                )
            }
        }

        Column(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(0.58f)
                .padding(bottom = Spacing.S2),
            verticalArrangement = Arrangement.spacedBy(Spacing.S1),
        ) {
            if (spotlight != null) {
                Text(
                    text = spotlight.title,
                    style = Tokens.Display,
                    color = Tokens.TextPrimary,
                    maxLines = 2,
                )
                if (spotlight.subtitle != null || spotlight.detailLine != null) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.S3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        spotlight.subtitle?.let { sub ->
                            Text(
                                text = sub,
                                style = Tokens.BodyLarge,
                                color = if (spotlight.isLive) Tokens.StatusSuccess else Tokens.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        spotlight.detailLine?.let { detail ->
                            Text(
                                text = detail,
                                style = Tokens.BodyLarge,
                                color = Tokens.TextSecondary,
                                maxLines = 1,
                            )
                        }
                    }
                }
                if (!spotlight.isLive && spotlight.progress > 0f) {
                    Box(
                        Modifier
                            .padding(top = Spacing.S1)
                            .width(300.dp)
                            .height(6.dp)
                            .background(Tokens.Surface2, RoundedCornerShape(3.dp)),
                    ) {
                        Box(
                            Modifier
                                .fillMaxHeight()
                                .fillMaxWidth(spotlight.progress.coerceIn(0f, 1f))
                                .background(
                                    if (spotlight.completed) Tokens.StatusSuccess else Tokens.AccentPrimary,
                                    RoundedCornerShape(3.dp),
                                ),
                        )
                    }
                }
            } else {
                Text("Cindercast", style = Tokens.Display, color = Tokens.TextPrimary)
                Text("Pick something below to start watching.", style = Tokens.BodyLarge, color = Tokens.TextSecondary)
            }
        }
    }
}

@Composable
private fun TileRow(
    tiles: List<ContinueTile>, idOf: (Int) -> String, width: androidx.compose.ui.unit.Dp, portalUrl: String, memory: FocusMemory,
    onSelect: (ContinueTile) -> Unit, onMenu: (ContinueTile, String) -> Unit,
    onFocusTile: (ContinueTile) -> Unit = {},
    reserveSubtitle: Boolean = false,
) {
    LazyRow(modifier = Modifier.keepHorizontalFocus(memory, idOf(0)), horizontalArrangement = Arrangement.spacedBy(Spacing.S3), contentPadding = Spacing.CardRow) {
        itemsIndexed(tiles, key = { _, t -> t.resumeKey }, contentType = { _, _ -> "continue" }) { i, tile ->
            val id = idOf(i)
            val isLive = tile.kind == Kinds.CHANNEL
            val displayTitle = if (isLive) ChannelNames.parse(PortalText.decodeEntities(tile.title)).display else PortalText.decodeEntities(tile.title)
            val posterUrl = PosterUrl.resolve(tile.posterUri, portalUrl)
            OsFocusable(
                id = id, memory = memory, variant = FocusVariant.CARD, onSelect = { onSelect(tile) },
                onFocusChange = { focused -> if (focused) onFocusTile(tile) },
                modifier = Modifier.width(width).onPreviewKeyEvent { e ->
                    if (e.type == KeyEventType.KeyUp && e.key == Key.Menu) { onMenu(tile, id); true } else e.key == Key.Menu
                },
            ) { _ ->
                Column(Modifier.background(Tokens.Surface1)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                        if (isLive && posterUrl == null) {
                            Box(
                                Modifier.fillMaxSize().background(Tokens.Surface2).padding(Spacing.S2),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(displayTitle, style = Tokens.TitleMedium, color = Tokens.TextPrimary, maxLines = 3)
                            }
                        } else {
                            Poster(posterUrl, Modifier.fillMaxSize(), targetWidthPx = 300)
                        }
                        if (isLive) {
                            Text(
                                "LIVE",
                                style = Tokens.Body,
                                color = Tokens.StatusError,
                                maxLines = 1,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(Spacing.S1)
                                    .background(Tokens.BgCanvas.copy(alpha = 0.85f), RoundedCornerShape(Radii.Sm))
                                    .padding(horizontal = Spacing.S1, vertical = 2.dp),
                            )
                        } else if (tile.isUpNext) {
                            Text(
                                "Up next",
                                style = Tokens.Body,
                                color = Tokens.AccentPrimary,
                                maxLines = 1,
                                modifier = Modifier
                                    .align(Alignment.TopStart)
                                    .padding(Spacing.S1)
                                    .background(Tokens.BgCanvas.copy(alpha = 0.85f), RoundedCornerShape(Radii.Sm))
                                    .padding(horizontal = Spacing.S1, vertical = 2.dp),
                            )
                        }
                        if (!isLive) {
                            // Progress along the bottom edge of the poster.
                            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(6.dp).background(Tokens.SurfaceEmpty)) {
                                Box(Modifier.fillMaxHeight().fillMaxWidth(tile.progress).background(if (tile.completed) Tokens.StatusSuccess else Tokens.AccentPrimary))
                            }
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .height(if (reserveSubtitle) 118.dp else 84.dp)
                            .padding(horizontal = Spacing.S1, vertical = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(displayTitle, style = Tokens.Body, color = Tokens.TextPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (reserveSubtitle) {
                            Text(
                                tile.subtitle?.let(PortalText::decodeEntities).orEmpty(),
                                style = Tokens.Body,
                                color = Tokens.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        } else if (tile.subtitle != null) {
                            Text(PortalText.decodeEntities(tile.subtitle), style = Tokens.Body, color = Tokens.TextSecondary, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        tile.timeLeft?.let { Text(it, style = Tokens.Body, color = if (isLive || tile.completed) Tokens.StatusSuccess else Tokens.AccentPrimary, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    }
                }
            }
        }
    }
}

/**
 * Options for one tile. Up and Down move between the choices and Left and Right do nothing, so the D-pad cannot wander
 * to the tiles behind. Back closes it without changing anything.
 */
@Composable
private fun TileMenu(tile: ContinueTile, memory: FocusMemory, onChoose: (TileAction?) -> Unit) {
    val choices = buildList {
        if (tile.kind == "EPISODE") {
            add("Seasons & episodes" to TileAction.OPEN_SHOW)
            if (!tile.completed && !tile.isUpNext) {
                add("Resume now" to TileAction.PLAY_NOW)
            }
        } else if (tile.kind == "MOVIE") {
            add("Movie details" to TileAction.OPEN_MOVIE)
        }
        add("Remove from Home" to TileAction.REMOVE)
        if (tile.kind != Kinds.CHANNEL) {
            add((if (tile.completed) "Mark as not watched" else "Mark as watched") to TileAction.TOGGLE_WATCHED)
        }
        add("Cancel" to null)
    }
    var index by remember { mutableIntStateOf(0) }
    Box(Modifier.fillMaxSize().trapFocus(memory).background(Tokens.BgCanvas.copy(alpha = 0.85f)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.width(520.dp).background(Tokens.Surface1).padding(Spacing.S3)
                .onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent e.key in NAV_KEYS
                    when (e.key) {
                        Key.DirectionDown -> { index = (index + 1).coerceAtMost(choices.lastIndex); memory.tryFocus(menuFocusId(index)); true }
                        Key.DirectionUp -> { index = (index - 1).coerceAtLeast(0); memory.tryFocus(menuFocusId(index)); true }
                        Key.DirectionLeft, Key.DirectionRight -> true
                        else -> false
                    }
                },
            verticalArrangement = Arrangement.spacedBy(Spacing.S1),
        ) {
            Text(PortalText.decodeEntities(tile.title), style = Tokens.TitleMedium, color = Tokens.TextPrimary, maxLines = 1)
            choices.forEachIndexed { i, (label, action) ->
                OsFocusable(id = menuFocusId(i), memory = memory, variant = FocusVariant.ROW, modifier = Modifier.fillMaxWidth(), onSelect = { onChoose(action) }) { _ ->
                    Text(label, style = Tokens.BodyLarge, color = Tokens.TextPrimary, modifier = Modifier.padding(Spacing.S2))
                }
            }
        }
    }
}

private val NAV_KEYS = setOf(Key.DirectionUp, Key.DirectionDown, Key.DirectionLeft, Key.DirectionRight)
