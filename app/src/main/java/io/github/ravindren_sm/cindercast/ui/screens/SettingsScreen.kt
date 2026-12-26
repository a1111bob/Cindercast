package io.github.ravindren_sm.cindercast.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.AppearanceSettings
import io.github.ravindren_sm.cindercast.data.ClockWeatherPlacement
import io.github.ravindren_sm.cindercast.data.FontPreset
import io.github.ravindren_sm.cindercast.data.HomeLayout
import io.github.ravindren_sm.cindercast.data.IdleTimeoutPreset
import io.github.ravindren_sm.cindercast.data.IndexStatus
import io.github.ravindren_sm.cindercast.data.NavLayout
import io.github.ravindren_sm.cindercast.data.StylePreset
import io.github.ravindren_sm.cindercast.data.TextScalePreset
import io.github.ravindren_sm.cindercast.data.ThemePreset
import io.github.ravindren_sm.cindercast.ui.components.Choice
import io.github.ravindren_sm.cindercast.ui.components.ChoicePicker
import io.github.ravindren_sm.cindercast.ui.components.FocusVariant
import io.github.ravindren_sm.cindercast.ui.components.OsFocusable
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.enterAt
import io.github.ravindren_sm.cindercast.ui.focus.keepHorizontalFocus
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens

fun settingFocusId(i: Int) = "setting-$i"
fun settingRailFocusId(i: Int) = "setting-rail-$i"

/** What Settings shows and can do. The shell fills it in so this screen holds no storage code. */
class SettingsModel(
    val portalStatus: String,
    val index: IndexStatus,
    val defaultFilters: String?,
    val autoPlayNext: Boolean,
    val posterCacheMb: Int,
    val version: String,
    val onChangePortal: () -> Unit,
    val onBuildIndex: () -> Unit,
    val onPauseIndex: () -> Unit,
    val onClearIndex: () -> Unit,
    val onClearDefaultFilters: () -> Unit,
    val onClearRecentSearches: () -> Unit,
    val onClearHistory: () -> Unit,
    val onClearFavorites: () -> Unit,
    val onToggleAutoPlay: () -> Unit,
    val onClearPosterCache: () -> Unit,
    val contentPolicy: io.github.ravindren_sm.cindercast.data.ContentPolicy,
    val onSetMinRating: (Double?) -> Unit,
    val onToggleHideUnrated: () -> Unit,
    val orderByStats: Boolean,
    val statsSummary: String,
    val onToggleOrderByStats: () -> Unit,
    val onResetStats: () -> Unit,
    val applyDefaultsEverywhere: Boolean,
    val defaultsSummary: String,
    val onToggleApplyDefaults: () -> Unit,
    val profileSummary: String,
    val onSwitchProfile: () -> Unit,
    val onManageProfiles: () -> Unit,
    val tagStatus: io.github.ravindren_sm.cindercast.data.tmdb.TaggerStatus,
    val onSetTagKey: () -> Unit,
    val onToggleTagging: () -> Unit,
    val onClearTags: () -> Unit,
    val imdbWithId: Int,
    val imdbScored: Int,
    val imdbBusy: Boolean,
    val imdbMessage: String?,
    val onDownloadImdb: () -> Unit,
    val onClearImdb: () -> Unit,
    /** Whether this build offers IMDb's ratings file (release builds do not). */
    val imdbOffered: Boolean = true,
    val updateStatus: io.github.ravindren_sm.cindercast.data.UpdateStatus = io.github.ravindren_sm.cindercast.data.UpdateStatus.Idle,
    val onCheckUpdates: () -> Unit = {},
    val hiddenCategories: List<io.github.ravindren_sm.cindercast.profiles.db.HiddenCategoryEntity> = emptyList(),
    val onUnhideCategory: (io.github.ravindren_sm.cindercast.profiles.db.HiddenCategoryEntity) -> Unit = {},
    val backupSummary: String = "Save or restore profiles, favorites, watch history, and settings",
    val onExportBackup: () -> Unit = {},
    val onRestoreBackup: () -> Unit = {},
    val onInstallUpdate: (() -> Unit)? = null,
    val updateDownloading: Boolean = false,
    val updateDownloadProgress: String? = null,
    val updateInstallMessage: String? = null,
    val lastKnownGoodVersion: String? = null,
    val onOpenRollback: () -> Unit = {},
    val backgroundSportsGuide: Boolean = false,
    val onToggleBackgroundSportsGuide: () -> Unit = {},
    val appearance: AppearanceSettings = AppearanceSettings.DEFAULT,
    val onSelectStylePreset: (StylePreset) -> Unit = {},
    val onSelectNavLayout: (NavLayout) -> Unit = {},
    val onSelectHomeLayout: (HomeLayout) -> Unit = {},
    val onSelectThemePreset: (ThemePreset) -> Unit = {},
    val onSelectFontPreset: (FontPreset) -> Unit = {},
    val onSelectTextScale: (TextScalePreset) -> Unit = {},
    val onSelectClockWeatherPlacement: (ClockWeatherPlacement) -> Unit = {},
    val onEditWeatherLocation: () -> Unit = {},
    val onToggleWeatherUnit: () -> Unit = {},
    val onSelectIdleTimeout: (IdleTimeoutPreset) -> Unit = {},
    val onTogglePosterMoodWash: () -> Unit = {},
)

/** The action shown while a row is at work. Never empty: a row without an action is plain text, and the focus on it would be lost. */
private const val BUSY = "Please wait…"

private class Row_(val title: String, val value: String, val action: String, val confirm: String? = null, val enabled: Boolean = true, val run: () -> Unit)

/**
 * Settings: two-pane layout with a section rail on the left and settings rows on the right.
 * Each row shows its value; Select does its action, and anything that deletes something asks first.
 */
@Composable
fun SettingsScreen(model: SettingsModel, memory: FocusMemory, modifier: Modifier = Modifier) {
    var selectedSection by remember { mutableIntStateOf(0) }
    var confirming: Row_? by remember { mutableStateOf(null) }
    var ratingPicker by remember { mutableStateOf(false) }
    var appearancePicker by remember { mutableStateOf<AppearancePickerKind?>(null) }
    var diagnosticsOpen by remember { mutableStateOf(false) }
    var confirmingId: String? by remember { mutableStateOf(null) }
    var inDetailPane by remember { mutableStateOf(false) }

    BackHandler(enabled = inDetailPane && !ratingPicker && appearancePicker == null && !diagnosticsOpen && confirming == null) {
        memory.tryFocus(settingRailFocusId(selectedSection))
    }
    val indexValue = when {
        model.index.complete && model.index.enabled -> "Ready (%,d titles)".format(model.index.titles)
        model.index.enabled -> "Building ${model.index.percent}%% (%,d titles)".format(model.index.titles)
        model.index.titles > 0 -> "Paused at ${model.index.percent}%% (%,d titles)".format(model.index.titles)
        else -> "Not built"
    }
    val sections: List<Pair<String, List<Row_>>> = listOf(
        "Profile & PIN" to listOf(
            Row_("Watching as", model.profileSummary, "Switch", run = model.onSwitchProfile),
            Row_("Profiles and household PIN", "Add, edit or delete profiles; set the PIN", "Manage", run = model.onManageProfiles),
        ),
        "Portal" to listOf(
            Row_("Portal", model.portalStatus, "Change portal…", run = model.onChangePortal),
        ),
        "Content & Viewing" to listOf(
            Row_("Hide movies and shows rated below", model.contentPolicy.summary(), "Change") { ratingPicker = true },
            Row_("Titles with no rating", if (model.contentPolicy.hideUnrated) "Hidden" else "Shown", if (model.contentPolicy.hideUnrated) "Show" else "Hide", run = model.onToggleHideUnrated),
            Row_("Order search by what you watch", if (model.orderByStats) "On" else "Off", if (model.orderByStats) "Turn off" else "Turn on", run = model.onToggleOrderByStats),
            Row_("Most watched", model.statsSummary, "Reset", "Reset what this profile has watched? Search goes back to the portal's order.", enabled = model.statsSummary != "Nothing yet", run = model.onResetStats),
        ),
        "Hidden Categories" to if (model.hiddenCategories.isEmpty()) {
            listOf(
                Row_("No hidden categories", "Hide noisy categories via Menu in Live TV, Movies, or Shows", "", run = {}),
            )
        } else {
            model.hiddenCategories.map { cat ->
                val kindLabel = when (cat.kind) {
                    "LIVE" -> "Live TV"
                    "MOVIES" -> "Movies"
                    "SHOWS" -> "Shows"
                    else -> cat.kind
                }
                Row_(
                    title = io.github.ravindren_sm.cindercast.provider.PortalText.decodeEntities(cat.title),
                    value = kindLabel,
                    action = "Unhide",
                    run = { model.onUnhideCategory(cat) },
                )
            }
        },
        "Search & Index" to listOf(
            Row_("Use my search defaults everywhere", if (model.applyDefaultsEverywhere) "On (${model.defaultsSummary})" else "Off", if (model.applyDefaultsEverywhere) "Turn off" else "Turn on", run = model.onToggleApplyDefaults),
            Row_("Title index (fast search and sorting)", indexValue, if (model.index.enabled) "Pause" else if (model.index.titles > 0) "Resume" else "Build",
                run = { if (model.index.enabled) model.onPauseIndex() else model.onBuildIndex() }),
            Row_("Title index data", if (model.index.titles > 0) "%,d titles on this device".format(model.index.titles) else "None", "Delete", "Delete the title index? It can be built again.", enabled = model.index.titles > 0, run = model.onClearIndex),
            Row_("Default search filters", model.defaultFilters ?: "None", "Clear", "Clear the default search filters?", enabled = model.defaultFilters != null, run = model.onClearDefaultFilters),
            Row_("Recent searches", "Shown as suggestions", "Clear", "Clear recent searches?", run = model.onClearRecentSearches),
        ),
        "Playback & History" to listOf(
            Row_("Play the next episode automatically", if (model.autoPlayNext) "On" else "Off", if (model.autoPlayNext) "Turn off" else "Turn on", run = model.onToggleAutoPlay),
            Row_("Continue watching and watched", "Kept on this device", "Clear", "Clear Continue watching and the watched list?", run = model.onClearHistory),
            Row_("Favorites", "Channels, movies and shows", "Clear", "Remove all favorites?", run = model.onClearFavorites),
        ),
        "Metadata & Memory" to listOfNotNull(
            Row_("Tag service key (themoviedb.org)", if (model.tagStatus.hasKey) "Saved on this device" else "Not set", if (model.tagStatus.hasKey) "Replace…" else "Set key…", run = model.onSetTagKey),
            Row_("What is sent", "Title names and years, with your key. Nothing else.", "", run = {}),
            Row_("Checking titles", tagSummary(model.tagStatus), if (!model.tagStatus.hasKey) "" else if (model.tagStatus.running) "Pause" else "Start", enabled = model.tagStatus.hasKey, run = model.onToggleTagging),
            Row_("Tags on this device", "%,d checked, %,d matched, %,d certified".format(model.tagStatus.counts.checked, model.tagStatus.counts.matched, model.tagStatus.counts.graded), "Remove key and tags", "Remove the key and every tag? Titles keep the portal's own labels.", enabled = model.tagStatus.hasKey || model.tagStatus.counts.checked > 0, run = model.onClearTags),
            if (!model.imdbOffered) null else Row_("IMDb ratings file", when {
                model.imdbBusy -> "Downloading…"
                model.imdbMessage != null -> model.imdbMessage
                model.imdbWithId == 0 -> "Needs the online tags first (no IMDb ids yet)"
                model.imdbScored > 0 -> "%,d titles rated".format(model.imdbScored)
                else -> "Not downloaded"
            }, if (model.imdbBusy) BUSY else if (model.imdbWithId == 0) "" else if (model.imdbScored > 0) "Update" else "Download", enabled = !model.imdbBusy && model.imdbWithId > 0, run = model.onDownloadImdb),
            if (!model.imdbOffered) null else Row_("What is downloaded", "IMDb's free ratings file (about 8 MB) comes to this device. Nothing about you or your titles is sent.", "", run = {}),
            if (!model.imdbOffered) null else Row_("Credit", io.github.ravindren_sm.cindercast.data.imdb.ImdbRatings.CREDIT, "", run = {}),
            if (!model.imdbOffered) null else Row_("Ratings on this device", "%,d of %,d titles with an IMDb id".format(model.imdbScored, model.imdbWithId), "Remove", "Remove the IMDb ratings from this device?", enabled = model.imdbScored > 0, run = model.onClearImdb),
            Row_("Background sports guide refresh", if (model.backgroundSportsGuide) "On (hourly 7 AM–11 PM when closed)" else "Off", if (model.backgroundSportsGuide) "Turn off" else "Turn on", run = model.onToggleBackgroundSportsGuide),
            Row_("Poster cache", "${model.posterCacheMb} MB in use", "Clear", enabled = model.posterCacheMb > 0, run = model.onClearPosterCache),
        ),
        "Backup & Restore" to listOf(
            Row_("Export encrypted backup", model.backupSummary, "Export…", run = model.onExportBackup),
            Row_("Restore from backup", "Restore profiles, favorites, watch history, and settings", "Restore…", run = model.onRestoreBackup),
        ),
        "Appearance" to listOf(
            Row_(
                "Style preset",
                model.appearance.activePreset()?.label ?: "Custom",
                "Change",
            ) { appearancePicker = AppearancePickerKind.PRESET },
            Row_("Navigation layout", model.appearance.navLayout.label, "Change") { appearancePicker = AppearancePickerKind.NAV_LAYOUT },
            Row_("Home layout", model.appearance.homeLayout.label, "Change") { appearancePicker = AppearancePickerKind.HOME_LAYOUT },
            Row_("Color theme", model.appearance.theme.label, "Change") { appearancePicker = AppearancePickerKind.THEME },
            Row_("Font", model.appearance.font.label, "Change") { appearancePicker = AppearancePickerKind.FONT },
            Row_("Text size", model.appearance.textScale.label, "Change") { appearancePicker = AppearancePickerKind.TEXT_SCALE },
            Row_("Poster mood wash", if (model.appearance.posterMoodWash) "On" else "Off", if (model.appearance.posterMoodWash) "Turn off" else "Turn on", run = model.onTogglePosterMoodWash),
            Row_("Clock & weather", model.appearance.clockWeatherPlacement.label, "Change") { appearancePicker = AppearancePickerKind.CLOCK_WEATHER },
            Row_("Weather location", model.appearance.weatherLocation.ifBlank { "Not set" }, if (model.appearance.weatherLocation.isBlank()) "Set…" else "Change…", run = model.onEditWeatherLocation),
            Row_("Temperature unit", if (model.appearance.weatherUnitFahrenheit) "Fahrenheit (°F)" else "Celsius (°C)", "Switch", run = model.onToggleWeatherUnit),
            Row_("Ambient idle screen", model.appearance.idleTimeout.label, "Change") { appearancePicker = AppearancePickerKind.IDLE_TIMEOUT },
        ),
        "About" to buildList {
            add(Row_("Current version", model.version.ifEmpty { "0.1.3" }, "", run = {}))
            add(Row_("GitHub", "github.com/ravindren-sm/Cindercast", "", run = {}))
            add(Row_("Updates", when (val u = model.updateStatus) {
                io.github.ravindren_sm.cindercast.data.UpdateStatus.Idle -> "Check GitHub Releases for a newer version"
                io.github.ravindren_sm.cindercast.data.UpdateStatus.Checking -> "Checking GitHub…"
                is io.github.ravindren_sm.cindercast.data.UpdateStatus.UpToDate -> "Up to date (${u.version})"
                is io.github.ravindren_sm.cindercast.data.UpdateStatus.Available -> "Update available: ${u.version} (on GitHub Releases)"
                is io.github.ravindren_sm.cindercast.data.UpdateStatus.Failed -> u.message
            }, if (model.updateStatus is io.github.ravindren_sm.cindercast.data.UpdateStatus.Checking) BUSY else "Check now",
                enabled = model.updateStatus !is io.github.ravindren_sm.cindercast.data.UpdateStatus.Checking, run = model.onCheckUpdates))
            val avail = model.updateStatus as? io.github.ravindren_sm.cindercast.data.UpdateStatus.Available
            if (avail?.apkUrl != null && model.onInstallUpdate != null) {
                val installValue = when {
                    model.updateDownloading -> model.updateDownloadProgress ?: "Downloading update…"
                    model.updateInstallMessage != null -> model.updateInstallMessage
                    else -> "Download ${avail.apkName ?: "APK"} and open package installer"
                }
                add(Row_(
                    title = "Release package (${avail.version})",
                    value = installValue,
                    action = if (model.updateDownloading) "Downloading…" else "Install update",
                    enabled = !model.updateDownloading,
                    run = model.onInstallUpdate,
                ))
            }
            add(Row_(
                title = "Revert to previous version",
                value = model.lastKnownGoodVersion?.let { "Last known good: $it" } ?: "Download an earlier signed release",
                action = "Revert…",
                run = model.onOpenRollback,
            ))
            add(Row_("Diagnostics", "Local playback, navigation & crash log (never sent)", "View", run = { diagnosticsOpen = true }))
        },
    )
    val active = sections.getOrElse(selectedSection) { sections.first() }
    Box(modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxSize()
                .enterAt(memory, setOf(FocusDirection.Down, FocusDirection.Right)) { settingRailFocusId(selectedSection) }
                .padding(horizontal = Spacing.SafeHorizontal, vertical = Spacing.S2),
            horizontalArrangement = Arrangement.spacedBy(Spacing.S4),
        ) {
            Column(
                Modifier.width(400.dp).fillMaxHeight()
                    .onFocusChanged { if (it.hasFocus) inDetailPane = false }
                    .enterAt(memory) { settingRailFocusId(selectedSection) },
                verticalArrangement = Arrangement.spacedBy(Spacing.S1),
            ) {
                sections.forEachIndexed { i, (heading, _) ->
                    OsFocusable(
                        id = settingRailFocusId(i), memory = memory, variant = FocusVariant.ROW, modifier = Modifier.fillMaxWidth(),
                        onSelect = { selectedSection = i },
                    ) { _ ->
                        Text(
                            heading, style = Tokens.BodyLarge, maxLines = 1,
                            color = if (i == selectedSection) Tokens.AccentPrimary else Tokens.TextPrimary,
                            modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1 + 4.dp),
                        )
                    }
                }
            }
            Column(
                Modifier.weight(1f).fillMaxHeight()
                    .onFocusChanged { if (it.hasFocus) inDetailPane = true }
                    .enterAt(memory) { settingFocusId(0) }
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.S1),
            ) {
                Text(active.first, style = Tokens.TitleLarge, color = Tokens.TextPrimary, modifier = Modifier.padding(bottom = Spacing.S1))
                var n = 0
                active.second.forEach { row ->
                    if (row.action.isEmpty() && row.confirm == null) {
                        // Information only (nothing to select): plain text, so the D-pad does not stop on it.
                        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.S2, vertical = Spacing.S1), verticalAlignment = Alignment.CenterVertically) {
                            Text(row.title, style = Tokens.BodyLarge, color = Tokens.TextPrimary, maxLines = 1, modifier = Modifier.width(440.dp))
                            Text(row.value, style = Tokens.Body, color = Tokens.TextSecondary, maxLines = 2, modifier = Modifier.weight(1f))
                        }
                        return@forEach
                    }
                    val id = settingFocusId(n++)
                    OsFocusable(
                        id = id, memory = memory, variant = FocusVariant.ROW, modifier = Modifier.fillMaxWidth(),
                        onSelect = { if (row.enabled) { confirmingId = id; if (row.confirm != null) confirming = row else row.run() } },
                    ) { _ ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = Spacing.S2, vertical = Spacing.S1 + 2.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(row.title, style = Tokens.BodyLarge, color = if (row.enabled) Tokens.TextPrimary else Tokens.TextSecondary, maxLines = 1, modifier = Modifier.width(440.dp))
                            Text(row.value, style = Tokens.Body, color = Tokens.TextSecondary, maxLines = 1, modifier = Modifier.weight(1f))
                            Text(row.action, style = Tokens.Body, color = if (row.enabled) Tokens.AccentPrimary else Tokens.TextSecondary.copy(alpha = 0.5f), maxLines = 1)
                        }
                    }
                }
                if (selectedSection == sections.lastIndex) {
                    Text("About", style = Tokens.TitleMedium, color = Tokens.AccentPrimary, modifier = Modifier.padding(top = Spacing.S3))
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S2)) {
                        Text("Cindercast ${model.version}", style = Tokens.Body, color = Tokens.TextPrimary)
                        Text("MIT licence", style = Tokens.Body, color = Tokens.TextSecondary)
                    }
                    Text("Your portal details, favorites and history stay on this device. Optional network requests go only to your portal, GitHub (update checks), Open-Meteo (only if you set a weather location), and themoviedb.org (only if you add a key).", style = Tokens.Body, color = Tokens.TextSecondary)
                    Text("This product uses the TMDB API but is not endorsed or certified by TMDB.", style = Tokens.Body, color = Tokens.TextSecondary)
                }
            }
        }
        if (diagnosticsOpen) {
            io.github.ravindren_sm.cindercast.ui.components.DiagnosticsDialog(
                memory = memory,
                returnFocusId = confirmingId,
                onClose = { diagnosticsOpen = false },
            )
        }
        if (ratingPicker) {
            ChoicePicker(
                "Hide titles rated below", listOf(Choice("any", "Show everything")) + io.github.ravindren_sm.cindercast.data.ContentPolicy.STEPS.map { Choice("$it", "${"%.0f".format(it)}") },
                setOf(model.contentPolicy.minRating?.toString() ?: "any"), multi = false,
                note = "Uses the best rating this device has: IMDb (the portal's, or the IMDb file below), else Kinopoisk, else the online tags' score. Applies to lists, search and Home rows for this profile.",
                memory = memory, returnFocusId = confirmingId, onToggle = { id -> model.onSetMinRating(id.toDoubleOrNull()) }, onClose = { ratingPicker = false },
            )
        }
        appearancePicker?.let { kind ->
            val a = model.appearance
            when (kind) {
                AppearancePickerKind.PRESET -> ChoicePicker(
                    "Style preset",
                    StylePreset.entries.map { Choice(it.name, it.label) },
                    setOfNotNull(a.activePreset()?.name),
                    multi = false,
                    note = "Switches navigation layout, Home layout, color theme, font, weather placement, and poster mood wash together.",
                    memory = memory,
                    returnFocusId = confirmingId,
                    onToggle = { id -> StylePreset.entries.firstOrNull { it.name == id }?.let(model.onSelectStylePreset) },
                    onClose = { appearancePicker = null },
                )
                AppearancePickerKind.NAV_LAYOUT -> ChoicePicker(
                    "Navigation layout",
                    NavLayout.entries.map { Choice(it.name, it.label) },
                    setOf(a.navLayout.name),
                    multi = false,
                    note = null,
                    memory = memory,
                    returnFocusId = confirmingId,
                    onToggle = { id -> NavLayout.entries.firstOrNull { it.name == id }?.let(model.onSelectNavLayout) },
                    onClose = { appearancePicker = null },
                )
                AppearancePickerKind.HOME_LAYOUT -> ChoicePicker(
                    "Home layout",
                    HomeLayout.entries.map { Choice(it.name, it.label) },
                    setOf(a.homeLayout.name),
                    multi = false,
                    note = "Mantle spotlight seats the shelves lower for high-mounted TVs.",
                    memory = memory,
                    returnFocusId = confirmingId,
                    onToggle = { id -> HomeLayout.entries.firstOrNull { it.name == id }?.let(model.onSelectHomeLayout) },
                    onClose = { appearancePicker = null },
                )
                AppearancePickerKind.THEME -> ChoicePicker(
                    "Color theme",
                    ThemePreset.entries.map { Choice(it.name, it.label) },
                    setOf(a.theme.name),
                    multi = false,
                    note = "Warmer palettes reduce eye strain and glare in dark rooms.",
                    memory = memory,
                    returnFocusId = confirmingId,
                    onToggle = { id -> ThemePreset.entries.firstOrNull { it.name == id }?.let(model.onSelectThemePreset) },
                    onClose = { appearancePicker = null },
                )
                AppearancePickerKind.FONT -> ChoicePicker(
                    "Font",
                    FontPreset.entries.map { Choice(it.name, it.label) },
                    setOf(a.font.name),
                    multi = false,
                    note = null,
                    memory = memory,
                    returnFocusId = confirmingId,
                    onToggle = { id -> FontPreset.entries.firstOrNull { it.name == id }?.let(model.onSelectFontPreset) },
                    onClose = { appearancePicker = null },
                )
                AppearancePickerKind.TEXT_SCALE -> ChoicePicker(
                    "Text size",
                    TextScalePreset.entries.map { Choice(it.name, it.label) },
                    setOf(a.textScale.name),
                    multi = false,
                    note = null,
                    memory = memory,
                    returnFocusId = confirmingId,
                    onToggle = { id -> TextScalePreset.entries.firstOrNull { it.name == id }?.let(model.onSelectTextScale) },
                    onClose = { appearancePicker = null },
                )
                AppearancePickerKind.CLOCK_WEATHER -> ChoicePicker(
                    "Clock & weather placement",
                    ClockWeatherPlacement.entries.map { Choice(it.name, it.label) },
                    setOf(a.clockWeatherPlacement.name),
                    multi = false,
                    note = null,
                    memory = memory,
                    returnFocusId = confirmingId,
                    onToggle = { id -> ClockWeatherPlacement.entries.firstOrNull { it.name == id }?.let(model.onSelectClockWeatherPlacement) },
                    onClose = { appearancePicker = null },
                )
                AppearancePickerKind.IDLE_TIMEOUT -> ChoicePicker(
                    "Ambient idle screen",
                    IdleTimeoutPreset.entries.map { Choice(it.name, it.label) },
                    setOf(a.idleTimeout.name),
                    multi = false,
                    note = "Shows a calm clock and live weather after inactivity on Home. Any key wakes it immediately.",
                    memory = memory,
                    returnFocusId = confirmingId,
                    onToggle = { id -> IdleTimeoutPreset.entries.firstOrNull { it.name == id }?.let(model.onSelectIdleTimeout) },
                    onClose = { appearancePicker = null },
                )
            }
        }
        confirming?.let { row ->
            ChoicePicker(
                row.confirm ?: "", listOf(Choice("yes", "Yes, ${row.action.lowercase()}"), Choice("no", "Cancel")), emptySet(), multi = false, note = null,
                memory = memory, returnFocusId = confirmingId,
                onToggle = { id -> if (id == "yes") row.run() }, onClose = { confirming = null },
            )
        }
    }
}

private enum class AppearancePickerKind {
    PRESET, NAV_LAYOUT, HOME_LAYOUT, THEME, FONT, TEXT_SCALE, CLOCK_WEATHER, IDLE_TIMEOUT
}

private fun tagSummary(s: io.github.ravindren_sm.cindercast.data.tmdb.TaggerStatus): String = when {
    !s.hasKey -> "Needs a key first"
    s.message != null -> s.message
    s.running -> "Running while the app is open and idle (%,d checked)".format(s.counts.checked)
    else -> "Not running"
}


