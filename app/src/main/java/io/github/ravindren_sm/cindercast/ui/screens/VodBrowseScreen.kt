package io.github.ravindren_sm.cindercast.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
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
import io.github.ravindren_sm.cindercast.data.LiveCatalog
import io.github.ravindren_sm.cindercast.data.BrowseSort
import io.github.ravindren_sm.cindercast.data.ContentPolicy
import io.github.ravindren_sm.cindercast.data.KidsRules
import io.github.ravindren_sm.cindercast.data.DefaultScope
import io.github.ravindren_sm.cindercast.provider.VodPage
import io.github.ravindren_sm.cindercast.data.IndexedTitles
import io.github.ravindren_sm.cindercast.data.PagedTitles
import io.github.ravindren_sm.cindercast.ui.components.Choice
import io.github.ravindren_sm.cindercast.ui.components.ChoicePicker
import io.github.ravindren_sm.cindercast.data.PosterUrl
import io.github.ravindren_sm.cindercast.data.VodCatalog
import io.github.ravindren_sm.cindercast.data.VodCategory
import io.github.ravindren_sm.cindercast.data.VodKind
import io.github.ravindren_sm.cindercast.provider.PortalText
import io.github.ravindren_sm.cindercast.provider.ShownRating
import io.github.ravindren_sm.cindercast.data.RatingLabels
import io.github.ravindren_sm.cindercast.data.RailRow
import io.github.ravindren_sm.cindercast.data.StreamingFolders
import io.github.ravindren_sm.cindercast.data.StreamingService
import io.github.ravindren_sm.cindercast.provider.VodItem
import io.github.ravindren_sm.cindercast.ui.components.DefaultsNotice
import io.github.ravindren_sm.cindercast.ui.components.DefaultsNoticeState
import io.github.ravindren_sm.cindercast.ui.components.FocusVariant
import io.github.ravindren_sm.cindercast.ui.components.HEART
import io.github.ravindren_sm.cindercast.ui.components.OsHeartIcon
import io.github.ravindren_sm.cindercast.ui.components.OsFocusable
import io.github.ravindren_sm.cindercast.ui.components.onMenuKey
import io.github.ravindren_sm.cindercast.ui.components.Poster
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.enterAt
import io.github.ravindren_sm.cindercast.ui.theme.Radii
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** What was chosen for one category (sort, genre, earliest year, language), kept between visits. Plain text in preferences. */
class BrowseViewStore(private val prefs: android.content.SharedPreferences) {
    class View(val sort: BrowseSort, val genre: String?, val yearFrom: Int?, val language: String?)
    private fun key(kind: VodKind, categoryId: String) = "browse-view-${kind.name}-$categoryId"
    fun get(kind: VodKind, categoryId: String): View? = prefs.getString(key(kind, categoryId), null)?.split("|")?.takeIf { it.size == 4 }?.let { p ->
        View(runCatching { BrowseSort.valueOf(p[0]) }.getOrDefault(BrowseSort.NEWEST), p[1].ifEmpty { null }, p[2].toIntOrNull(), p[3].ifEmpty { null })
    }
    fun put(kind: VodKind, categoryId: String, v: View) {
        val plain = v.sort == BrowseSort.NEWEST && v.genre == null && v.yearFrom == null && v.language == null
        prefs.edit().apply { if (plain) remove(key(kind, categoryId)) else putString(key(kind, categoryId), "${v.sort.name}|${v.genre.orEmpty()}|${v.yearFrom ?: ""}|${v.language.orEmpty()}") }.apply()
    }
}

/** State of the category list for one VOD tab. */
sealed interface CategoriesState {
    data object Loading : CategoriesState
    data class Loaded(val all: List<VodCategory>, val visible: List<VodCategory>) : CategoriesState
    data class Failed(val message: String) : CategoriesState
}

class VodBrowseState(private val catalog: VodCatalog, val kind: VodKind) {
    private var scope: DefaultScope? = null
    var categoriesState: CategoriesState by mutableStateOf(CategoriesState.Loading)
        private set
    val categories: List<VodCategory>
        get() = (categoriesState as? CategoriesState.Loaded)?.visible.orEmpty()
    val categoriesLoaded: Boolean
        get() = categoriesState is CategoriesState.Loaded
    val categoriesError: String?
        get() = (categoriesState as? CategoriesState.Failed)?.message
    var selected: Int by mutableIntStateOf(0)
        private set
    var titles: PagedTitles by mutableStateOf(PagedTitles { CatalogResult.Failed(LiveCatalog.NOT_CONNECTED) })
        private set

    var sort: BrowseSort by mutableStateOf(BrowseSort.NEWEST)
        private set
    var minRating: Double? by mutableStateOf(null)
        private set
    var hideUnrated: Boolean = false
    var genre: String? by mutableStateOf(null)
        private set
    var yearFrom: Int? by mutableStateOf(null)
        private set
    var language: String? by mutableStateOf(null)
        private set
    /** Titles are being left out as the portal's pages arrive, so the portal's total is not what the viewer can see. */
    val filteringPages: Boolean get() = !usingIndex && (minRating != null || scope?.active == true)
    /** What to say when a category comes out empty: which choice emptied it and how to undo it. */
    val emptyMessage: String
        get() = when {
            viewFilter || minRating != null -> "Nothing in this category matches the buttons above. Set them to any, or choose another category on the left."
            scope?.active == true -> "Nothing in this category matches your saved filters (${scope?.summary()}). Choose Show everything, above the categories."
            else -> "No titles in this category."
        }
    private val viewFilter: Boolean get() = genre != null || yearFrom != null || language != null
    var viewStore: BrowseViewStore? = null
    private fun remember() { categories.getOrNull(selected)?.let { viewStore?.put(kind, it.id, BrowseViewStore.View(sort, genre, yearFrom, language)) } }

    var indexed: IndexedTitles? = null
    var enricher: ((List<VodItem>) -> List<VodItem>)? = null
    var ready: (String) -> Boolean = { false }
    var usingIndex: Boolean by mutableStateOf(false)
        private set
    var sortUnavailable: Boolean by mutableStateOf(false)
        private set

    val categoryListState = LazyListState()
    val gridState = LazyGridState()

    private var hiddenCategoryIds: Set<String> = emptySet()

    /** Streaming-service folders (Netflix, Disney+) opened on the rail. Closed by default; kept while the app runs. */
    var expandedServices: Set<StreamingService> by mutableStateOf(emptySet())
        private set

    fun toggleService(service: StreamingService) {
        expandedServices = if (service in expandedServices) expandedServices - service else expandedServices + service
    }

    /** The rail's rows: the visible, non-hidden categories with each service's categories gathered in a folder. */
    fun railRows(shown: List<VodCategory> = categories.filterNot { it.id in hiddenCategoryIds }): List<RailRow> =
        StreamingFolders.rows(shown, expandedServices)

    /** Focus ID of the selected category's rail row, or of its folder's row when that folder is closed. */
    fun selectedRailFocusId(): String {
        val shown = categories.filterNot { it.id in hiddenCategoryIds }
        val row = StreamingFolders.rowOf(railRows(shown), categories.getOrNull(selected)?.id, shown)
        return categoryFocusId(row.coerceAtLeast(0))
    }

    /** Loads the categories and selects the first non-hidden one. Blocking: call off the main thread. */
    fun loadCategories(hiddenIds: Set<String> = hiddenCategoryIds) {
        hiddenCategoryIds = hiddenIds
        when (val r = catalog.categories(kind)) {
            is CatalogResult.Ok -> {
                val vis = visible(r.value)
                categoriesState = CategoriesState.Loaded(r.value, vis)
                val firstVisibleIdx = vis.indexOfFirst { it.id !in hiddenIds }.coerceAtLeast(0)
                select(firstVisibleIdx, resetScroll = false)
            }
            is CatalogResult.Failed -> categoriesState = CategoriesState.Failed(r.message)
        }
    }

    fun applyHiddenCategories(hiddenIds: Set<String>) {
        hiddenCategoryIds = hiddenIds
        val loaded = categoriesState as? CategoriesState.Loaded ?: return
        val curId = loaded.visible.getOrNull(selected)?.id
        if (curId != null && curId in hiddenIds) {
            val fallbackIdx = loaded.visible.indexOfFirst { it.id !in hiddenIds }
            if (fallbackIdx >= 0) select(fallbackIdx, resetScroll = true)
        }
    }

    /** Shows the titles of category [index], from the first page. */
    fun select(index: Int, resetScroll: Boolean = true) {
        if (categories.getOrNull(index) == null) return
        selected = index
        val saved = viewStore?.get(kind, categories[index].id)
        sort = saved?.sort ?: BrowseSort.NEWEST; genre = saved?.genre; yearFrom = saved?.yearFrom; language = saved?.language
        reload()
        if (resetScroll) gridState.requestScrollToItem(0)
    }

    fun selectCategory(category: VodCategory, resetScroll: Boolean = true) {
        val idx = categories.indexOfFirst { it.id == category.id }
        if (idx >= 0) select(idx, resetScroll)
    }

    fun changeSort(newSort: BrowseSort) { sort = newSort; remember(); reload(); gridState.requestScrollToItem(0) }
    fun changeGenre(value: String?) { genre = value; remember(); reload(); gridState.requestScrollToItem(0) }
    fun changeYearFrom(value: Int?) { yearFrom = value; remember(); reload(); gridState.requestScrollToItem(0) }
    fun changeLanguage(value: String?) { language = value; remember(); reload(); gridState.requestScrollToItem(0) }
    fun changeMinRating(value: Double?) { minRating = value; reload(); gridState.requestScrollToItem(0) }

    private var kids: KidsRules? = null
    val isKidsList: Boolean get() = kids != null
    private var categoryRule: (VodCategory) -> Boolean = { true }

    private fun visible(all: List<VodCategory>): List<VodCategory> {
        val allowed = all.filter(categoryRule)
        return scope?.takeIf { it.active }?.let { sc -> allowed.filter(sc::categoryAllowed) } ?: allowed
    }

    /** Sets which categories the profile may see (called when the profile changes); the list is rebuilt from the first category. */
    fun applyCategoryRule(rule: (VodCategory) -> Boolean) {
        categoryRule = rule
        val loaded = categoriesState as? CategoriesState.Loaded ?: return
        categoriesState = loaded.copy(visible = visible(loaded.all))
        select(0, resetScroll = true)
    }

    /** Applies (or, with null, removes) the saved search defaults to this list: fewer categories, and a filter on each title. */
    fun applyScope(newScope: DefaultScope?) {
        scope = newScope
        val loaded = categoriesState as? CategoriesState.Loaded ?: return
        categoriesState = loaded.copy(visible = visible(loaded.all))
        categoryListState.requestScrollToItem(0)   // else the list keeps its old place, part-way down the longer list
        select(0, resetScroll = true)
    }

    /** Takes the profile's default rating floor (called when Settings changes it and when the screen starts). */
    fun applyProfilePolicy(policy: ContentPolicy) { minRating = policy.minRating; hideUnrated = policy.hideUnrated; kids = policy.kids; if (categoriesLoaded) reload() }

    /** Drops the loaded pages (memory is tight while a video plays); the list is rebuilt, from its first page, when the tab is shown again. */
    fun release() { if (categoriesLoaded) { reload(); gridState.requestScrollToItem(0) } }

    /** Builds the list for the selected category: from the device copy when a sort, a rating floor or a default needs it and it is complete, else from the portal. */
    private fun reload() {
        val category = categories.getOrNull(selected) ?: run { titles = PagedTitles { CatalogResult.Ok(VodPage(1, emptyList(), 0, 14)) }; return }
        val policy = ContentPolicy(minRating, hideUnrated, kids)
        val sc = scope?.takeIf { it.active }
        val local = indexed
        val haveCopy = local != null && kids == null && ready(category.id)
        val genres = genre?.let { listOf(it) } ?: sc?.indexGenres
        val deviceCanDoIt = sc == null || sc.indexGenres != null || genre != null
        if (haveCopy && deviceCanDoIt && (sort != BrowseSort.NEWEST || policy.active || sc != null || viewFilter)) {
            usingIndex = true; sortUnavailable = false
            val floor = listOfNotNull(policy.minRating, sc?.minRating).maxOrNull()
            val effective = ContentPolicy(floor, policy.hideUnrated || sc?.minRating != null)
            titles = PagedTitles { page -> local!!.page(category.id, sort, effective, page, genres.orEmpty(), yearFrom, language) }
        } else {
            usingIndex = false; sortUnavailable = sort != BrowseSort.NEWEST || viewFilter
            titles = PagedTitles(keep = { policy.passes(it) && (sc?.titlePasses(it) ?: true) }) { page -> catalog.titles(category.id, page).let { r -> if (r is CatalogResult.Ok && enricher != null) CatalogResult.Ok(VodPage(r.value.page, enricher!!(r.value.items), r.value.totalItems, r.value.pageSize)) else r } }
        }
    }
}

fun categoryFocusId(index: Int) = "vodcat-$index"
fun titleFocusId(index: Int) = "title-$index"

internal const val COLUMNS = 5
private const val PREFETCH_TITLES = 10   // two rows ahead

/** A VOD tab: category rail on the left, a paged poster grid on the right, titles loaded as the user nears the end. */
@Composable
fun VodBrowseScreen(
    state: VodBrowseState,
    connected: Boolean,
    portalUrl: String,
    memory: FocusMemory,
    onOpen: (index: Int, item: VodItem) -> Unit,
    isFavorite: (VodItem) -> Boolean = { false },
    /** Categories shown as "New in ..." rows on Home; Menu on a category rail row offers Pin or Hide. */
    isPinned: (VodCategory) -> Boolean = { false },
    onTogglePin: (VodCategory) -> Unit = {},
    hiddenCategoryIds: Set<String> = emptySet(),
    onHideCategory: (VodCategory) -> Unit = {},
    /** Set when the saved search defaults narrow this screen (or were set aside for now). */
    defaultsNotice: DefaultsNoticeState? = null,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    var picker by remember(state) { mutableIntStateOf(0) }       // 0 none, 1 sort, 2 rating floor, 3 genre, 4 earliest year, 5 language
    var categoryMenu by remember(state) { mutableStateOf<Pair<VodCategory, String>?>(null) }

    LaunchedEffect(connected, state) {
        if (connected && !state.categoriesLoaded) withContext(Dispatchers.IO) { state.loadCategories(hiddenCategoryIds) }
    }
    LaunchedEffect(state, hiddenCategoryIds) {
        state.applyHiddenCategories(hiddenCategoryIds)
    }

    val shownCategories = remember(state.categoriesState, hiddenCategoryIds) {
        state.categories.filterNot { it.id in hiddenCategoryIds }
    }
    val selectedCategoryId = state.categories.getOrNull(state.selected)?.id
    // Rail rows: categories, with each streaming service's categories gathered under a folder row (Netflix, Disney+).
    val railRows = remember(shownCategories, state.expandedServices) { state.railRows(shownCategories) }
    // The row focus returns to: the selected category's, or its folder's when that folder is closed.
    val selectedVisibleIdx = StreamingFolders.rowOf(railRows, selectedCategoryId, shownCategories).coerceAtLeast(0)

    Box(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxSize()
                .enterAt(memory, setOf(androidx.compose.ui.focus.FocusDirection.Down, androidx.compose.ui.focus.FocusDirection.Right)) { categoryFocusId(selectedVisibleIdx) }
                .padding(horizontal = Spacing.SafeHorizontal, vertical = Spacing.S2),
            horizontalArrangement = Arrangement.spacedBy(Spacing.S4),
        ) {
            Column(Modifier.width(440.dp).fillMaxHeight()) {
                defaultsNotice?.let { DefaultsNotice(it, memory) }
                when (val cs = state.categoriesState) {
                    is CategoriesState.Loaded -> {
                        if (shownCategories.isEmpty()) {
                            Message("No categories.")
                        } else {
                            LazyColumn(
                                state = state.categoryListState, verticalArrangement = Arrangement.spacedBy(Spacing.S1),
                                modifier = Modifier
                                    .onFocusChanged { f ->
                                        val rail = state.categoryListState
                                        if (!f.hasFocus && rail.layoutInfo.visibleItemsInfo.none { it.index == selectedVisibleIdx }) {
                                            rail.requestScrollToItem((selectedVisibleIdx - 3).coerceAtLeast(0))
                                        }
                                    }
                                    .enterAt(memory) { categoryFocusId(selectedVisibleIdx) },
                            ) {
                                itemsIndexed(
                                    railRows,
                                    key = { _, r -> when (r) { is RailRow.Folder -> "folder-${r.service.name}"; is RailRow.Category -> r.category.id } },
                                    contentType = { _, r -> if (r is RailRow.Folder) "vod-folder" else "vod-cat" },
                                ) { index, row ->
                                    val id = categoryFocusId(index)
                                    when (row) {
                                        is RailRow.Folder -> {
                                            // A folder row: Select opens or closes it. Accent when the selected category is inside a closed folder.
                                            val holdsSelected = !row.expanded && index == selectedVisibleIdx
                                            OsFocusable(
                                                id = id, memory = memory, variant = FocusVariant.ROW,
                                                modifier = Modifier.fillMaxWidth(),
                                                onSelect = { state.toggleService(row.service) },
                                            ) { _ ->
                                                Text(
                                                    "${if (row.expanded) "▾" else "▸"}  ${row.service.label}  (${row.count})", style = Tokens.BodyLarge, maxLines = 1,
                                                    color = if (holdsSelected) Tokens.AccentPrimary else Tokens.TextPrimary,
                                                    modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1 + 4.dp),
                                                )
                                            }
                                        }
                                        is RailRow.Category -> {
                                            val category = row.category
                                            val isSelected = category.id == selectedCategoryId
                                            OsFocusable(
                                                id = id, memory = memory, variant = FocusVariant.ROW,
                                                modifier = Modifier.fillMaxWidth().onMenuKey { categoryMenu = category to id },
                                                onSelect = { state.selectCategory(category) },
                                            ) { _ ->
                                                Text(
                                                    row.label + if (isPinned(category)) "  ✓" else "", style = Tokens.BodyLarge, maxLines = 1,
                                                    color = if (isSelected) Tokens.AccentPrimary else Tokens.TextPrimary,
                                                    // Categories inside a folder are indented under it.
                                                    modifier = Modifier.padding(start = Spacing.S2 + if (row.service != null) Spacing.S4 else 0.dp, end = Spacing.S2, top = Spacing.S1 + 4.dp, bottom = Spacing.S1 + 4.dp),
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    is CategoriesState.Failed -> RetryText(cs.message, memory) {
                        scope.launch {
                            withContext(Dispatchers.IO) { state.loadCategories(hiddenCategoryIds) }
                            if (state.categoriesLoaded) { withFrameNanos { }; memory.tryFocus(categoryFocusId(0)) }
                        }
                    }
                    CategoriesState.Loading -> Message(if (connected) "Loading categories…" else "Waiting for the portal connection…")
                }
            }

            Column(Modifier.weight(1f).fillMaxHeight()) {
                if (state.categoriesState is CategoriesState.Loaded && shownCategories.isNotEmpty()) {
                    TitleGrid(state, portalUrl, memory, onOpen, isFavorite) { picker = it }
                }
            }
        }
        when (picker) {
            1 -> {
                val category = state.categories.getOrNull(state.selected)
                val copy = category != null && state.indexed != null && state.ready(category.id)
                ChoicePicker(
                    "Sort", BrowseSort.entries.map { Choice(it.name, it.label + if (it.needsIndex && !copy) "  (needs the title index)" else "") }, setOf(state.sort.name), multi = false,
                    note = if (copy) "Sorted on this device from the saved title list." else "Only the portal's order (newest added) is available until the title index has this category: Settings, Search, Build.",
                    memory = memory, returnFocusId = BROWSE_SORT_ID, onToggle = { id -> state.changeSort(BrowseSort.valueOf(id)) }, onClose = { picker = 0 },
                )
            }
            3 -> ChoicePicker(
                "Genre", listOf(Choice("any", "Any genre")) + GENRES.map { Choice(it, it) }, setOf(state.genre ?: "any"), multi = false,
                note = "From the saved title list (portal genres, or the online tags). Needs the title index for this category.",
                memory = memory, returnFocusId = BROWSE_GENRE_ID, onToggle = { id -> state.changeGenre(id.takeIf { it != "any" }) }, onClose = { picker = 0 },
            )
            4 -> ChoicePicker(
                "Released since", listOf(Choice("any", "Any year")) + YEAR_STEPS.map { Choice("$it", "$it or later") }, setOf(state.yearFrom?.toString() ?: "any"), multi = false,
                note = "Titles with no year are left out when a year is chosen.",
                memory = memory, returnFocusId = BROWSE_YEAR_ID, onToggle = { id -> state.changeYearFrom(id.toIntOrNull()) }, onClose = { picker = 0 },
            )
            5 -> ChoicePicker(
                "Original language", listOf(Choice("any", "Any language")) + LANGUAGES.map { Choice(it.first, it.second) }, setOf(state.language ?: "any"), multi = false,
                note = "The title's original language from the online tags, so it only covers titles the tag check matched.",
                memory = memory, returnFocusId = BROWSE_LANG_ID, onToggle = { id -> state.changeLanguage(id.takeIf { it != "any" }) }, onClose = { picker = 0 },
            )
            2 -> ChoicePicker(
                "Hide titles rated below", listOf(Choice("any", "Show everything")) + ContentPolicy.STEPS.map { Choice("$it", "${"%.0f".format(it)}") },
                setOf(state.minRating?.toString() ?: "any"), multi = false,
                note = "The portal's rating: IMDb when it has one, otherwise Kinopoisk. This view only; the default is in Settings.",
                memory = memory, returnFocusId = BROWSE_RATING_ID, onToggle = { id -> state.changeMinRating(id.toDoubleOrNull()) }, onClose = { picker = 0 },
            )
        }
        categoryMenu?.let { (cat, returnFocus) ->
            val pinned = isPinned(cat)
            ChoicePicker(
                title = PortalText.decodeEntities(cat.title),
                options = buildList {
                    add(Choice("pin", if (pinned) "Unpin from Home" else "Pin to Home"))
                    if (cat.id != "*") add(Choice("hide", "Hide category"))
                },
                selected = emptySet(),
                multi = false,
                note = "Hidden categories can be restored from Settings.",
                memory = memory,
                returnFocusId = returnFocus,
                onToggle = { id ->
                    when (id) {
                        "pin" -> onTogglePin(cat)
                        "hide" -> {
                            if (selectedCategoryId == cat.id) {
                                shownCategories.firstOrNull { it.id != cat.id }?.let { state.selectCategory(it) }
                            }
                            onHideCategory(cat)
                        }
                    }
                },
                onClose = { categoryMenu = null },
            )
        }
    }
}

const val BROWSE_SORT_ID = "browse-sort"
const val BROWSE_RATING_ID = "browse-rating"
const val BROWSE_GENRE_ID = "browse-genre"
const val BROWSE_YEAR_ID = "browse-year"
const val BROWSE_LANG_ID = "browse-language"
private val LANGUAGES = listOf("en" to "English", "hi" to "Hindi", "ta" to "Tamil", "te" to "Telugu", "ml" to "Malayalam", "kn" to "Kannada", "bn" to "Bengali", "pa" to "Punjabi", "mr" to "Marathi",
    "ko" to "Korean", "ja" to "Japanese", "zh" to "Chinese", "es" to "Spanish", "fr" to "French", "de" to "German", "it" to "Italian", "pt" to "Portuguese", "ru" to "Russian", "tr" to "Turkish", "ar" to "Arabic")
private val GENRES = listOf("Action", "Adventure", "Animation", "Comedy", "Crime", "Documentary", "Drama", "Family", "Fantasy", "History", "Horror", "Music", "Mystery", "Romance", "Science Fiction", "Thriller", "War", "Western")
private val YEAR_STEPS = listOf(2020, 2010, 2000, 1990, 1980)

@Composable
private fun ColumnScope.TitleGrid(state: VodBrowseState, portalUrl: String, memory: FocusMemory, onOpen: (Int, VodItem) -> Unit, isFavorite: (VodItem) -> Boolean, onOpenPicker: (Int) -> Unit) {
    val paged = state.titles
    val gridState = state.gridState
    val scope = rememberCoroutineScope()
    val pending = remember { GridMove() }

    LaunchedEffect(paged) {
        // A strict filter can leave several pages in a row empty: read on until one screen is filled or the category ends.
        while (paged.items.size < PREFETCH_TITLES && !paged.exhausted && paged.error == null) withContext(Dispatchers.IO) { paged.loadNext() }
        snapshotFlow { (gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: -1) to paged.items.size }
            .collect { (lastVisible, loaded) ->
                if (loaded > 0 && lastVisible >= loaded - PREFETCH_TITLES && !paged.exhausted && paged.error == null) {
                    withContext(Dispatchers.IO) { paged.loadNext() }
                }
            }
    }

    Row(Modifier.padding(bottom = Spacing.S1), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Spacing.S2)) {
        Text(if (state.isKidsList) "%,d%s titles".format(paged.items.size, if (paged.exhausted) "" else "+") else (paged.total?.let { if (state.filteringPages) "%,d of %,d titles".format(paged.items.size, it) else "%,d titles".format(it) } ?: " "), style = Tokens.Body, color = Tokens.TextSecondary)
        OsFocusable(id = BROWSE_SORT_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = { onOpenPicker(1) }) { _ ->
            Text("Sort: ${state.sort.label}", style = Tokens.Body, color = if (state.sort != BrowseSort.NEWEST) Tokens.AccentPrimary else Tokens.TextPrimary, maxLines = 1,
                modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1))
        }
        OsFocusable(id = BROWSE_RATING_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = { onOpenPicker(2) }) { _ ->
            Text(state.minRating?.let { "Rating: ${"%.0f".format(it)}+" } ?: "Rating: any", style = Tokens.Body,
                color = if (state.minRating != null) Tokens.AccentPrimary else Tokens.TextPrimary, maxLines = 1,
                modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1))
        }
        OsFocusable(id = BROWSE_GENRE_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = { onOpenPicker(3) }) { _ ->
            Text(state.genre?.let { "Genre: $it" } ?: "Genre: any", style = Tokens.Body, color = if (state.genre != null) Tokens.AccentPrimary else Tokens.TextPrimary, maxLines = 1,
                modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1))
        }
        OsFocusable(id = BROWSE_LANG_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = { onOpenPicker(5) }) { _ ->
            Text(state.language?.let { c -> "Language: " + (LANGUAGES.firstOrNull { it.first == c }?.second ?: c) } ?: "Language: any", style = Tokens.Body, color = if (state.language != null) Tokens.AccentPrimary else Tokens.TextPrimary, maxLines = 1,
                modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1))
        }
        OsFocusable(id = BROWSE_YEAR_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = { onOpenPicker(4) }) { _ ->
            Text(state.yearFrom?.let { "Year: $it+" } ?: "Year: any", style = Tokens.Body, color = if (state.yearFrom != null) Tokens.AccentPrimary else Tokens.TextPrimary, maxLines = 1,
                modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1))
        }
    }
    when {
        state.sortUnavailable -> Text("Sorting and filtering this category need the title index (Settings). Showing the portal's order, unfiltered.", style = Tokens.Body, color = Tokens.StatusWarning)
        state.usingIndex -> Text("Sorted on this device", style = Tokens.Body, color = Tokens.TextSecondary)
    }
    Box(Modifier.fillMaxSize()) {
        when {
            paged.items.isEmpty() && paged.error == null && !paged.exhausted -> Column(verticalArrangement = Arrangement.spacedBy(Spacing.S3)) {
                repeat(2) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Spacing.S3)) {
                        repeat(COLUMNS) {
                            Box(Modifier.weight(1f).aspectRatio(2f / 3f).background(Tokens.Surface1, RoundedCornerShape(Radii.Md)))
                        }
                    }
                }
            }
            paged.items.isEmpty() && paged.error == null -> Message(state.emptyMessage)
            paged.items.isEmpty() -> RetryText(paged.error!!, memory) { scope.launch { withContext(Dispatchers.IO) { paged.loadNext() } } }
            else -> LazyVerticalGrid(
                columns = GridCells.Fixed(COLUMNS), state = gridState,
                modifier = Modifier.enterAt(memory) { titleFocusId(gridState.firstVisibleItemIndex) },
                contentPadding = Spacing.CardRow,
                horizontalArrangement = Arrangement.spacedBy(Spacing.S2), verticalArrangement = Arrangement.spacedBy(Spacing.S2),
            ) {
                itemsIndexed(paged.items, key = { _, t -> t.id }, contentType = { _, _ -> "vod-poster" }) { index, item ->
                    TitleCard(index, item, portalUrl, memory, onOpen, isFavorite(item), onVertical = { from, down -> moveInGrid(from, down, paged.items.lastIndex, gridState, memory, scope, pending) })
                }
                if (paged.error != null) {
                    item(key = "retry", span = { androidx.compose.foundation.lazy.grid.GridItemSpan(COLUMNS) }) {
                        RetryText(paged.error!!, memory) { scope.launch { withContext(Dispatchers.IO) { paged.loadNext() } } }
                    }
                }
            }
        }
    }
}

@Composable
internal fun TitleCard(
    index: Int, item: VodItem, portalUrl: String, memory: FocusMemory, onOpen: (Int, VodItem) -> Unit, favorite: Boolean,
    onVertical: (from: Int, down: Boolean) -> Boolean,
) {
    OsFocusable(
        id = titleFocusId(index), memory = memory, variant = FocusVariant.CARD,
        modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
            if (e.type == KeyEventType.KeyDown && (e.key == Key.DirectionDown || e.key == Key.DirectionUp)) onVertical(index, e.key == Key.DirectionDown) else false
        },
        onSelect = { onOpen(index, item) },
    ) { _ ->
        Column {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
                Poster(PosterUrl.resolve(item.posterUri, portalUrl), Modifier.fillMaxSize(), targetWidthPx = 300)
                item.shownRating?.let { RatingBadge(it, Modifier.align(Alignment.TopEnd).padding(Spacing.S1)) }
                if (favorite) OsHeartIcon(tint = Tokens.StatusError, size = 18.dp, modifier = Modifier.align(Alignment.TopStart).padding(Spacing.S1))
            }
            Text(
                PortalText.decodeEntities(item.name), style = Tokens.Body, color = Tokens.TextPrimary, maxLines = 2,
                modifier = Modifier.padding(horizontal = Spacing.S1, vertical = Spacing.S1),
            )
        }
    }
}

/** A rating on a card: a star for IMDb, "KP" for Kinopoisk, "TMDB" for the online tags' score. Shown only for a real value. */
@Composable
fun RatingBadge(rating: ShownRating, modifier: Modifier = Modifier) {
    Text(
        RatingLabels.badge(rating), style = Tokens.Body, color = Tokens.StatusWarning, maxLines = 1,
        modifier = modifier
            .background(Tokens.BgCanvas.copy(alpha = 0.8f), RoundedCornerShape(Radii.Sm))
            .padding(horizontal = Spacing.S1, vertical = 2.dp),
    )
}

@Composable
private fun RetryText(message: String, memory: FocusMemory, onRetry: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Spacing.S1)) {
        Text(message, style = Tokens.BodyLarge, color = Tokens.StatusError)
        OsFocusable(id = "vod-retry", memory = memory, variant = FocusVariant.BUTTON, onSelect = onRetry) { _ ->
            Text("Select to try again", style = Tokens.BodyLarge, color = Tokens.TextPrimary,
                modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1))
        }
    }
}

@Composable
private fun Message(text: String) {
    Text(text, style = Tokens.BodyLarge, color = Tokens.TextSecondary)
}

internal fun moveInGrid(from: Int, down: Boolean, last: Int, gridState: LazyGridState, memory: FocusMemory, scope: kotlinx.coroutines.CoroutineScope, pending: GridMove): Boolean {
    val now = System.nanoTime()
    val base = if (pending.target >= 0 && now - pending.at < GridMove.WINDOW_NANOS) pending.target else from
    var target = base + if (down) COLUMNS else -COLUMNS
    if (target < 0) { pending.target = -1; return false }
    if (target > last) {
        if (base / COLUMNS >= last / COLUMNS) return true
        target = last
    }
    pending.target = target; pending.at = now
    if (!memory.tryFocus(titleFocusId(target))) {
        scope.launch { gridState.scrollToItem(target); androidx.compose.runtime.withFrameNanos { }; memory.tryFocus(titleFocusId(target)) }
    }
    return true
}

internal class GridMove {
    var target = -1
    var at = 0L
    companion object { const val WINDOW_NANOS = 400_000_000L }
}
