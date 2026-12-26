package io.github.ravindren_sm.cindercast.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.CatalogResult
import io.github.ravindren_sm.cindercast.data.ChannelGroup
import io.github.ravindren_sm.cindercast.data.ChannelGrouping
import io.github.ravindren_sm.cindercast.data.ChannelLogoUrl
import io.github.ravindren_sm.cindercast.data.ChannelNames
import io.github.ravindren_sm.cindercast.data.ChannelSort
import io.github.ravindren_sm.cindercast.data.ChannelSorting
import io.github.ravindren_sm.cindercast.data.GuideLoader
import io.github.ravindren_sm.cindercast.data.LiveCatalog
import io.github.ravindren_sm.cindercast.data.LivePlayback
import io.github.ravindren_sm.cindercast.data.PagedChannels
import io.github.ravindren_sm.cindercast.data.SortStatus
import io.github.ravindren_sm.cindercast.data.StreamHealthRegistry
import io.github.ravindren_sm.cindercast.profiles.db.CustomChannelGroupEntity
import io.github.ravindren_sm.cindercast.profiles.db.CustomChannelGroupMemberEntity
import io.github.ravindren_sm.cindercast.provider.EpgProgramme
import io.github.ravindren_sm.cindercast.provider.LiveChannel
import io.github.ravindren_sm.cindercast.provider.LiveGenre
import io.github.ravindren_sm.cindercast.provider.PortalText
import io.github.ravindren_sm.cindercast.ui.components.ChannelLogo
import io.github.ravindren_sm.cindercast.ui.components.ChannelPreview
import io.github.ravindren_sm.cindercast.ui.components.Choice
import io.github.ravindren_sm.cindercast.ui.components.ChoicePicker
import io.github.ravindren_sm.cindercast.ui.components.DefaultsNotice
import io.github.ravindren_sm.cindercast.ui.components.DefaultsNoticeState
import io.github.ravindren_sm.cindercast.ui.components.FocusVariant
import io.github.ravindren_sm.cindercast.ui.components.HEART
import io.github.ravindren_sm.cindercast.ui.components.OsHeartIcon
import io.github.ravindren_sm.cindercast.ui.components.NowNextBlock
import io.github.ravindren_sm.cindercast.ui.components.OsFocusable
import io.github.ravindren_sm.cindercast.ui.components.QualityBadge
import io.github.ravindren_sm.cindercast.ui.components.TextEntryDialog
import io.github.ravindren_sm.cindercast.ui.components.onMenuKey
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.enterAt
import io.github.ravindren_sm.cindercast.ui.theme.Radii
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

sealed interface GenresState {
    data object Loading : GenresState
    data class Loaded(val all: List<LiveGenre>, val visible: List<LiveGenre>) : GenresState
    data class Failed(val message: String) : GenresState
}

/**
 * Everything the Live TV screen needs to survive opening a channel and coming back: the genres,
 * the selected genre (or custom group), the channels loaded so far and both scroll positions. Held by the app shell,
 * not by the screen, so leaving the screen does not throw the loaded pages away.
 */
class LiveBrowseState(private val catalog: LiveCatalog) {
    /** The group the viewer chose last (kept across restarts by the shell), or null; Live TV opens on it instead of "All". */
    var rememberedGroupId: () -> String? = { null }
    /** Called with the id of a group the viewer picked, so the shell can keep it. */
    var onGroupChosen: (String) -> Unit = {}

    var genresState: GenresState by mutableStateOf(GenresState.Loading)
        private set
    val allGenres: List<LiveGenre> get() = (genresState as? GenresState.Loaded)?.all.orEmpty()
    private var groupFilter: (LiveGenre) -> Boolean = { true }
    val genres: List<LiveGenre> get() = (genresState as? GenresState.Loaded)?.visible.orEmpty()
    val genresLoaded: Boolean get() = genresState is GenresState.Loaded
    val genresError: String? get() = (genresState as? GenresState.Failed)?.message
    var selected: Int by mutableIntStateOf(0)
        private set
    var selectedCustomGroupId: Long? by mutableStateOf(null)
        private set
    /** The selected group in the portal's own order (by channel number), loaded a page at a time. */
    var numbered: PagedChannels by mutableStateOf(PagedChannels { CatalogResult.Failed(LiveCatalog.NOT_CONNECTED) })
        private set
    /**
     * The channels on screen, which the player zaps through and the focus ids index: [numbered] until an A to Z sort of the
     * whole group has finished, then a complete sorted copy of it.
     */
    var channels: PagedChannels by mutableStateOf(numbered)
        private set
    /** The order chosen for the groups (kept while the viewer moves between groups). */
    var sort: ChannelSort by mutableStateOf(ChannelSort.NUMBER)
        private set
    var sortStatus: SortStatus by mutableStateOf(SortStatus.Idle)
        private set
    /** Bumped on every choice of sort, so choosing A to Z again retries a failed load. */
    var sortRequest: Int by mutableIntStateOf(0)
        private set

    val genreListState = LazyListState()
    val channelListState = LazyListState()

    /** Loads the genres and selects the first one ("All channels"). Blocking: call off the main thread. */
    fun loadGenres() {
        when (val r = catalog.genres()) {
            is CatalogResult.Ok -> androidx.compose.runtime.snapshots.Snapshot.withMutableSnapshot {
                genresState = GenresState.Loaded(all = r.value, visible = r.value.filter(groupFilter))
                select(rememberedIndex(), resetScroll = false, chosen = false)
            }
            is CatalogResult.Failed -> genresState = GenresState.Failed(r.message)
        }
    }

    /** Shows only the groups [filter] allows (null shows all). */
    fun applyGroupFilter(filter: ((LiveGenre) -> Boolean)?) {
        groupFilter = filter ?: { true }
        val loaded = genresState as? GenresState.Loaded ?: return
        genresState = loaded.copy(visible = loaded.all.filter(groupFilter))
        genreListState.requestScrollToItem((rememberedIndex() - 3).coerceAtLeast(0))   // else the list keeps its old place in the longer or shorter list
        select(rememberedIndex(), resetScroll = true, chosen = false)
    }

    /** Where the remembered group is in the shown groups, else the first ("All"). */
    private fun rememberedIndex(): Int = rememberedGroupId()?.let { id -> genres.indexOfFirst { it.id == id } }?.takeIf { it >= 0 } ?: 0

    /** Shows the channels of genre [index], from the first page. */
    fun select(index: Int, resetScroll: Boolean = true, chosen: Boolean = true) {
        val genre = genres.getOrNull(index) ?: return
        selected = index
        selectedCustomGroupId = null
        if (chosen) onGroupChosen(genre.id)
        numbered = PagedChannels { page -> catalog.channels(genre.id, page) }
        channels = numbered
        sortStatus = SortStatus.Idle
        if (resetScroll) channelListState.requestScrollToItem(0)
    }

    /** Selects [genre] by id even if the visible rail was filtered further (e.g., hidden categories). */
    fun selectGenre(genre: LiveGenre, resetScroll: Boolean = true, chosen: Boolean = true) {
        val idx = genres.indexOfFirst { it.id == genre.id }
        if (idx >= 0) {
            select(idx, resetScroll, chosen)
        } else {
            selectedCustomGroupId = null
            if (chosen) onGroupChosen(genre.id)
            numbered = PagedChannels { page -> catalog.channels(genre.id, page) }
            channels = numbered
            sortStatus = SortStatus.Idle
            if (resetScroll) channelListState.requestScrollToItem(0)
        }
    }

    fun selectCustomGroup(groupId: Long, resetScroll: Boolean = true) {
        selectedCustomGroupId = groupId
        if (resetScroll) channelListState.requestScrollToItem(0)
    }

    fun clearCustomGroupSelection() {
        selectedCustomGroupId = null
    }

    /** Chooses the order of the channel list. A to Z is carried out by [sortFully], which the screen runs. */
    fun changeSort(newSort: ChannelSort) {
        sort = newSort
        sortRequest++
        sortStatus = SortStatus.Idle
        channels = numbered
        channelListState.requestScrollToItem(0)
    }

    /**
     * Carries out an A to Z sort of the selected group: loads every page of it (up to [ChannelSorting.CAP] channels; a bigger
     * group stays in the portal's order and [sortStatus] says so), then replaces [channels] by a sorted copy.
     */
    suspend fun sortFully(): Boolean {
        if (sort != ChannelSort.NAME) return false
        val source = numbered
        withContext(Dispatchers.IO) { if (source.items.isEmpty() && !source.exhausted) source.loadNext() }
        val total = source.total
        if (total == null) { sortStatus = SortStatus.Failed(source.error ?: LiveCatalog.NO_CHANNELS); return false }
        if (!ChannelSorting.canSortFully(total)) { sortStatus = SortStatus.TooBig(total); return false }
        while (!source.exhausted) {
            sortStatus = SortStatus.Loading(source.items.size, total)
            val before = source.items.size
            withContext(Dispatchers.IO) { source.loadNext() }
            source.error?.let { sortStatus = SortStatus.Failed(it); return false }
            if (source.items.size == before && !source.exhausted) delay(50)
        }
        val sorted = withContext(Dispatchers.Default) { ChannelSorting.byName(source.items) }
        if (source !== numbered || sort != ChannelSort.NAME) return false
        channels = withContext(Dispatchers.Default) { PagedChannels.fixed(sorted) }
        sortStatus = SortStatus.Done
        return true
    }
}

/** Focus ids: the genre rail and the channel list use position, so Back can return to the exact row. */
fun genreFocusId(index: Int) = "genre-$index"
fun customGenreFocusId(groupId: Long) = "custom-genre-$groupId"
fun channelFocusId(index: Int) = "channel-$index"
/** The Sort and Mini-player buttons above the channel list. */
const val LIVE_SORT_ID = "live-sort"
const val LIVE_MINI_PLAYER_ID = "live-mini-player"

/** How near the end of the loaded channels the user gets before the next page is requested. */
private const val PREFETCH_ROWS = 6

/** Width of the genre rail and of the side panel (a 16:9 preview with the programme under it). The list takes what is left. */
private val RAIL_WIDTH = 400.dp
private val PANEL_WIDTH = 480.dp

private sealed interface LiveMenuTarget {
    data class Genre(val genre: LiveGenre, val focusId: String) : LiveMenuTarget
    data class CustomGroup(val group: CustomChannelGroupEntity, val focusId: String) : LiveMenuTarget
    data class Channel(val group: ChannelGroup, val focusId: String) : LiveMenuTarget
}

/**
 * Live TV: custom channel groups + portal genre rail on the left, duplicate-collapsed channels of the selected
 * group in the middle (picking the best working feed in `4K -> FHD -> HD -> SD` order), and a side panel for the
 * focused channel on the right.
 */
@Composable
fun LiveTvScreen(
    state: LiveBrowseState,
    connected: Boolean,
    memory: FocusMemory,
    onOpenChannel: (index: Int, channel: LiveChannel) -> Unit,
    isFavorite: (LiveChannel) -> Boolean = { false },
    onToggleFavorite: (LiveChannel) -> Unit = {},
    /** The group shown as a row on Home; Menu on a group in the rail opens Pin/Hide options. */
    pinnedGenreId: String? = null,
    onTogglePinGenre: (LiveGenre) -> Unit = {},
    /** When set, each channel row also shows what is on now and next (read from the portal as rows appear). */
    guide: GuideLoader? = null,
    /** Resolves a channel to a stream for the side panel's preview; null leaves the panel out. */
    playback: LivePlayback? = null,
    /** The portal address, to resolve channel logos that are sent as paths or file names. */
    portalUrl: String = "",
    healthRegistry: StreamHealthRegistry? = null,
    onOpenChannelGroup: ((group: ChannelGroup, groups: List<ChannelGroup>, index: Int) -> Unit)? = null,
    onOpenMultiView: ((LiveChannel) -> Unit)? = null,
    hiddenCategoryIds: Set<String> = emptySet(),
    onHideCategory: (LiveGenre) -> Unit = {},
    customGroups: List<CustomChannelGroupEntity> = emptyList(),
    customGroupMembers: List<CustomChannelGroupMemberEntity> = emptyList(),
    pinnedCustomGroupIds: Set<Long> = emptySet(),
    onCreateCustomGroup: (name: String, initialChannel: LiveChannel?) -> Unit = { _, _ -> },
    onToggleChannelInCustomGroup: (groupId: Long, channel: LiveChannel, add: Boolean) -> Unit = { _, _, _ -> },
    onTogglePinCustomGroup: (CustomChannelGroupEntity) -> Unit = {},
    onDeleteCustomGroup: (CustomChannelGroupEntity) -> Unit = {},
    miniPlayerActive: Boolean = false,
    onFocusMiniPlayer: (() -> Unit)? = null,
    /** Set when the saved search defaults narrow this screen (or were set aside for now). */
    defaultsNotice: DefaultsNoticeState? = null,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var picking by remember { mutableStateOf(false) }
    var menuTarget by remember { mutableStateOf<LiveMenuTarget?>(null) }
    var creatingGroupFor by remember { mutableStateOf<LiveChannel?>(null) }
    var createGroupDialogOpen by remember { mutableStateOf(false) }
    var focusedChannel: LiveChannel? by remember { mutableStateOf(null) }
    var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); nowSec = System.currentTimeMillis() / 1000 } }

    // Genres load once the session is connected (and again after a failed attempt on reconnect).
    LaunchedEffect(connected) {
        if (connected && !state.genresLoaded) withContext(Dispatchers.IO) { state.loadGenres() }
    }
    LaunchedEffect(state.numbered, state.sortRequest, state.genresLoaded) {
        focusedChannel = null
        if (!state.genresLoaded || state.sort != ChannelSort.NAME) return@LaunchedEffect
        if (state.sortFully()) {
            val inList = memory.focusedId?.startsWith("channel-") == true
            state.channelListState.scrollToItem(0)
            if (inList) { withFrameNanos { }; withFrameNanos { }; memory.tryFocus(channelFocusId(0)) }
        }
    }

    val visibleGenres = remember(state.genresState, hiddenCategoryIds) {
        state.genres.filterNot { it.id in hiddenCategoryIds }
    }
    val selectedGenreId = state.genres.getOrNull(state.selected)?.id
    val selectedVisibleIdx = visibleGenres.indexOfFirst { it.id == selectedGenreId }.coerceAtLeast(0)
    val activeCustomGroup = customGroups.firstOrNull { it.id == state.selectedCustomGroupId }
    val activeRailListIndex = activeCustomGroup?.let { cg ->
        customGroups.indexOfFirst { it.id == cg.id }.takeIf { it >= 0 }
    } ?: (customGroups.size + selectedVisibleIdx)
    val enterRailFocusId = activeCustomGroup?.let { customGenreFocusId(it.id) } ?: genreFocusId(selectedVisibleIdx)

    LaunchedEffect(state.genresState, hiddenCategoryIds) {
        if (state.genresLoaded && state.selectedCustomGroupId == null && selectedGenreId != null && selectedGenreId in hiddenCategoryIds) {
            visibleGenres.firstOrNull()?.let { state.selectGenre(it, resetScroll = false, chosen = false) }
        }
    }

    Box(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxSize()
                .enterAt(memory, setOf(androidx.compose.ui.focus.FocusDirection.Down, androidx.compose.ui.focus.FocusDirection.Right)) { enterRailFocusId }
                .padding(horizontal = Spacing.SafeHorizontal, vertical = Spacing.S2),
            horizontalArrangement = Arrangement.spacedBy(Spacing.S4),
        ) {
            // ---- genre + custom group rail ----
            Column(Modifier.width(RAIL_WIDTH).fillMaxHeight()) {
                defaultsNotice?.let { DefaultsNotice(it, memory) }
                when (val gs = state.genresState) {
                    is GenresState.Loaded -> LazyColumn(
                        state = state.genreListState,
                        verticalArrangement = Arrangement.spacedBy(Spacing.S1),
                        modifier = Modifier
                            .onFocusChanged { f ->
                                val rail = state.genreListState
                                if (!f.hasFocus && rail.layoutInfo.visibleItemsInfo.none { it.index == activeRailListIndex }) {
                                    rail.requestScrollToItem((activeRailListIndex - 3).coerceAtLeast(0))
                                }
                            }
                            .enterAt(memory) { enterRailFocusId },
                    ) {
                        if (customGroups.isNotEmpty()) {
                            itemsIndexed(customGroups, key = { _, cg -> "cg:${cg.id}" }, contentType = { _, _ -> "custom-group" }) { _, cg ->
                                val id = customGenreFocusId(cg.id)
                                val selected = state.selectedCustomGroupId == cg.id
                                val pinned = cg.id in pinnedCustomGroupIds
                                OsFocusable(
                                    id = id, memory = memory, variant = FocusVariant.ROW,
                                    modifier = Modifier.fillMaxWidth().onMenuKey {
                                        menuTarget = LiveMenuTarget.CustomGroup(cg, id)
                                    },
                                    onSelect = { state.selectCustomGroup(cg.id) },
                                ) { _ ->
                                    Text(
                                        cg.name + if (pinned) "  ✓" else "",
                                        style = Tokens.BodyLarge,
                                        color = if (selected) Tokens.AccentPrimary else Tokens.TextPrimary,
                                        maxLines = 1,
                                        modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1 + 4.dp),
                                    )
                                }
                            }
                        }
                        itemsIndexed(visibleGenres, key = { _, g -> g.id }, contentType = { _, _ -> "genre" }) { index, genre ->
                            val id = genreFocusId(index)
                            val isSelected = state.selectedCustomGroupId == null && genre.id == selectedGenreId
                            OsFocusable(
                                id = id, memory = memory, variant = FocusVariant.ROW,
                                modifier = Modifier.fillMaxWidth().onMenuKey {
                                    menuTarget = LiveMenuTarget.Genre(genre, id)
                                },
                                onSelect = { state.selectGenre(genre) },
                            ) { _ ->
                                Text(
                                    genre.title + if (genre.id == pinnedGenreId) "  ✓" else "",
                                    style = Tokens.BodyLarge,
                                    color = if (isSelected) Tokens.AccentPrimary else Tokens.TextPrimary,
                                    maxLines = 1,
                                    modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1 + 4.dp),
                                )
                            }
                        }
                    }
                    is GenresState.Failed -> RetryRow(gs.message, memory) {
                        scope.launch {
                            withContext(Dispatchers.IO) { state.loadGenres() }
                            if (state.genresLoaded) { withFrameNanos { }; memory.tryFocus(genreFocusId(0)) }
                        }
                    }
                    GenresState.Loading -> Message(if (connected) "Loading channel groups…" else "Waiting for the portal connection…")
                }
            }

            // ---- channel list ----
            Column(
                Modifier.weight(1f).fillMaxHeight().enterAt(memory) {
                    if (activeCustomGroup == null && state.channels.items.isEmpty()) LIVE_SORT_ID
                    else channelFocusId(state.channelListState.firstVisibleItemIndex)
                },
            ) {
                if (state.genresLoaded || activeCustomGroup != null) {
                    if (activeCustomGroup != null) {
                        val members = remember(customGroupMembers, activeCustomGroup.id) {
                            customGroupMembers
                                .filter { it.groupId == activeCustomGroup.id }
                                .sortedBy { it.position }
                                .map { m ->
                                    LiveChannel(
                                        id = m.channelId,
                                        number = m.channelNumber,
                                        name = m.channelName,
                                        cmd = m.playCmd,
                                        logo = m.logo,
                                    )
                                }
                        }
                        val groups = remember(members, healthRegistry) {
                            ChannelGrouping.group(members, healthRegistry)
                        }
                        CustomGroupChannelList(
                            group = activeCustomGroup,
                            groups = groups,
                            listState = state.channelListState,
                            memory = memory,
                            portalUrl = portalUrl,
                            nowSec = nowSec,
                            isFavorite = isFavorite,
                            guide = guide,
                            miniPlayerActive = miniPlayerActive,
                            onFocusMiniPlayer = onFocusMiniPlayer,
                            onOpenChannelGroup = { cg, all, idx ->
                                if (onOpenChannelGroup != null) onOpenChannelGroup(cg, all, idx)
                                else onOpenChannel(idx, cg.best)
                            },
                            onOpenChannelMenu = { cg, focusId -> menuTarget = LiveMenuTarget.Channel(cg, focusId) },
                            onFocusChange = { ch, focused ->
                                if (focused) focusedChannel = ch else if (focusedChannel?.id == ch.id) focusedChannel = null
                            },
                        )
                    } else {
                        ChannelList(
                            state = state,
                            memory = memory,
                            portalUrl = portalUrl,
                            nowSec = nowSec,
                            healthRegistry = healthRegistry,
                            onOpenChannel = onOpenChannel,
                            onOpenChannelGroup = onOpenChannelGroup,
                            isFavorite = isFavorite,
                            onOpenChannelMenu = { cg, focusId -> menuTarget = LiveMenuTarget.Channel(cg, focusId) },
                            guide = guide,
                            miniPlayerActive = miniPlayerActive,
                            onFocusMiniPlayer = onFocusMiniPlayer,
                            onOpenSort = { picking = true },
                            onFocusChange = { ch, focused ->
                                if (focused) focusedChannel = ch else if (focusedChannel?.id == ch.id) focusedChannel = null
                            },
                        )
                    }
                }
            }

            // ---- side panel (never focusable) ----
            if (playback != null && state.genresLoaded) ChannelPanel(focusedChannel, playback, guide, nowSec, portalUrl, isFavorite)
        }

        if (picking) {
            ChoicePicker(
                "Sort channels", ChannelSort.entries.map { Choice(it.name, if (it == ChannelSort.NUMBER) "Number (the portal's order)" else "A to Z") },
                setOf(state.sort.name), multi = false,
                note = "A to Z loads the whole group first, so it works for groups of up to ${ChannelSorting.CAP} channels; a bigger group stays in the portal's order.",
                memory = memory, returnFocusId = LIVE_SORT_ID,
                onToggle = { id -> state.changeSort(ChannelSort.valueOf(id)) }, onClose = { picking = false },
            )
        }

        menuTarget?.let { target ->
            when (target) {
                is LiveMenuTarget.Genre -> {
                    val isPinned = target.genre.id == pinnedGenreId
                    val options = buildList {
                        add(Choice("pin", if (isPinned) "Unpin from Home" else "Pin to Home"))
                        if (target.genre.id != LiveCatalog.ALL_ID) {
                            add(Choice("hide", "Hide category"))
                        }
                    }
                    ChoicePicker(
                        title = PortalText.decodeEntities(target.genre.title),
                        options = options,
                        selected = emptySet(),
                        multi = false,
                        note = "Hidden categories can be restored from Settings.",
                        memory = memory,
                        returnFocusId = target.focusId,
                        onToggle = { id ->
                            when (id) {
                                "pin" -> onTogglePinGenre(target.genre)
                                "hide" -> {
                                    if (state.genres.getOrNull(state.selected)?.id == target.genre.id) {
                                        val fallback = visibleGenres.firstOrNull { it.id != target.genre.id }
                                        if (fallback != null) state.selectGenre(fallback)
                                    }
                                    onHideCategory(target.genre)
                                }
                            }
                        },
                        onClose = { menuTarget = null },
                    )
                }
                is LiveMenuTarget.CustomGroup -> {
                    val isPinned = target.group.id in pinnedCustomGroupIds
                    val options = listOf(
                        Choice("pin", if (isPinned) "Unpin from Home" else "Pin to Home"),
                        Choice("delete", "Delete group"),
                    )
                    ChoicePicker(
                        title = target.group.name,
                        options = options,
                        selected = emptySet(),
                        multi = false,
                        note = "Custom channel group",
                        memory = memory,
                        returnFocusId = target.focusId,
                        onToggle = { id ->
                            when (id) {
                                "pin" -> onTogglePinCustomGroup(target.group)
                                "delete" -> {
                                    if (state.selectedCustomGroupId == target.group.id) {
                                        state.clearCustomGroupSelection()
                                    }
                                    onDeleteCustomGroup(target.group)
                                }
                            }
                        },
                        onClose = { menuTarget = null },
                    )
                }
                is LiveMenuTarget.Channel -> {
                    val cg = target.group
                    val fav = cg.feeds.any(isFavorite)
                    val options = buildList {
                        add(Choice("fav", if (fav) "Remove from favorites" else "Add to favorites"))
                        if (onOpenMultiView != null) {
                            add(Choice("multiview", "Open in Multi-view"))
                        }
                        for (g in customGroups) {
                            val inGroup = customGroupMembers.any { m ->
                                m.groupId == g.id && (m.channelId == cg.best.id || cg.feeds.any { it.id == m.channelId })
                            }
                            add(Choice("cg:${g.id}", if (inGroup) "Remove from ${g.name}" else "Add to ${g.name}"))
                        }
                        add(Choice("new_cg", "New custom group…"))
                    }
                    ChoicePicker(
                        title = ChannelNames.parse(PortalText.decodeEntities(cg.best.name)).display,
                        options = options,
                        selected = emptySet(),
                        multi = false,
                        note = if (cg.feeds.size > 1) "${cg.feeds.size} feeds grouped" else null,
                        memory = memory,
                        returnFocusId = target.focusId,
                        onToggle = { id ->
                            when {
                                id == "fav" -> {
                                    val favFeeds = cg.feeds.filter(isFavorite)
                                    if (favFeeds.isNotEmpty()) favFeeds.forEach(onToggleFavorite)
                                    else onToggleFavorite(cg.best)
                                }
                                id == "multiview" -> onOpenMultiView?.invoke(cg.best)
                                id == "new_cg" -> {
                                    creatingGroupFor = cg.best
                                    createGroupDialogOpen = true
                                }
                                id.startsWith("cg:") -> {
                                    val gid = id.removePrefix("cg:").toLongOrNull()
                                    if (gid != null) {
                                        val inGroup = customGroupMembers.any { m ->
                                            m.groupId == gid && (m.channelId == cg.best.id || cg.feeds.any { it.id == m.channelId })
                                        }
                                        onToggleChannelInCustomGroup(gid, cg.best, !inGroup)
                                    }
                                }
                            }
                        },
                        onClose = { menuTarget = null },
                    )
                }
            }
        }

        if (createGroupDialogOpen) {
            TextEntryDialog(
                title = "New custom group",
                note = "Enter a name for this channel group (e.g., Kids, News, Sunday Football).",
                label = "Group name",
                memory = memory,
                onSave = { name ->
                    createGroupDialogOpen = false
                    onCreateCustomGroup(name, creatingGroupFor)
                    creatingGroupFor = null
                },
                onCancel = {
                    createGroupDialogOpen = false
                    creatingGroupFor = null
                },
            )
        }
    }
}

@Composable
private fun ColumnScope.CustomGroupChannelList(
    group: CustomChannelGroupEntity,
    groups: List<ChannelGroup>,
    listState: LazyListState,
    memory: FocusMemory,
    portalUrl: String,
    nowSec: Long,
    isFavorite: (LiveChannel) -> Boolean,
    guide: GuideLoader?,
    miniPlayerActive: Boolean,
    onFocusMiniPlayer: (() -> Unit)?,
    onOpenChannelGroup: (ChannelGroup, List<ChannelGroup>, Int) -> Unit,
    onOpenChannelMenu: (ChannelGroup, String) -> Unit,
    onFocusChange: (LiveChannel, Boolean) -> Unit,
) {
    Row(Modifier.padding(bottom = Spacing.S1), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.S2)) {
        Text(group.name, style = Tokens.Body, color = Tokens.TextPrimary)
        Text("${groups.size} channels", style = Tokens.Body, color = Tokens.TextSecondary)
        if (miniPlayerActive && onFocusMiniPlayer != null) {
            OsFocusable(id = LIVE_MINI_PLAYER_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = onFocusMiniPlayer) { _ ->
                Text(
                    "Mini-player",
                    style = Tokens.Body,
                    color = Tokens.AccentPrimary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1),
                )
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        if (groups.isEmpty()) {
            Message("No channels in ${group.name}. Press Menu on any channel to add it here.")
        } else {
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(Spacing.S1)) {
                itemsIndexed(groups, key = { _, g -> g.key }, contentType = { _, _ -> "channel" }) { index, cg ->
                    ChannelRow(
                        index = index,
                        group = cg,
                        portalUrl = portalUrl,
                        nowSec = nowSec,
                        memory = memory,
                        onOpen = { onOpenChannelGroup(cg, groups, index) },
                        favorite = cg.feeds.any(isFavorite),
                        onMenu = { onOpenChannelMenu(cg, channelFocusId(index)) },
                        guide = guide,
                        onFocusChange = onFocusChange,
                    )
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.ChannelList(
    state: LiveBrowseState,
    memory: FocusMemory,
    portalUrl: String,
    nowSec: Long,
    healthRegistry: StreamHealthRegistry?,
    onOpenChannel: (Int, LiveChannel) -> Unit,
    onOpenChannelGroup: ((ChannelGroup, List<ChannelGroup>, Int) -> Unit)?,
    isFavorite: (LiveChannel) -> Boolean,
    onOpenChannelMenu: (ChannelGroup, String) -> Unit,
    guide: GuideLoader?,
    miniPlayerActive: Boolean,
    onFocusMiniPlayer: (() -> Unit)?,
    onOpenSort: () -> Unit,
    onFocusChange: (LiveChannel, Boolean) -> Unit,
) {
    val paged = state.channels
    val listState = state.channelListState
    val scope = rememberCoroutineScope()

    // Incremental collapsing preserves first-seen group order so rows above focus never shift during paging.
    var groups by remember(paged) {
        mutableStateOf(
            if (paged.items.isEmpty() || paged.items.size > 30) emptyList()
            else ChannelGrouping.group(paged.items, healthRegistry),
        )
    }
    LaunchedEffect(paged, paged.items.size, paged.exhausted, healthRegistry) {
        val snapshot = paged.items.toList()
        if (snapshot.isEmpty()) {
            groups = emptyList()
        } else {
            val prev = groups
            val exhausted = paged.exhausted
            groups = withContext(Dispatchers.Default) {
                if (exhausted && snapshot.size <= ChannelSorting.CAP) {
                    ChannelGrouping.group(snapshot, healthRegistry)
                } else {
                    ChannelGrouping.collapseIncremental(prev, snapshot, healthRegistry)
                }
            }
        }
    }

    LaunchedEffect(paged, groups.size, paged.items.size, paged.pageState) {
        if (paged.items.isEmpty() && !paged.exhausted) withContext(Dispatchers.IO) { paged.loadNext() }
        snapshotFlow {
            Triple(
                listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1,
                groups.size,
                paged.items.size,
            )
        }.collect { (lastVisible, groupCount, _) ->
            if (groupCount > 0 && lastVisible >= groupCount - PREFETCH_ROWS && !paged.exhausted && paged.error == null) {
                withContext(Dispatchers.IO) { paged.loadNext() }
            }
        }
    }

    Row(Modifier.padding(bottom = Spacing.S1), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.S2)) {
        Text(
            paged.total?.let {
                if (groups.isNotEmpty() && groups.size < paged.items.size) "%,d channels (${groups.size} grouped)".format(it)
                else "%,d channels".format(it)
            } ?: " ",
            style = Tokens.Body,
            color = Tokens.TextSecondary,
        )
        OsFocusable(id = LIVE_SORT_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = onOpenSort) { _ ->
            Text(
                "Sort: ${state.sort.label}", style = Tokens.Body, maxLines = 1,
                color = if (state.sort != ChannelSort.NUMBER) Tokens.AccentPrimary else Tokens.TextPrimary,
                modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1),
            )
        }
        if (miniPlayerActive && onFocusMiniPlayer != null) {
            OsFocusable(id = LIVE_MINI_PLAYER_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = onFocusMiniPlayer) { _ ->
                Text(
                    "Mini-player",
                    style = Tokens.Body,
                    color = Tokens.AccentPrimary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1),
                )
            }
        }
    }
    val status = ChannelSorting.statusText(state.sort, state.sortStatus)
    if (status.isNotEmpty()) {
        val warn = state.sortStatus is SortStatus.TooBig || state.sortStatus is SortStatus.Failed
        Text(status, style = Tokens.Body, color = if (warn) Tokens.StatusWarning else Tokens.TextSecondary, maxLines = 2, modifier = Modifier.padding(bottom = Spacing.S1))
    }
    Box(Modifier.fillMaxSize()) {
        if (paged.items.isEmpty() && paged.error == null && !paged.exhausted) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.S1)) {
                repeat(8) {
                    Box(Modifier.fillMaxWidth().height(72.dp).background(Tokens.Surface1, RoundedCornerShape(Radii.Md)))
                }
            }
        } else if (paged.items.isEmpty() && paged.error == null) {
            Message("No channels in this group.")
        } else {
            LazyColumn(state = listState, verticalArrangement = Arrangement.spacedBy(Spacing.S1)) {
                itemsIndexed(groups, key = { _, g -> g.key }, contentType = { _, _ -> "channel" }) { index, group ->
                    ChannelRow(
                        index = index,
                        group = group,
                        portalUrl = portalUrl,
                        nowSec = nowSec,
                        memory = memory,
                        onOpen = {
                            if (onOpenChannelGroup != null) {
                                onOpenChannelGroup(group, groups, index)
                            } else {
                                val rawIdx = paged.items.indexOfFirst { it.id == group.best.id }.coerceAtLeast(0)
                                onOpenChannel(rawIdx, group.best)
                            }
                        },
                        favorite = group.feeds.any(isFavorite),
                        onMenu = { onOpenChannelMenu(group, channelFocusId(index)) },
                        guide = guide,
                        onFocusChange = onFocusChange,
                    )
                }
                if (paged.error != null) {
                    item(key = "retry") {
                        RetryRow(paged.error!!, memory) {
                            scope.launch {
                                val before = groups.size
                                withContext(Dispatchers.IO) { paged.loadNext() }
                                if (paged.items.size > before) {
                                    listState.scrollToItem(maxOf(before - 3, 0))
                                    withFrameNanos { }
                                    memory.tryFocus(channelFocusId(before))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** One collapsed channel row: number, logo, cleaned name, quality badge, optional feed-count badge, heart, and now/next. */
@Composable
private fun ChannelRow(
    index: Int,
    group: ChannelGroup,
    portalUrl: String,
    nowSec: Long,
    memory: FocusMemory,
    onOpen: () -> Unit,
    favorite: Boolean,
    onMenu: () -> Unit,
    guide: GuideLoader?,
    onFocusChange: (LiveChannel, Boolean) -> Unit,
) {
    val channel = group.best
    val parsed = remember(channel.id, channel.name) { ChannelNames.parse(PortalText.decodeEntities(channel.name)) }
    val logoUrl = remember(channel.id, portalUrl) { ChannelLogoUrl.resolve(channel.logo, portalUrl) }
    OsFocusable(
        id = channelFocusId(index), memory = memory, variant = FocusVariant.ROW,
        modifier = Modifier.fillMaxWidth().onMenuKey(onMenu),
        onSelect = onOpen,
        onFocusChange = { f -> onFocusChange(channel, f) },
    ) { _ ->
        Row(Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1 + 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(channel.number, style = Tokens.Mono, color = Tokens.TextSecondary, maxLines = 1, modifier = Modifier.width(84.dp))
            ChannelLogo(logoUrl, Modifier.width(84.dp).height(52.dp))
            Column(Modifier.weight(1f).padding(start = Spacing.S2)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.S1)) {
                    Text(parsed.display, style = Tokens.BodyLarge, color = Tokens.TextPrimary, maxLines = 1, modifier = Modifier.weight(1f, fill = false))
                    parsed.quality?.let { QualityBadge(it) }
                    if (group.feeds.size > 1) {
                        Text(
                            "${group.feeds.size} feeds",
                            style = Tokens.Body,
                            color = Tokens.TextSecondary,
                            maxLines = 1,
                            modifier = Modifier
                                .border(1.dp, Tokens.Surface3, RoundedCornerShape(Radii.Sm))
                                .padding(horizontal = 8.dp),
                        )
                    }
                    if (favorite) OsHeartIcon(tint = Tokens.StatusError, size = 16.dp)
                }
                if (guide != null) NowNextBlockOrLine(channel, guide, nowSec)
            }
        }
    }
}

@Composable
private fun NowNextBlockOrLine(channel: LiveChannel, guide: GuideLoader, nowSec: Long) {
    NowNextLine(channel, guide, nowSec)
}

/**
 * The side panel for the channel under focus: a muted live picture (after focus has rested a moment), the channel's number,
 * name and badge, what is on now and next with a progress bar, and a hint. Plain content: the D-pad never lands here.
 */
@Composable
private fun ChannelPanel(
    channel: LiveChannel?, playback: LivePlayback, guide: GuideLoader?, nowSec: Long, portalUrl: String, isFavorite: (LiveChannel) -> Boolean,
) {
    var programmes: List<EpgProgramme>? by remember(channel?.id) { mutableStateOf(null) }
    LaunchedEffect(channel?.id) {
        if (channel != null && guide != null) { delay(300); programmes = withContext(Dispatchers.IO) { guide.load(channel) } }
    }
    Column(Modifier.width(PANEL_WIDTH).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(Spacing.S2)) {
        ChannelPreview(channel, playback)
        if (channel == null) {
            Text("Move to a channel to see its picture and what is on.", style = Tokens.Body, color = Tokens.TextSecondary)
        } else {
            val parsed = remember(channel.id, channel.name) { ChannelNames.parse(PortalText.decodeEntities(channel.name)) }
            val logoUrl = remember(channel.id, portalUrl) { ChannelLogoUrl.resolve(channel.logo, portalUrl) }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.S2)) {
                ChannelLogo(logoUrl, Modifier.width(84.dp).height(52.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.S1)) {
                        if (channel.number.isNotBlank()) Text(channel.number, style = Tokens.Mono, color = Tokens.AccentPrimary, maxLines = 1)
                        parsed.quality?.let { QualityBadge(it) }
                        if (isFavorite(channel)) OsHeartIcon(tint = Tokens.StatusError, size = 14.dp)
                    }
                    Text(parsed.display, style = Tokens.TitleMedium, color = Tokens.TextPrimary, maxLines = 2)
                }
            }
            NowNextBlock(channel, programmes, nowSec)
            Text("Live picture, no sound. Select opens the channel; Menu opens options.", style = Tokens.Body, color = Tokens.TextSecondary)
        }
    }
}

@Composable
private fun RetryRow(message: String, memory: FocusMemory, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.S1)) {
        Text(message, style = Tokens.BodyLarge, color = Tokens.StatusError)
        OsFocusable(id = "live-retry", memory = memory, variant = FocusVariant.BUTTON, onSelect = onRetry) { _ ->
            Text("Select to try again", style = Tokens.BodyLarge, color = Tokens.TextPrimary,
                modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1))
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(text, style = Tokens.BodyLarge, color = Tokens.TextSecondary)
}
