package io.github.ravindren_sm.cindercast.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.ChannelGroup
import io.github.ravindren_sm.cindercast.data.ChannelLogoUrl
import io.github.ravindren_sm.cindercast.data.ChannelNames
import io.github.ravindren_sm.cindercast.data.PosterUrl
import io.github.ravindren_sm.cindercast.data.StreamHealthRegistry
import io.github.ravindren_sm.cindercast.profiles.FavoritesState
import io.github.ravindren_sm.cindercast.profiles.Kinds
import io.github.ravindren_sm.cindercast.profiles.db.FavoriteEntity
import io.github.ravindren_sm.cindercast.provider.LiveChannel
import io.github.ravindren_sm.cindercast.provider.PortalText
import io.github.ravindren_sm.cindercast.ui.components.ChannelLogo
import io.github.ravindren_sm.cindercast.ui.components.FocusVariant
import io.github.ravindren_sm.cindercast.ui.components.OsFocusable
import io.github.ravindren_sm.cindercast.ui.components.Poster
import io.github.ravindren_sm.cindercast.ui.components.QualityBadge
import io.github.ravindren_sm.cindercast.ui.components.onMenuKey
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.keepHorizontalFocus
import io.github.ravindren_sm.cindercast.ui.theme.Radii
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import kotlinx.coroutines.delay

fun favChannelFocusId(i: Int) = "fav-ch-$i"
fun favMovieFocusId(i: Int) = "fav-mv-$i"
fun favShowFocusId(i: Int) = "fav-sh-$i"
fun homeFavChannelFocusId(i: Int) = "home-fc-$i"

/** Focus candidates for the Favorites tab, first one that exists wins. */
val FAVORITES_INITIAL_IDS = arrayOf(favChannelFocusId(0), favMovieFocusId(0), favShowFocusId(0))

/**
 * Favorites: the channels, movies and shows the viewer marked, in three rows. Duplicate live channel feeds are
 * collapsed into one card preferring working feeds in `4K -> FHD -> HD` order; Menu on a collapsed channel removes
 * all feeds in that group.
 */
@Composable
fun FavoritesScreen(
    favorites: FavoritesState,
    portalUrl: String,
    memory: FocusMemory,
    onOpenChannel: (index: Int) -> Unit,
    onOpenTitle: (FavoriteEntity) -> Unit,
    onRemove: (FavoriteEntity) -> Unit,
    healthRegistry: StreamHealthRegistry? = null,
    onRemoveChannelGroup: ((List<LiveChannel>) -> Unit)? = null,
    onOpenChannelGroup: ((ChannelGroup, List<ChannelGroup>, Int) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val channels = favorites.channels()
    val channelGroups = remember(favorites.all, healthRegistry) { favorites.channelGroups(healthRegistry) }
    val movies = favorites.ofKind(Kinds.MOVIE)
    val shows = favorites.ofKind(Kinds.SHOW)
    // After a removal the focused tile is gone: the next tile in that row (same position) or the previous one takes focus.
    var refocus by remember { mutableStateOf<List<String>?>(null) }
    LaunchedEffect(refocus) {
        val ids = refocus ?: return@LaunchedEffect
        delay(250)
        androidx.compose.runtime.withFrameNanos { }
        memory.tryFocusFirst(*ids.toTypedArray(), *FAVORITES_INITIAL_IDS)
        refocus = null
    }
    fun removeTitle(f: FavoriteEntity, index: Int, idOf: (Int) -> String) {
        refocus = listOfNotNull(idOf(index), if (index > 0) idOf(index - 1) else null)
        onRemove(f)
    }
    fun removeChannelGroup(group: ChannelGroup, index: Int) {
        refocus = listOfNotNull(favChannelFocusId(index), if (index > 0) favChannelFocusId(index - 1) else null)
        when {
            onRemoveChannelGroup != null -> onRemoveChannelGroup(group.feeds)
            group.feeds.size > 1 -> favorites.removeChannelGroup(group.feeds)
            else -> channels.firstOrNull { it.refId == group.best.id }?.let(onRemove)
                ?: favorites.removeChannelGroup(group.feeds)
        }
    }
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = Spacing.SafeHorizontal, vertical = Spacing.S2),
        verticalArrangement = Arrangement.spacedBy(Spacing.S3),
    ) {
        if (channelGroups.isEmpty() && movies.isEmpty() && shows.isEmpty()) {
            Text("No favorites yet", style = Tokens.TitleLarge, color = Tokens.TextPrimary)
            Text("On Live TV press Menu on a channel. On a movie or show page choose Add to favorites.", style = Tokens.Body, color = Tokens.TextSecondary)
            return@Column
        }
        if (channelGroups.isNotEmpty()) {
            Text("Channels", style = Tokens.TitleMedium, color = Tokens.TextPrimary)
            LazyRow(modifier = Modifier.keepHorizontalFocus(memory, favChannelFocusId(0)), horizontalArrangement = Arrangement.spacedBy(Spacing.S3), contentPadding = Spacing.CardRow) {
                itemsIndexed(channelGroups, key = { _, g -> g.key }, contentType = { _, _ -> "fav-ch-group" }) { i, group ->
                    val best = group.best
                    ChannelCard(
                        id = favChannelFocusId(i),
                        number = best.number,
                        name = best.name,
                        memory = memory,
                        onSelect = {
                            if (onOpenChannelGroup != null) {
                                onOpenChannelGroup(group, channelGroups, i)
                            } else {
                                val rawIdx = channels.indexOfFirst { it.refId == best.id }.coerceAtLeast(0)
                                onOpenChannel(rawIdx)
                            }
                        },
                        modifier = Modifier.onMenuKey { removeChannelGroup(group, i) },
                        feedCount = group.feeds.size,
                        logoUrl = ChannelLogoUrl.resolve(best.logo, portalUrl),
                    )
                }
            }
        }
        TitleRow("Movies", movies, ::favMovieFocusId, portalUrl, memory, onOpenTitle) { f, i -> removeTitle(f, i, ::favMovieFocusId) }
        TitleRow("Shows", shows, ::favShowFocusId, portalUrl, memory, onOpenTitle) { f, i -> removeTitle(f, i, ::favShowFocusId) }
        Text("Press Menu on a favorite to remove it", style = Tokens.Body, color = Tokens.TextSecondary)
    }
}

private val REGION_PREFIX = Regex("^[A-Za-z]{2,4}\\s*[|:]\\s*")

/** A channel tile: network logo or bold wordmark, quality and feed count badges, and optional live programme subtitle. */
@Composable
fun ChannelCard(
    id: String,
    number: String,
    name: String,
    memory: FocusMemory,
    onSelect: () -> Unit,
    modifier: Modifier = Modifier,
    feedCount: Int = 1,
    logoUrl: String? = null,
    nowPlaying: String? = null,
    onFocusChange: (Boolean) -> Unit = {},
) {
    val parsed = remember(name) { ChannelNames.parse(PortalText.decodeEntities(name)) }
    val cleanDisplay = remember(parsed.display) {
        REGION_PREFIX.replace(parsed.display, "").trim().ifEmpty { parsed.display }
    }
    val numberLabel = remember(number) {
        number.takeIf { it.isNotBlank() }?.let { if (it.all(Char::isDigit)) "Ch $it" else it }
    }
    val line1 = when {
        logoUrl != null -> cleanDisplay
        nowPlaying != null -> nowPlaying
        else -> numberLabel
    }
    val line2 = when {
        logoUrl != null && nowPlaying != null -> nowPlaying
        logoUrl != null || nowPlaying != null -> numberLabel
        else -> null
    }
    OsFocusable(
        id = id,
        memory = memory,
        variant = FocusVariant.CARD,
        onSelect = onSelect,
        onFocusChange = onFocusChange,
        modifier = modifier.width(280.dp),
    ) { _ ->
        Column(
            Modifier
                .fillMaxWidth()
                .height(172.dp)
                .background(Tokens.Surface1, RoundedCornerShape(Radii.Sm))
                .padding(Spacing.S1),
        ) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(92.dp)
                    .background(Tokens.Surface2, RoundedCornerShape(Radii.Sm)),
                contentAlignment = Alignment.Center,
            ) {
                if (logoUrl != null) {
                    ChannelLogo(
                        url = logoUrl,
                        modifier = Modifier.fillMaxSize().padding(horizontal = Spacing.S2, vertical = Spacing.S1),
                        targetWidthPx = 220,
                    )
                } else {
                    Text(
                        text = cleanDisplay,
                        style = Tokens.TitleMedium.copy(fontWeight = FontWeight.Bold),
                        color = Tokens.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = Spacing.S2),
                    )
                }
                if (parsed.quality != null || feedCount > 1) {
                    Row(
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        parsed.quality?.let { QualityBadge(it) }
                        if (feedCount > 1) {
                            Text(
                                "$feedCount feeds",
                                style = Tokens.Body,
                                color = Tokens.TextPrimary,
                                maxLines = 1,
                                modifier = Modifier
                                    .background(Tokens.BgCanvas.copy(alpha = 0.78f), RoundedCornerShape(Radii.Sm))
                                    .padding(horizontal = 6.dp, vertical = 1.dp),
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(Spacing.S1))
            if (line1 != null) {
                Text(
                    text = line1,
                    style = if (logoUrl != null) Tokens.BodyLarge else Tokens.Body,
                    color = if (logoUrl != null || nowPlaying != null) Tokens.TextPrimary else Tokens.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
            if (line2 != null) {
                Text(
                    text = line2,
                    style = if (logoUrl != null && nowPlaying != null) Tokens.Body else Tokens.Body.copy(fontFeatureSettings = "tnum"),
                    color = Tokens.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun TitleRow(
    heading: String, items: List<FavoriteEntity>, idOf: (Int) -> String, portalUrl: String, memory: FocusMemory,
    onOpen: (FavoriteEntity) -> Unit, onRemove: (FavoriteEntity, Int) -> Unit,
) {
    if (items.isEmpty()) return
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(Spacing.S2)) {
    Text(heading, style = Tokens.TitleMedium, color = Tokens.TextPrimary)
    LazyRow(modifier = Modifier.keepHorizontalFocus(memory, idOf(0)), horizontalArrangement = Arrangement.spacedBy(Spacing.S3), contentPadding = Spacing.CardRow) {
        itemsIndexed(items, key = { _, f -> f.refId }, contentType = { _, _ -> "fav-vod" }) { i, f ->
            OsFocusable(id = idOf(i), memory = memory, variant = FocusVariant.CARD, onSelect = { onOpen(f) }, modifier = Modifier.width(190.dp).onMenuKey { onRemove(f, i) }) { _ ->
                Column(Modifier.background(Tokens.Surface1)) {
                    Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                        Poster(PosterUrl.resolve(f.posterUri, portalUrl), Modifier.fillMaxSize(), targetWidthPx = 300)
                    }
                    Text(PortalText.decodeEntities(f.name), style = Tokens.Body, color = Tokens.TextPrimary, maxLines = 1, modifier = Modifier.padding(Spacing.S1))
                }
            }
        }
    }
    }
}
