package io.github.ravindren_sm.openstream.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.key
import io.github.ravindren_sm.openstream.data.NextEpisodeLogic
import io.github.ravindren_sm.openstream.data.SearchScope
import io.github.ravindren_sm.openstream.ui.theme.Radii
import androidx.compose.foundation.border
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.unit.dp
import io.github.ravindren_sm.openstream.data.LiveCatalog
import io.github.ravindren_sm.openstream.data.LivePlayback
import io.github.ravindren_sm.openstream.data.PlayTarget
import io.github.ravindren_sm.openstream.data.PortalSession
import io.github.ravindren_sm.openstream.data.PrefsResumeStore
import io.github.ravindren_sm.openstream.data.CatalogResult
import io.github.ravindren_sm.openstream.data.PagedChannels
import io.github.ravindren_sm.openstream.data.ContentPolicy
import io.github.ravindren_sm.openstream.data.ContentPolicyStore
import io.github.ravindren_sm.openstream.data.DefaultScope
import io.github.ravindren_sm.openstream.data.GuideLoader
import io.github.ravindren_sm.openstream.data.IndexedTitles
import io.github.ravindren_sm.openstream.data.VodHydrator
import io.github.ravindren_sm.openstream.data.HomeFeed
import io.github.ravindren_sm.openstream.data.HomeRowPlan
import io.github.ravindren_sm.openstream.data.PinKinds
import io.github.ravindren_sm.openstream.data.PinnedRow
import io.github.ravindren_sm.openstream.ui.screens.homePinFocusId
import io.github.ravindren_sm.openstream.ui.components.PosterLoader
import io.github.ravindren_sm.openstream.ui.screens.SettingsModel
import io.github.ravindren_sm.openstream.ui.screens.SettingsScreen
import io.github.ravindren_sm.openstream.ui.screens.DETAIL_PLAY_ID
import io.github.ravindren_sm.openstream.ui.screens.SHOW_PLAY_ID
import io.github.ravindren_sm.openstream.ui.focus.enterAt
import androidx.compose.ui.focus.FocusDirection
import io.github.ravindren_sm.openstream.data.NextEpisodeFinder
import io.github.ravindren_sm.openstream.provider.PortalText
import io.github.ravindren_sm.openstream.ui.screens.FAVORITES_GROUP
import io.github.ravindren_sm.openstream.ui.screens.GUIDE_GROUP_ID
import io.github.ravindren_sm.openstream.ui.screens.GuideScreen
import io.github.ravindren_sm.openstream.ui.screens.SportsScreen
import io.github.ravindren_sm.openstream.ui.screens.categoryFocusId
import io.github.ravindren_sm.openstream.ui.screens.SportsState
import io.github.ravindren_sm.openstream.ui.screens.sportsEntries
import io.github.ravindren_sm.openstream.ui.screens.sportsRowFocusId
import io.github.ravindren_sm.openstream.ui.screens.GuideState
import io.github.ravindren_sm.openstream.ui.screens.guideRowFocusId
import io.github.ravindren_sm.openstream.data.SearchCatalog
import io.github.ravindren_sm.openstream.data.SearchFilters
import io.github.ravindren_sm.openstream.data.SearchSources
import io.github.ravindren_sm.openstream.data.TitleIndexer
import io.github.ravindren_sm.openstream.data.KidsRules
import io.github.ravindren_sm.openstream.data.KidsTags
import io.github.ravindren_sm.openstream.data.tmdb.TagStorage
import io.github.ravindren_sm.openstream.data.tmdb.TaggerCounts
import io.github.ravindren_sm.openstream.data.tmdb.TitleTagger
import io.github.ravindren_sm.openstream.data.tmdb.TmdbClient
import io.github.ravindren_sm.openstream.data.tmdb.TmdbKeyStore
import io.github.ravindren_sm.openstream.data.imdb.ImdbRatingsLoader
import io.github.ravindren_sm.openstream.data.imdb.ImdbResult
import io.github.ravindren_sm.openstream.ui.components.TextEntryDialog
import io.github.ravindren_sm.openstream.profiles.CategoryRules
import io.github.ravindren_sm.openstream.profiles.ParentalPolicy
import io.github.ravindren_sm.openstream.profiles.PinResult
import io.github.ravindren_sm.openstream.profiles.ProfileInfo
import io.github.ravindren_sm.openstream.ui.components.PinDialog
import io.github.ravindren_sm.openstream.ui.screens.ProfileDraft
import io.github.ravindren_sm.openstream.ui.screens.ProfilesModel
import io.github.ravindren_sm.openstream.ui.screens.ProfilesScreen
import io.github.ravindren_sm.openstream.ui.components.VersionPicker
import io.github.ravindren_sm.openstream.ui.screens.DETAIL_VERSIONS_ID
import io.github.ravindren_sm.openstream.ui.screens.SHOW_VERSIONS_ID
import io.github.ravindren_sm.openstream.data.SearchRanking
import io.github.ravindren_sm.openstream.ui.screens.SearchPhase
import io.github.ravindren_sm.openstream.ui.screens.SearchScreen
import io.github.ravindren_sm.openstream.ui.screens.SearchState
import io.github.ravindren_sm.openstream.ui.screens.searchChannelFocusId
import io.github.ravindren_sm.openstream.profiles.ContinueItems
import io.github.ravindren_sm.openstream.profiles.FavoriteItems
import io.github.ravindren_sm.openstream.profiles.FavoritesState
import io.github.ravindren_sm.openstream.profiles.Kinds
import io.github.ravindren_sm.openstream.ui.screens.FAVORITES_INITIAL_IDS
import io.github.ravindren_sm.openstream.ui.screens.FavoritesScreen
import io.github.ravindren_sm.openstream.ui.screens.favChannelFocusId
import io.github.ravindren_sm.openstream.ui.screens.homeFavChannelFocusId
import io.github.ravindren_sm.openstream.profiles.ContinueTile
import io.github.ravindren_sm.openstream.profiles.ProfileRepository
import io.github.ravindren_sm.openstream.profiles.ProfileResumeStore
import io.github.ravindren_sm.openstream.profiles.RoomHistoryRecorder
import io.github.ravindren_sm.openstream.profiles.db.OpenStreamDb
import io.github.ravindren_sm.openstream.provider.VodItem
import io.github.ravindren_sm.openstream.ui.screens.HomeScreen
import io.github.ravindren_sm.openstream.ui.screens.TileAction
import kotlinx.coroutines.launch
import io.github.ravindren_sm.openstream.ui.screens.doorFocusId
import io.github.ravindren_sm.openstream.ui.screens.genreFocusId
import io.github.ravindren_sm.openstream.ui.screens.recentFocusId
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import io.github.ravindren_sm.openstream.data.ResumeKeys
import io.github.ravindren_sm.openstream.data.SessionStatus
import io.github.ravindren_sm.openstream.data.VodCatalog
import io.github.ravindren_sm.openstream.data.VodKind
import io.github.ravindren_sm.openstream.data.GamesSearch
import io.github.ravindren_sm.openstream.data.fromFilters
import androidx.lifecycle.compose.currentStateAsState
import io.github.ravindren_sm.openstream.data.VodPlayback
import io.github.ravindren_sm.openstream.data.SettingsStore
import io.github.ravindren_sm.openstream.nav.NavStack
import io.github.ravindren_sm.openstream.nav.Route
import io.github.ravindren_sm.openstream.nav.tabFocusId
import io.github.ravindren_sm.openstream.ui.components.TopNavBar
import io.github.ravindren_sm.openstream.ui.focus.FocusMemory
import io.github.ravindren_sm.openstream.ui.screens.LiveBrowseState
import io.github.ravindren_sm.openstream.ui.screens.LivePlayerScreen
import io.github.ravindren_sm.openstream.ui.screens.LiveTvScreen
import io.github.ravindren_sm.openstream.ui.screens.MovieDetailScreen
import io.github.ravindren_sm.openstream.ui.screens.ShowDetailScreen
import io.github.ravindren_sm.openstream.ui.screens.ShowDetailState
import io.github.ravindren_sm.openstream.ui.screens.VodBrowseScreen
import io.github.ravindren_sm.openstream.ui.screens.VodBrowseState
import io.github.ravindren_sm.openstream.ui.screens.VodPlayerScreen
import io.github.ravindren_sm.openstream.ui.screens.titleFocusId
import io.github.ravindren_sm.openstream.ui.screens.UnavailableScreen
import io.github.ravindren_sm.openstream.ui.screens.SessionStatusLine
import io.github.ravindren_sm.openstream.ui.screens.SetupScreen
import io.github.ravindren_sm.openstream.ui.screens.channelFocusId
import io.github.ravindren_sm.openstream.ui.screens.initialFocusId
import io.github.ravindren_sm.openstream.ui.screens.GUIDE_MINI_PLAYER_ID
import io.github.ravindren_sm.openstream.ui.screens.LIVE_MINI_PLAYER_ID
import io.github.ravindren_sm.openstream.ui.screens.LIVE_SORT_ID
import io.github.ravindren_sm.openstream.ui.screens.MultiViewScreen
import io.github.ravindren_sm.openstream.ui.screens.PinnedCustomGroupRow
import io.github.ravindren_sm.openstream.ui.components.BackupDestination
import io.github.ravindren_sm.openstream.ui.components.BackupDialog
import io.github.ravindren_sm.openstream.ui.components.BackupDialogMode
import io.github.ravindren_sm.openstream.ui.components.CornerMiniPlayer
import io.github.ravindren_sm.openstream.ui.components.MINI_PLAYER_EXPAND_ID
import io.github.ravindren_sm.openstream.ui.components.ReminderToastOverlay
import io.github.ravindren_sm.openstream.data.ApkInstaller
import io.github.ravindren_sm.openstream.data.BackupCodec
import io.github.ravindren_sm.openstream.data.BackupPayload
import io.github.ravindren_sm.openstream.data.BackupStorage
import io.github.ravindren_sm.openstream.data.CatchUpPlayback
import io.github.ravindren_sm.openstream.data.CompanionMode
import io.github.ravindren_sm.openstream.data.CompanionServer
import io.github.ravindren_sm.openstream.data.ConnectionTester
import io.github.ravindren_sm.openstream.data.DownloadResult
import io.github.ravindren_sm.openstream.data.InstallLaunchResult
import io.github.ravindren_sm.openstream.data.LiveMiniPlayerController
import io.github.ravindren_sm.openstream.data.SleepTimerController
import io.github.ravindren_sm.openstream.data.SportsReminderLogic
import io.github.ravindren_sm.openstream.data.StreamHealthRegistry
import io.github.ravindren_sm.openstream.data.TestResult
import io.github.ravindren_sm.openstream.data.TrackPreferencesStore
import io.github.ravindren_sm.openstream.data.UpNextResolver
import io.github.ravindren_sm.openstream.data.UpdateChecker
import io.github.ravindren_sm.openstream.data.UpdateStatus
import io.github.ravindren_sm.openstream.nav.KidsRoutes
import io.github.ravindren_sm.openstream.profiles.db.CustomChannelGroupEntity
import io.github.ravindren_sm.openstream.profiles.db.CustomChannelGroupMemberEntity
import io.github.ravindren_sm.openstream.profiles.db.HiddenCategoryEntity
import io.github.ravindren_sm.openstream.profiles.db.HistoryEntity
import io.github.ravindren_sm.openstream.profiles.db.SportsReminderEntity
import io.github.ravindren_sm.openstream.provider.AesGcmBox
import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.PortalSettings
import io.github.ravindren_sm.openstream.ui.theme.Spacing
import io.github.ravindren_sm.openstream.ui.theme.Tokens

/**
 * App frame: top tab bar plus the current screen, driven by an immutable [NavStack].
 *
 * Focus rule (from the prototype): exactly one element is focused at any time. After every stack
 * change the shell restores the focus remembered by the screen being returned to
 * ([NavStack.restoreFocusId]); if that element no longer exists it falls back to the screen's
 * initial focus, then to the active tab. Back pops the stack; at the root it calls [onExit].
 */
private sealed interface ProfileOverlay {
    data object Closed : ProfileOverlay
    data class Pick(val required: Boolean, val returnFocusId: String? = null) : ProfileOverlay
    data class Manage(val returnFocusId: String? = null) : ProfileOverlay
}

private data class PinPrompt(val title: String, val choosing: Boolean, val onAuthorized: () -> Unit)

private data class ProfileExtras(
    val reminders: List<SportsReminderEntity>,
    val hidden: List<HiddenCategoryEntity>,
    val customGroups: List<CustomChannelGroupEntity>,
    val customMembers: List<CustomChannelGroupMemberEntity>,
)

private const val PIN_KIND_CUSTOM_GROUP = "CUSTOM_GROUP"

@Composable
fun AppShell(
    store: SettingsStore,
    session: PortalSession,
    onExit: () -> Unit,
    db: OpenStreamDb? = null,
    updateChecker: UpdateChecker? = null,
    companionPort: Int = CompanionServer.DEFAULT_PORT,
    verifyPortal: suspend (PortalSettings) -> TestResult = { ConnectionTester.run(it) },
    onInstallApk: (android.content.Context, java.io.File) -> InstallLaunchResult = ApkInstaller::launchInstall,
    backupStorage: BackupStorage? = null,
    nowSecProvider: () -> Long = { System.currentTimeMillis() / 1000 },
    miniPlayerController: LiveMiniPlayerController? = null,
    tagKeyBox: AesGcmBox? = null,
    initialRouteOverride: Route? = null,
    skipInitialUpdateCheck: Boolean = false,
    onCompanionServerChange: ((CompanionServer?) -> Unit)? = null,
) {
    // First run (or unreadable settings) starts on the setup screen; otherwise on Home.
    val loaded = remember { store.load() }
    val notice = if (loaded is SettingsStore.Loaded.Unreadable) "The saved settings could not be opened on this device. Please enter them again." else null
    var stack by remember { mutableStateOf(NavStack.start(initialRouteOverride ?: if (loaded is SettingsStore.Loaded.Found) Route.HOME else Route.SETUP)) }
    LaunchedEffect(stack.current.route) {
        io.github.ravindren_sm.openstream.data.AppDiagnostics.log(
            io.github.ravindren_sm.openstream.data.DiagCategory.NAV,
            "route=${stack.current.route.name}",
        )
    }
    val memory = remember { FocusMemory() }
    // Live TV browsing state lives here so it survives opening a channel and coming back. A new
    // portal (saved from setup) gets a fresh one, so nothing from the old portal is shown.
    var portalEpoch by remember { mutableIntStateOf(0) }
    var livePlayerLaunchToken by remember { mutableIntStateOf(0) }
    var shellNotice by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(shellNotice) {
        if (shellNotice != null) {
            delay(4_000L)
            shellNotice = null
        }
    }
    val liveGroupPrefs = LocalContext.current.let { c -> remember { c.applicationContext.getSharedPreferences("browse", android.content.Context.MODE_PRIVATE) } }
    val liveState = remember(portalEpoch) {
        LiveBrowseState(LiveCatalog(session)).also { s ->
            s.rememberedGroupId = { liveGroupPrefs.getString("live_group", null) }
            s.onGroupChosen = { id -> liveGroupPrefs.edit().putString("live_group", id).apply() }
        }
    }
    val livePlayback = remember(portalEpoch) { LivePlayback(session) }
    val catchUpPlayback = remember(portalEpoch) { CatchUpPlayback(session) }
    val healthRegistry = remember(portalEpoch) { StreamHealthRegistry() }
    val miniPlayer = remember(miniPlayerController) { miniPlayerController ?: LiveMiniPlayerController() }
    val sleepTimer = remember { SleepTimerController() }
    fun openLivePlayer(params: Map<String, String>, returnFocusId: String? = memory.focusedId) {
        livePlayerLaunchToken++
        stack = stack.navigate(Route.LIVE_PLAYER, params, currentFocusId = returnFocusId)
    }
    fun openVodPlayer(params: Map<String, String> = emptyMap(), returnFocusId: String? = memory.focusedId) {
        miniPlayer.stop()
        stack = stack.navigate(Route.VOD_PLAYER, params, currentFocusId = returnFocusId)
    }
    // TV Guide: which channels it lists, and the per-channel guide cache.
    val liveCatalog = remember(portalEpoch) { LiveCatalog(session) }
    val guideLoader = remember(portalEpoch) { GuideLoader(session) }
    val appContextForFiles = LocalContext.current.applicationContext
    // Game listings are kept in the app's private storage so Sports shows them at once after a restart.
    val gamesFile = remember { java.io.File(appContextForFiles.filesDir, "sports-listings.json") }
    val sportsState = remember(portalEpoch) {
        SportsState(liveCatalog, guideLoader, saveGames = { text -> runCatching { gamesFile.writeText(text) } }).also { st ->
            runCatching { if (gamesFile.exists()) GamesSearch.decode(gamesFile.readText()).let { (list, at) -> st.games.restore(list, at) } }
        }
    }
    val guideState = remember(portalEpoch) { GuideState() }
    // Movies and Shows get the same treatment, plus the portal address (poster paths are relative to it) and
    // the resume positions, which live on the device.
    var portalUrl by remember { mutableStateOf((loaded as? SettingsStore.Loaded.Found)?.settings?.portalUrl.orEmpty()) }
    val vodCatalog = remember(portalEpoch) { VodCatalog(session) }
    val viewsContext = LocalContext.current.applicationContext
    val browseViews = remember { io.github.ravindren_sm.openstream.ui.screens.BrowseViewStore(viewsContext.getSharedPreferences("browse", android.content.Context.MODE_PRIVATE)) }
    val moviesState = remember(portalEpoch) { VodBrowseState(vodCatalog, VodKind.MOVIES).also { it.viewStore = browseViews } }
    val showsState = remember(portalEpoch) { VodBrowseState(vodCatalog, VodKind.SHOWS).also { it.viewStore = browseViews } }
    val vodPlayback = remember(portalEpoch) { VodPlayback(session) }
    // The show page being viewed (seasons, loaded episodes, scroll), kept while an episode plays.
    var showDetail: ShowDetailState? by remember(portalEpoch) { mutableStateOf(null) }
    val appContext = LocalContext.current
    val effectiveDb = remember(db) { db ?: OpenStreamDb.get(appContext) }
    val trackPrefs = remember { TrackPreferencesStore(appContext.getSharedPreferences("player_prefs", android.content.Context.MODE_PRIVATE)) }
    val effectiveBackupStorage = remember(backupStorage) { backupStorage ?: BackupStorage(appContext) }
    // The person watching. Until the profile picker exists there is one default profile ("Family"), made on first
    // use; history and resume positions belong to it.
    val repo = remember(effectiveDb) { ProfileRepository(effectiveDb) }
    var profileId by remember { mutableLongStateOf(0L) }
    var profiles by remember { mutableStateOf<List<ProfileInfo>>(emptyList()) }
    val profilePrefs = remember { appContext.getSharedPreferences("profiles", android.content.Context.MODE_PRIVATE) }
    // "Who's watching?": shown at launch when there is more than one profile (the choice is then required), or on request.
    var profileOverlay by remember { mutableStateOf<ProfileOverlay>(ProfileOverlay.Closed) }
    // The element that opened the profiles layer (for example Settings' Manage row): focus goes back there when it closes.
    var lastProfileOverlay by remember { mutableStateOf<ProfileOverlay>(ProfileOverlay.Closed) }
    LaunchedEffect(profileOverlay) {
        val prev = lastProfileOverlay
        lastProfileOverlay = profileOverlay
        if (profileOverlay is ProfileOverlay.Closed) {
            val returnId = when (prev) {
                is ProfileOverlay.Pick -> prev.returnFocusId
                is ProfileOverlay.Manage -> prev.returnFocusId
                ProfileOverlay.Closed -> null
            }
            returnId?.let { id ->
                androidx.compose.runtime.withFrameNanos { }
                memory.tryFocus(id)
            }
        }
    }
    LaunchedEffect(Unit) {
        val list = withContext(Dispatchers.IO) { repo.ensureDefaultProfile(); repo.profiles() }
        profiles = list
        if (list.size > 1) profileOverlay = ProfileOverlay.Pick(required = true, returnFocusId = null)
        else profileId = list.first().id
    }
    val profile: ProfileInfo? = profiles.firstOrNull { it.id == profileId }
    val isKids = profile?.isKids == true
    val resumeStore = remember { ProfileResumeStore(PrefsResumeStore(appContext)) { profileId } }
    val recorder = remember(repo) { RoomHistoryRecorder(repo, { profileId }, io.github.ravindren_sm.openstream.data.AppScope.io) }
    // Favorites (channels, movies, shows) of the current profile, shared by every screen that shows a heart.
    val favorites = remember(repo) { FavoritesState(repo, { profileId }, io.github.ravindren_sm.openstream.data.AppScope.io) }
    LaunchedEffect(profileId) { if (profileId > 0L) withContext(Dispatchers.IO) { favorites.reload() } }
    // R1 / R2 transient shell state (multi-view, fallback feeds, catch-up, reminders, hidden categories, custom groups).
    var multiViewLeft: LiveChannel? by remember(portalEpoch) { mutableStateOf(null) }
    var multiViewChannels: List<LiveChannel> by remember(portalEpoch) { mutableStateOf(emptyList()) }
    var liveFallbackCandidates: List<LiveChannel> by remember(portalEpoch) { mutableStateOf(emptyList()) }
    var catchUpTarget: PlayTarget? by remember(portalEpoch) { mutableStateOf(null) }
    var reminders by remember { mutableStateOf<List<SportsReminderEntity>>(emptyList()) }
    var dueReminder by remember { mutableStateOf<SportsReminderEntity?>(null) }
    var hiddenCategories by remember { mutableStateOf<List<HiddenCategoryEntity>>(emptyList()) }
    var customGroups by remember { mutableStateOf<List<CustomChannelGroupEntity>>(emptyList()) }
    var customGroupMembers by remember { mutableStateOf<List<CustomChannelGroupMemberEntity>>(emptyList()) }
    suspend fun loadProfileExtras(pid: Long = profileId) {
        if (pid <= 0L) {
            reminders = emptyList(); hiddenCategories = emptyList(); customGroups = emptyList(); customGroupMembers = emptyList()
            return
        }
        val extras = withContext(Dispatchers.IO) {
            ProfileExtras(
                reminders = repo.activeReminders(pid),
                hidden = repo.hiddenCategories(pid),
                customGroups = repo.customGroups(pid),
                customMembers = repo.allCustomGroupMembers(pid),
            )
        }
        reminders = extras.reminders
        hiddenCategories = extras.hidden
        customGroups = extras.customGroups
        customGroupMembers = extras.customMembers
    }
    LaunchedEffect(profileId) { if (profileId > 0L) loadProfileExtras(profileId) }
    val reminderIds = remember(reminders) { reminders.mapTo(HashSet()) { it.reminderId } }
    val hiddenLiveIds = remember(hiddenCategories) { hiddenCategories.filter { it.kind == PinKinds.LIVE }.mapTo(HashSet()) { it.categoryId } }
    val hiddenMovieIds = remember(hiddenCategories) { hiddenCategories.filter { it.kind == PinKinds.MOVIES }.mapTo(HashSet()) { it.categoryId } }
    val hiddenShowIds = remember(hiddenCategories) { hiddenCategories.filter { it.kind == PinKinds.SHOWS }.mapTo(HashSet()) { it.categoryId } }
    val allHiddenVodIds = remember(hiddenMovieIds, hiddenShowIds) { hiddenMovieIds + hiddenShowIds }
    // The favorite channels being played (a fixed list to zap through), and the favorite movie whose page is open.
    var favPlayer: PagedChannels? by remember { mutableStateOf(null) }
    var favItem: VodItem? by remember { mutableStateOf(null) }
    var lastSubmitHandled by remember { mutableIntStateOf(0) }
    // Continue watching, re-read each time Home is shown (null until the first read finishes).
    var continueTiles: List<ContinueTile>? by remember { mutableStateOf(null) }
    var tilesFresh by remember { mutableStateOf(false) }   // Home's rows were re-read since it was entered
    var recentTiles: List<ContinueTile> by remember { mutableStateOf(emptyList()) }
    var lastFinishedForUpNext: List<HistoryEntity> by remember { mutableStateOf(emptyList()) }
    val upNextResolver = remember(portalEpoch, repo) { UpNextResolver(vodCatalog, repo) }
    val tileScope = rememberCoroutineScope()
    suspend fun loadTiles() {
        val (unfinished, finished) = withContext(Dispatchers.IO) { repo.continueWatching(profileId, 30) to repo.recentlyFinished(profileId, 30) }
        val keep = ContinueItems.from(unfinished)
        continueTiles = keep
        lastFinishedForUpNext = finished
        // A show already under Continue watching is not repeated under Recently watched.
        recentTiles = ContinueItems.from(finished, exclude = keep.mapTo(HashSet()) { it.titleKey })
    }
    // The title chosen from Continue watching, kept while it plays.
    var historyTarget: PlayTarget? by remember { mutableStateOf(null) }
    // Set when an episode hands over to the next one ("Up next"); cleared when the player is left.
    var playOverride: PlayTarget? by remember { mutableStateOf(null) }
    val nextFinder = remember(portalEpoch) { NextEpisodeFinder(vodCatalog) }
    val connected = session.status.let { it is SessionStatus.Ready || it is SessionStatus.Degraded }
    // A portal already saved: hand it to the session (it connects while the app is in the foreground).
    LaunchedEffect(Unit) { (loaded as? SettingsStore.Loaded.Found)?.let { session.configure(it.settings) } }

    val appVersion = remember { runCatching { appContext.packageManager.getPackageInfo(appContext.packageName, 0).versionName }.getOrNull().orEmpty().ifEmpty { "0.1.3" } }
    val effectiveUpdateChecker = remember(updateChecker, appVersion) {
        updateChecker ?: UpdateChecker(appContext.getSharedPreferences("updates", android.content.Context.MODE_PRIVATE), appVersion)
    }
    var updateStatus by remember { mutableStateOf<UpdateStatus>(UpdateStatus.Idle) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateDownloadProgress by remember { mutableStateOf<String?>(null) }
    var updateInstallMessage by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(skipInitialUpdateCheck, effectiveUpdateChecker) {
        if (!skipInitialUpdateCheck) {
            updateStatus = withContext(Dispatchers.IO) { effectiveUpdateChecker.check(force = false) }
        }
    }

    // Search: the box text and the last outcome live here so they survive opening a result and coming back.
    val searchCatalog = remember(portalEpoch) { SearchCatalog(session) }
    val searchState = remember(portalEpoch) { SearchState() }
    // The profile's content filter (rating floor), kept per profile on the device.
    val policyStore = remember { ContentPolicyStore(appContext.getSharedPreferences("search", android.content.Context.MODE_PRIVATE)) }
    var contentPolicy by remember { mutableStateOf(ContentPolicy()) }
    LaunchedEffect(profileId) { if (profileId > 0L) contentPolicy = policyStore.load(profileId) }
    // Optional online tags (themoviedb.org): the viewer's own key, sealed on the device; a background crawl that fills in age certifications.
    val tagPrefs = remember { appContext.getSharedPreferences("search", android.content.Context.MODE_PRIVATE) }
    val effectiveTagBox = remember(tagKeyBox) { tagKeyBox ?: io.github.ravindren_sm.openstream.data.AndroidKeystoreKey.box() }
    val tagKeyStore = remember(effectiveTagBox) { TmdbKeyStore(java.io.File(appContext.filesDir, "tag-key.bin"), effectiveTagBox) }
    var tagKey by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) { tagKey = withContext(Dispatchers.IO) { tagKeyStore.load() } }
    val tagEnricher = remember(effectiveDb) { io.github.ravindren_sm.openstream.data.TagEnricher(effectiveDb.titleTags()) }
    var tagTick by remember { mutableIntStateOf(0) }
    var tagKeyDialog by remember { mutableStateOf(false) }
    var backupDialogMode by remember { mutableStateOf<BackupDialogMode?>(null) }
    val tagger = remember(tagKey, effectiveDb) {
        val client = tagKey?.let { TmdbClient(it) }
        val tags = effectiveDb.titleTags()
        TitleTagger(
            storage = object : TagStorage {
                override suspend fun nextUntagged(limit: Int) = tags.untagged(limit)
                override suspend fun nextNeedingImdbId(limit: Int) = tags.needingImdbId(limit)
                override suspend fun save(tag: io.github.ravindren_sm.openstream.profiles.db.TitleTagEntity) = tags.put(tag)
                override suspend fun counts() = TaggerCounts(tags.checked(), tags.matched(), tags.graded())
            },
            api = { client }, enabled = { tagPrefs.getBoolean("tagging_on", false) }, setEnabled = { tagPrefs.edit().putBoolean("tagging_on", it).apply() },
        )
    }
    LaunchedEffect(tagger, tagTick) { withContext(Dispatchers.IO) { tagger.refreshStatus(tagKey != null) } }
    // IMDb's free ratings file, for personal use (the viewer presses Download; nothing is sent, the file comes to the device).
    var imdbBusy by remember { mutableStateOf(false) }
    var imdbMessage by remember { mutableStateOf<String?>(null) }
    var imdbCounts by remember { mutableStateOf(0 to 0) }                  // titles with an id, titles rated
    LaunchedEffect(tagTick, imdbBusy, tagger.status.counts.checked / 1000) { imdbCounts = withContext(Dispatchers.IO) { effectiveDb.titleTags().withImdbId() to effectiveDb.titleTags().imdbScored() } }
    var kidsTags by remember { mutableStateOf(KidsTags.NONE) }
    LaunchedEffect(profileId, profiles, tagger.status.counts.checked / 200) {
        kidsTags = if (profile?.isKids == true) withContext(Dispatchers.IO) {
            val rows = effectiveDb.titleTags().kidsView()
            KidsTags(rows.filter { it.certAge != null }.associate { it.id to it.certAge!! }, rows.filter { it.flagged }.mapTo(HashSet()) { it.id })
        } else KidsTags.NONE
    }
    // A Kids profile's rules sit on top of the rating floor: age label, word list, allowed categories, no Live TV.
    var kidsAllowed by remember { mutableStateOf<Set<String>>(emptySet()) }
    LaunchedEffect(profileId, profiles) { kidsAllowed = if (profile?.isKids == true) withContext(Dispatchers.IO) { repo.kidsAllowed(profileId) } else emptySet() }
    val effectivePolicy = remember(contentPolicy, profile?.id, profile?.isKids, profile?.maxAgeLevel, kidsTags, kidsAllowed, allHiddenVodIds) {
        if (profile?.isKids == true) {
            contentPolicy.copy(
                kids = KidsRules(profile.maxAgeLevel, tags = kidsTags),
                allowedCategoryIds = kidsAllowed,
                hiddenCategoryIds = allHiddenVodIds,
            )
        } else {
            contentPolicy.copy(
                allowedCategoryIds = null,
                hiddenCategoryIds = allHiddenVodIds,
            )
        }
    }
    val vodCategoryRule: (io.github.ravindren_sm.openstream.data.VodCategory) -> Boolean = remember(profile, kidsAllowed) {
        { c -> profile == null || ParentalPolicy.categoryVisible(profile, c.id, io.github.ravindren_sm.openstream.provider.PortalText.decodeEntities(c.title), kidsAllowed) }
    }
    // The household PIN: ask for it before an action, or set one first when none exists yet.
    var pinPrompt by remember { mutableStateOf<PinPrompt?>(null) }
    val shellScope = rememberCoroutineScope()
    fun withPin(title: String, action: () -> Unit) {
        shellScope.launch { if (!withContext(Dispatchers.IO) { repo.pins.isSet() }) action() else pinPrompt = PinPrompt(title, false, action) }
    }
    fun choosePin(title: String, action: () -> Unit) { pinPrompt = PinPrompt(title, true, action) }

    // ---- profile actions ----
    var pinIsSet by remember { mutableStateOf(false) }
    LaunchedEffect(pinPrompt == null, profiles) { pinIsSet = withContext(Dispatchers.IO) { repo.pins.isSet() } }
    var showCompletedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showHistoryTick by remember { mutableIntStateOf(0) }
    fun startAs(p: ProfileInfo) {
        profileId = p.id
        profilePrefs.edit().putLong("last_profile", p.id).apply()
        profileOverlay = ProfileOverlay.Closed
        searchState.query = ""; searchState.phase = SearchPhase.Idle; searchState.shown = null; searchState.shownKey = null
        if (p.isKids && searchState.filters.scope == SearchScope.LIVE) {
            searchState.filters = searchState.filters.copy(scope = SearchScope.ALL)
        }
        showDetail = null; showCompletedKeys = emptySet(); dueReminder = null; multiViewLeft = null; catchUpTarget = null; shellNotice = null
        if (p.isKids) miniPlayer.stop()
        stack = NavStack.start(Route.HOME)
    }
    // Leaving a Kids profile needs the PIN (when one is set); every other switch is free.
    fun chooseProfile(p: ProfileInfo) { if (profile?.isKids == true && p.id != profileId) withPin("Enter the PIN to switch profile") { startAs(p) } else startAs(p) }
    var kidsChoices by remember { mutableStateOf<List<io.github.ravindren_sm.openstream.ui.components.Choice>>(emptyList()) }
    var kidsPickAllowed by remember { mutableStateOf<Set<String>>(emptySet()) }
    fun saveProfile(d: ProfileDraft) {
        val before = profiles.firstOrNull { it.id == d.id }
        val needsPin = (d.isKids && before?.isKids != true) || (d.showAdult && before?.showAdultCategories != true)
        fun doSave() {
            shellScope.launch {
                val (updatedProfiles, updatedKidsAllowed) = withContext(Dispatchers.IO) {
                    val info = ProfileInfo(d.id, d.name, d.isKids, d.maxAgeLevel, d.showAdult, d.colorIndex)
                    val saved = if (d.id == 0L) repo.create(d.name, d.colorIndex, d.isKids, d.maxAgeLevel, d.showAdult) else { repo.update(info, d.colorIndex); info }
                    // A new Kids profile starts with the categories whose names look kid-friendly; an adult can change them afterwards.
                    if (d.isKids && before?.isKids != true) {
                        val cats = listOf(VodKind.MOVIES, VodKind.SHOWS).flatMap { k -> (vodCatalog.categories(k) as? CatalogResult.Ok)?.value.orEmpty() }
                        repo.seedKidsAllowed(saved.id, cats.map { it.id to PortalText.decodeEntities(it.title) })
                    }
                    val all = repo.profiles()
                    val allowed = if (saved.id == profileId) { if (saved.isKids) repo.kidsAllowed(saved.id) else emptySet() } else null
                    all to allowed
                }
                profiles = updatedProfiles
                updatedKidsAllowed?.let { kidsAllowed = it }
            }
        }
        // Kids profiles and adult categories only mean something with a PIN: set one first if the household has none.
        if (needsPin) shellScope.launch { if (!withContext(Dispatchers.IO) { repo.pins.isSet() }) choosePin("Choose a PIN to protect Kids profiles") { doSave() } else doSave() } else doSave()
    }
    fun deleteProfile(p: ProfileInfo) {
        shellScope.launch {
            val rest = withContext(Dispatchers.IO) {
                repo.delete(p.id)
                repo.profiles()
            }
            profiles = rest
            if (p.id == profileId) rest.firstOrNull()?.let(::startAs)
        }
    }
    suspend fun verifyPin(pin: String): String? = when (val r = withContext(Dispatchers.IO) { repo.pins.verify(pin) }) {
        PinResult.Ok, PinResult.NotSet -> null
        is PinResult.Wrong -> "Wrong PIN. ${r.attemptsLeft} ${if (r.attemptsLeft == 1) "try" else "tries"} left."
        is PinResult.Locked -> "Too many tries. Wait ${((r.untilMillis - System.currentTimeMillis()) / 1000 + 1).coerceAtLeast(1)} seconds."
    }
    // Per-profile switches: order search by viewing stats (on by default), and use the saved search defaults beyond search (off by default).
    var orderByStats by remember { mutableStateOf(true) }
    var applyDefaultsEverywhere by remember { mutableStateOf(false) }
    LaunchedEffect(profileId) {
        if (profileId > 0L) { orderByStats = policyStore.flag(profileId, "order_by_stats", true); applyDefaultsEverywhere = policyStore.flag(profileId, "apply_defaults", false) }
    }
    var personalization by remember { mutableStateOf(io.github.ravindren_sm.openstream.data.Personalization()) }
    var statsTick by remember { mutableIntStateOf(0) }
    var statsSummary by remember { mutableStateOf("Nothing yet") }
    LaunchedEffect(profileId, statsTick) {
        if (profileId <= 0L) return@LaunchedEffect
        withContext(Dispatchers.IO) {
            personalization = repo.personalization(profileId)
            suspend fun top(kind: String) = repo.topStats(profileId, kind, 3).joinToString(", ") { it.label }
            val parts = listOf("Shows" to top("TITLE"), "Genres" to top("GENRE"), "Languages" to top("LANGUAGE")).filter { it.second.isNotEmpty() }
            statsSummary = if (parts.isEmpty()) "Nothing yet" else parts.joinToString(" · ") { "${it.first}: ${it.second}" }
        }
    }
    val tileScopeForSearch = rememberCoroutineScope()
    fun recordSearch(text: String) { tileScopeForSearch.launch(Dispatchers.IO) { repo.recordSearch(profileId, text) } }
    LaunchedEffect(searchState.query, searchState.submitTick, connected, searchState.filters, effectivePolicy, orderByStats) {
        val q = searchState.query.trim()
        if (q.length < SearchRanking.MIN_QUERY) {
            if (!searchState.filters.isActive) { searchState.phase = SearchPhase.Idle; searchState.shown = null; searchState.shownKey = null }
            return@LaunchedEffect
        }
        // A dropped connection keeps what is on screen; the search runs again once it is back.
        if (!connected) return@LaunchedEffect
        val submitted = searchState.submitTick > 0 && searchState.submitTick != lastSubmitHandled
        // The same search already answered (for example the connection blinked, or the policy object was rebuilt): keep it.
        val key = listOf(q, searchState.filters.encode(), effectivePolicy.hashCode(), orderByStats).joinToString("\u0001")
        if (key == searchState.shownKey && searchState.phase is SearchPhase.Done) { lastSubmitHandled = searchState.submitTick; return@LaunchedEffect }
        // Wait for a pause in typing (shorter once there are three letters), unless Done was pressed.
        delay(if (submitted) 0L else if (q.length >= 3) 350L else 800L)
        lastSubmitHandled = searchState.submitTick
        searchState.phase = SearchPhase.Loading
        val result = withContext(Dispatchers.IO) {
            searchCatalog.search(q, searchState.filters, searchState.categories, effectivePolicy, if (orderByStats) personalization else null, tagEnricher::enrich) { query ->
                if (isKids) return@search emptyList()
                val needle = SearchRanking.normalize(query)
                val now = nowSecProvider()
                val gameHits = sportsState.games.current(now)
                    .filter { l -> l.channel.id !in hiddenLiveIds && SearchRanking.normalize(l.programme?.name.orEmpty()).contains(needle) }
                val groupedGames = io.github.ravindren_sm.openstream.data.GameGroups.group(gameHits).map { g ->
                    val label = if (g.live) "Live now" else "Upcoming"
                    val ch = if (g.feeds.size == 1) "1 channel" else "${g.feeds.size} channels"
                    io.github.ravindren_sm.openstream.data.ProgramHit(g.title, "$label · $ch", g.live, g.feeds.map { it.channel })
                }
                val guideHits = guideLoader.cachedGuides().flatMap { cg ->
                    cg.programmes.filter { it.stopSec > now && SearchRanking.normalize(it.name).contains(needle) }
                        .take(1).map { p -> cg.channel to p }
                }.groupBy { (_, p) -> SearchRanking.normalize(p.name) }.values.take(8).mapNotNull { entries ->
                    val first = entries.firstOrNull() ?: return@mapNotNull null
                    val title = PortalText.decodeEntities(first.second.name)
                    val live = entries.any { (_, p) -> p.startSec <= now }
                    val ch = if (entries.size == 1) PortalText.decodeEntities(first.first.name) else "${entries.size} channels"
                    io.github.ravindren_sm.openstream.data.ProgramHit(title, (if (live) "Live now" else "Upcoming") + " · $ch", live, entries.map { it.first })
                }
                (groupedGames + guideHits).distinctBy { SearchRanking.normalize(it.title) }.take(12)
            }
        }
        searchState.phase = when (result) {
            is CatalogResult.Ok -> { searchState.shown = result.value; searchState.shownKey = key; SearchPhase.Done(result.value) }
            is CatalogResult.Failed -> SearchPhase.Failed(result.message)
        }
        if (submitted && result is CatalogResult.Ok) recordSearch(q)
    }

    // Filters: the portal's categories (for the pickers and the language choices) and the saved default set.
    val searchPrefs = remember { appContext.getSharedPreferences("search", android.content.Context.MODE_PRIVATE) }
    LaunchedEffect(portalEpoch) {
        val saved = searchPrefs.getString("default_filters", null)?.let(SearchFilters::decode)?.takeIf { it.isActive }
        searchState.defaultFilters = saved
        if (saved != null) searchState.filters = saved           // the default applies from the start of each visit
    }
    LaunchedEffect(stack.current.route == Route.SEARCH, connected, vodCatalog, profile?.showAdultCategories, isKids, kidsAllowed, allHiddenVodIds) {
        if (stack.current.route == Route.SEARCH && connected) {
            val allowAdult = !isKids && profile?.showAdultCategories == true
            when (val r = withContext(Dispatchers.IO) { vodCatalog.allCategories() }) {
                is CatalogResult.Ok -> searchState.categories = r.value.filter { cat ->
                    (allowAdult || !CategoryRules.isAdult(cat.title)) &&
                        cat.id !in allHiddenVodIds &&
                        (!isKids || cat.id in kidsAllowed)
                }
                is CatalogResult.Failed -> Unit
            }
        }
    }
    // Pinned categories and the live group, shown as rows on Home. Pins are per profile; each row asks the portal once and is kept 10 minutes.
    var pins: List<io.github.ravindren_sm.openstream.profiles.db.PinnedCategoryEntity> by remember { mutableStateOf(emptyList()) }
    suspend fun loadPins() {
        pins = withContext(Dispatchers.IO) {
            listOf(PinKinds.MOVIES, PinKinds.SHOWS, PinKinds.LIVE, PIN_KIND_CUSTOM_GROUP).flatMap { repo.pinnedCategories(profileId, it) }
        }
    }
    LaunchedEffect(profileId) { if (profileId > 0L) loadPins() }
    val homeFeed = remember(portalEpoch) { HomeFeed(vodCatalog, liveCatalog) }
    var pinnedRows: List<PinnedRow> by remember { mutableStateOf(emptyList()) }
    fun togglePin(kind: String, id: String, title: String) {
        tileScopeForSearch.launch {
            withContext(Dispatchers.IO) {
                val exists = pins.any { it.kind == kind && it.categoryId == id }
                if (exists) repo.unpinCategory(profileId, kind, id)
                else {
                    if (kind == PinKinds.LIVE) pins.filter { it.kind == PinKinds.LIVE }.forEach { repo.unpinCategory(profileId, PinKinds.LIVE, it.categoryId) }
                    repo.pinCategory(profileId, kind, id, title)
                }
            }
            loadPins()
        }
    }
    val pinnedCustomGroupIds = remember(pins) {
        pins.filter { it.kind == PIN_KIND_CUSTOM_GROUP }.mapNotNullTo(HashSet()) { it.categoryId.toLongOrNull() }
    }
    val pinnedCustomGroups = remember(customGroups, customGroupMembers, pinnedCustomGroupIds, isKids) {
        if (isKids) emptyList()
        else customGroups.filter { it.id in pinnedCustomGroupIds }.map { cg ->
            val chs = customGroupMembers.filter { it.groupId == cg.id }.sortedBy { it.position }.map { m ->
                LiveChannel(m.channelId, m.channelNumber, m.channelName, m.playCmd, m.logo)
            }
            PinnedCustomGroupRow(cg, chs)
        }
    }
    // The guide's first group: favorites when there are some, otherwise the portal's first group ("All channels").
    val onGuide = stack.current.route == Route.TV_GUIDE
    LaunchedEffect(onGuide, connected, favorites.all.size, hiddenLiveIds) {
        if (!onGuide || !connected || guideState.groupId != null) return@LaunchedEffect
        if (!liveState.genresLoaded) withContext(Dispatchers.IO) { liveState.loadGenres() }
        val favs = favorites.channels()
        if (favs.isNotEmpty()) guideState.select(FAVORITES_GROUP, "Favorites", PagedChannels.fixed(favs.map(FavoriteItems::toChannel)))
        else liveState.genres.firstOrNull { it.id !in hiddenLiveIds }?.let { g -> guideState.select(g.id, PortalText.decodeEntities(g.title), PagedChannels { page -> liveCatalog.channels(g.id, page) }) }
    }
    // Type-ahead suggestions from text already on the device; the channel list is read ahead once Search is first opened.
    val onSearchRoute = stack.current.route == Route.SEARCH
    var channelsWarm by remember(portalEpoch) { mutableStateOf(false) }
    LaunchedEffect(onSearchRoute, connected, searchCatalog) {
        if (onSearchRoute && connected && !channelsWarm) { withContext(Dispatchers.IO) { searchCatalog.warmChannels() }; channelsWarm = true }
    }
    val searchSources = remember(portalEpoch, repo, effectiveDb) { SearchSources(repo, favorites, effectiveDb.catalogIndex()) { searchCatalog.cachedChannelNames() } }
    // The title index: opt-in, gentle, runs only while connected and not playing.
    val indexer = remember(portalEpoch, effectiveDb) { TitleIndexer(vodCatalog, effectiveDb.catalogIndex(), appContext.getSharedPreferences("search", android.content.Context.MODE_PRIVATE)) }
    // Saved searches: named searches over the on-device title index (per profile; adult profiles only).
    val savedStore = remember { io.github.ravindren_sm.openstream.data.SavedSearchStore(appContext.getSharedPreferences("saved_searches", android.content.Context.MODE_PRIVATE)) }
    val savedRunner = remember(effectiveDb, tagEnricher) { io.github.ravindren_sm.openstream.data.SavedSearchRunner(effectiveDb.catalogIndex(), tagEnricher) }
    LaunchedEffect(searchState.query, searchState.filters, effectivePolicy, indexer.status.titles > 0) {
        val q = searchState.query.trim()
        val f = searchState.filters
        if (q.length < SearchRanking.MIN_QUERY && f.isActive && indexer.status.titles > 0) {
            val inlineKey = listOf("_inline", f.encode(), effectivePolicy.hashCode()).joinToString("\u0001")
            if (inlineKey == searchState.shownKey && searchState.phase is SearchPhase.Done) return@LaunchedEffect
            searchState.phase = SearchPhase.Loading
            val inlineResults = withContext(Dispatchers.IO) {
                val allowed = effectivePolicy.allowedCategoryIds
                if (allowed != null && allowed.isEmpty()) {
                    io.github.ravindren_sm.openstream.data.SearchResults(emptyList(), emptyList(), emptyList(), note = "No categories are allowed for this profile.")
                } else {
                    val base = io.github.ravindren_sm.openstream.data.SavedSearch.fromFilters("_inline", f).copy(yearFrom = f.yearFrom)
                    val res = savedRunner.run(base, policy = effectivePolicy)
                    val adultIds = (moviesState.categories + showsState.categories).filter { CategoryRules.isAdult(PortalText.decodeEntities(it.title)) }.mapTo(HashSet()) { it.id }
                    val items = res.items.filter { (!isKids && profile?.showAdultCategories == true || it.categoryId !in adultIds) && effectivePolicy.passes(it) && io.github.ravindren_sm.openstream.data.FilterRules.passes(it, f) }
                    val movies = io.github.ravindren_sm.openstream.data.TitleMerge.group(items.filter { !it.isSeries })
                    val shows = io.github.ravindren_sm.openstream.data.TitleMerge.group(items.filter { it.isSeries })
                    io.github.ravindren_sm.openstream.data.SearchResults(movies = movies, shows = shows, channels = emptyList())
                }
            }
            searchState.shown = inlineResults; searchState.shownKey = inlineKey; searchState.phase = SearchPhase.Done(inlineResults)
        }
    }
    var savedList by remember(profileId) { mutableStateOf(savedStore.list(profileId)) }
    var savedSelectedId: String? by remember(profileId) { mutableStateOf(null) }
    var savedResults: io.github.ravindren_sm.openstream.ui.screens.SavedResults? by remember { mutableStateOf(null) }
    var savedLoading by remember { mutableStateOf(false) }
    LaunchedEffect(savedSelectedId, savedList, effectivePolicy, profile?.showAdultCategories) {
        val sel = savedList.firstOrNull { it.id == savedSelectedId }
        if (sel == null) { savedResults = null; return@LaunchedEffect }
        savedLoading = true
        val res = withContext(Dispatchers.IO) { savedRunner.run(sel, policy = effectivePolicy) }
        // The same rules as the browse screens: adult categories only for a profile that shows them, and the profile's rating policy.
        val adultIds = (moviesState.categories + showsState.categories).filter { CategoryRules.isAdult(io.github.ravindren_sm.openstream.provider.PortalText.decodeEntities(it.title)) }.mapTo(HashSet()) { it.id }
        val items = res.items.filter { (profile?.showAdultCategories == true && !isKids || it.categoryId !in adultIds) && effectivePolicy.passes(it) }
        savedResults = io.github.ravindren_sm.openstream.ui.screens.SavedResults(items, if (items.size == res.items.size) res.total else items.size)
        savedLoading = false
    }
    var indexTick by remember { mutableIntStateOf(0) }
    // The profile's content filter (rating floor), kept per profile on the device, and the on-device copy of the catalog.
    val indexedTitles = remember(effectiveDb, tagEnricher) { IndexedTitles(effectiveDb.catalogIndex(), enricher = tagEnricher) }
    val hydrator = remember(portalEpoch) { VodHydrator(session) }
    androidx.compose.runtime.SideEffect {
        for (st in listOf(moviesState, showsState)) { st.indexed = indexedTitles; st.enricher = tagEnricher::enrich; st.ready = { id -> id in indexer.readyCategories } }
    }
    LaunchedEffect(effectivePolicy, moviesState, showsState) { moviesState.applyProfilePolicy(effectivePolicy); showsState.applyProfilePolicy(effectivePolicy) }
    LaunchedEffect(vodCategoryRule, moviesState, showsState) { moviesState.applyCategoryRule(vodCategoryRule); showsState.applyCategoryRule(vodCategoryRule) }
    // The saved search defaults, when this profile asked for them everywhere.
    val defaultScope = if (applyDefaultsEverywhere) searchState.defaultFilters?.takeIf { it.isActive }?.let(::DefaultScope) else null
    // The live groups the viewer may see (the set the TV Guide offers): the Sports rail and the NFL search use these.
    val visibleGenres = liveState.allGenres.filter { g -> liveState.genres.any { it.id == g.id } && g.id !in hiddenLiveIds && (defaultScope?.groupAllowed(g) ?: true) }

    // The games search runs in the background, at most once an hour, so Sports has games ready when opened. Never while
    // something plays (a stream request must not wait behind guide requests), never on a Kids profile, and only while the app
    // is on screen: in the background (another IPTV app open, the stick asleep) it would be a second session on the account.
    val lifecycleOwner = LocalLifecycleOwner.current
    val lifecycleState by lifecycleOwner.lifecycle.currentStateAsState()
    val appOnScreen = lifecycleState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)
    val playing = stack.current.route == Route.LIVE_PLAYER || stack.current.route == Route.VOD_PLAYER || stack.current.route == Route.MULTI_VIEW
    val nflGenres by androidx.compose.runtime.rememberUpdatedState(visibleGenres)
    LaunchedEffect(connected, playing, appOnScreen, isKids, portalEpoch) {
        if (!connected || playing || !appOnScreen || isKids) return@LaunchedEffect
        delay(20_000)   // let start-up and whatever the viewer opens first go ahead
        if (!liveState.genresLoaded) withContext(Dispatchers.IO) { liveState.loadGenres() }
        while (true) {
            // The groups reach this state on the redraw after they load; check again shortly instead of waiting a full minute
            // (a run once lost its pass that way: the viewer started a game inside that minute).
            if (nflGenres.isEmpty()) { delay(2_000); continue }
            val games = sportsState.games
            if ((games.running || games.due()) && nflGenres.isNotEmpty()) withContext(Dispatchers.IO) { games.refresh(nflGenres) }
            delay(60_000)
        }
    }
    // 15-second sports reminder ticker.
    LaunchedEffect(profileId, reminders, isKids) {
        if (profileId <= 0L || isKids) {
            dueReminder = null
            return@LaunchedEffect
        }
        while (true) {
            dueReminder = SportsReminderLogic.dueReminders(reminders, nowSecProvider()).firstOrNull()
            delay(15_000L)
        }
    }
    // Mini-player lifecycle, route, and portal-epoch release rules.
    LaunchedEffect(stack.current.route) { miniPlayer.onRouteChanged(stack.current.route) }
    LaunchedEffect(portalEpoch) { miniPlayer.onPortalEpochChanged(portalEpoch) }
    DisposableEffect(lifecycleOwner, miniPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) {
                miniPlayer.onLifecycleStop()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    LaunchedEffect(defaultScope?.summary(), moviesState, showsState, liveState, profile?.showAdultCategories) {
        moviesState.applyScope(defaultScope); showsState.applyScope(defaultScope)
        liveState.applyGroupFilter { g -> (profile?.showAdultCategories == true || !CategoryRules.isAdult(io.github.ravindren_sm.openstream.provider.PortalText.decodeEntities(g.title))) && (defaultScope?.groupAllowed(g) ?: true) }
    }
    val canIndex = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    androidx.compose.runtime.SideEffect {
        canIndex.set(connected && stack.current.route !in setOf(Route.LIVE_PLAYER, Route.VOD_PLAYER, Route.MULTI_VIEW, Route.SETUP) && searchState.phase !is SearchPhase.Loading)
        searchState.index = indexer.status
    }
    val canTag = remember { java.util.concurrent.atomic.AtomicBoolean(false) }
    androidx.compose.runtime.SideEffect { canTag.set(stack.current.route !in setOf(Route.LIVE_PLAYER, Route.VOD_PLAYER, Route.MULTI_VIEW, Route.SETUP)) }
    LaunchedEffect(tagger, tagTick) { if (tagKey != null && tagPrefs.getBoolean("tagging_on", false)) withContext(Dispatchers.IO) { tagger.run { canTag.get() } } }
    // While the title index is building keep this window awake, or the screensaver would stop the crawl (the app releases its
    // portal session when it is not in front). A flag on this app's own window: no device setting changes.
    val rootView = androidx.compose.ui.platform.LocalView.current
    androidx.compose.runtime.SideEffect { rootView.keepScreenOn = indexer.status.enabled && !indexer.status.complete }
    LaunchedEffect(portalEpoch) { if (portalEpoch > 0) indexer.clear() }
    LaunchedEffect(indexer) { withContext(Dispatchers.IO) { indexer.refreshStatus() } }
    LaunchedEffect(indexer, indexTick) { if (indexer.enabled) withContext(Dispatchers.IO) { indexer.run { canIndex.get() } } }
    // Suggestions follow the typed text only. Once a query has a list it stays put while the viewer moves through it, even if the
    // title index or the channel list grows in the background (that used to reorder the rows under the viewer's focus).
    var suggestedFor by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(searchState.query, favorites.all, channelsWarm, indexer.status.titles / 500, profileId, onSearchRoute, effectivePolicy) {
        if (!onSearchRoute) return@LaunchedEffect
        val key = "$profileId\u0001${searchState.query}\u0001${effectivePolicy.hashCode()}"
        if (key == suggestedFor && searchState.suggestions.isNotEmpty()) return@LaunchedEffect
        delay(120)
        searchState.suggestions = withContext(Dispatchers.IO) { searchSources.suggestions(profileId, searchState.query, effectivePolicy) }
        suggestedFor = key
    }
    // A picker for the versions of a title opened from Search, and which versions the open page has.
    var pickerOpen by remember { mutableStateOf(false) }
    var autoPlayNext by remember { mutableStateOf(searchPrefs.getBoolean("autoplay_next", true)) }
    var detailVersions: List<VodItem> by remember { mutableStateOf(emptyList()) }

    fun openMultiView(channel: LiveChannel, channelList: List<LiveChannel>) {
        if (isKids) return
        miniPlayer.stop()
        multiViewLeft = channel
        multiViewChannels = channelList.ifEmpty { liveState.channels.items }
        stack = stack.navigate(Route.MULTI_VIEW, emptyMap(), currentFocusId = memory.focusedId)
    }

    fun toggleReminder(channel: LiveChannel, programme: EpgProgramme) {
        if (profileId <= 0L) return
        val rid = SportsReminderLogic.reminderId(channel.id, programme.startSec)
        shellScope.launch {
            withContext(Dispatchers.IO) {
                if (rid in reminderIds) repo.removeReminder(profileId, rid)
                else repo.upsertReminder(SportsReminderLogic.createEntity(profileId, channel, programme))
            }
            reminders = withContext(Dispatchers.IO) { repo.activeReminders(profileId) }
        }
    }

    BackHandler {
        if (memory.justFinishedEditing()) return@BackHandler    // that Back closed a keyboard
        val previous = stack.goBack()
        if (previous == null) onExit() else stack = previous
    }

    val topTab: Route? = stack.frames.lastOrNull { it.route.isTab }?.route

    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().background(Tokens.BgCanvas)) {
    Column(Modifier.fillMaxSize()) {
        if (stack.current.route == Route.SETUP) {
            SetupScreen(
                store = store,
                memory = memory,
                notice = notice,
                onSaved = { settings -> session.configure(settings); portalUrl = settings.portalUrl; portalEpoch++; stack = NavStack.start(Route.HOME) },
                onSkip = { stack = NavStack.start(Route.HOME) },
                companionPort = companionPort,
                verifyPortal = verifyPortal,
                onCompanionServerChange = onCompanionServerChange,
            )
        } else if (stack.current.route == Route.LIVE_PLAYER) {
            // Full screen: no tab bar or status line over the video (a focused tab would leave on Select).
            val index = stack.current.params["item"]?.toIntOrNull() ?: -1
            val fromFavorites = stack.current.params["src"] == "fav"
            val from = stack.current.params["from"]
            val activePlayerChannels = (if (fromFavorites) favPlayer else null) ?: liveState.channels
            key(index, activePlayerChannels, livePlayerLaunchToken) {
                LivePlayerScreen(
                    channels = activePlayerChannels, startIndex = index, playback = livePlayback, memory = memory, guide = guideLoader,
                    findVersions = searchCatalog::versionsOf,
                    onChannelChanged = { i ->
                        // Back should land on the channel being watched, with its row on screen.
                        if (fromFavorites) {
                            stack = stack.withPreviousFocus(when (from) { "home" -> homeFavChannelFocusId(i); "search" -> searchChannelFocusId(i); "guide" -> guideRowFocusId(i); "sports" -> sportsRowFocusId(i); "homepin" -> homePinFocusId(stack.current.params["row"]?.toIntOrNull() ?: 0, i); "live" -> channelFocusId(i); else -> favChannelFocusId(i) })
                        } else {
                            stack = stack.withPreviousFocus(channelFocusId(i))
                            liveState.channelListState.requestScrollToItem(maxOf(i - 3, 0))
                        }
                    },
                    miniPlayer = if (isKids) null else miniPlayer,
                    onMinimizeToMiniPlayer = if (isKids) null else ({
                        val prev = stack.goBack()
                        stack = prev ?: NavStack.start(Route.LIVE_TV)
                    }),
                    onOpenMultiView = if (isKids) null else ({ ch -> openMultiView(ch, activePlayerChannels.items) }),
                    trackPrefs = trackPrefs,
                    healthRegistry = healthRegistry,
                    fallbackCandidates = liveFallbackCandidates,
                    sleepTimer = sleepTimer,
                )
            }
        } else if (stack.current.route == Route.MULTI_VIEW) {
            val left = multiViewLeft ?: liveState.channels.items.firstOrNull()
            if (isKids || left == null) {
                UnavailableScreen(message = if (isKids) "Multi-view is not available in Kids profiles." else "No channel available for Multi-view.")
            } else {
                MultiViewScreen(
                    initialLeft = left,
                    channels = multiViewChannels.ifEmpty { liveState.channels.items },
                    playback = livePlayback,
                    memory = memory,
                    onBack = {
                        val previous = stack.goBack()
                        if (previous == null) onExit() else stack = previous
                    },
                )
            }
        } else if (stack.current.route == Route.VOD_PLAYER) {
            val target: PlayTarget? = if (playOverride != null) {
                playOverride
            } else if (stack.current.params["play"] == "catchup") {
                catchUpTarget
            } else if (stack.current.params["play"] == "history") {
                historyTarget
            } else if (stack.current.params["play"] == "episode") {
                showDetail?.playTarget
            } else if (stack.current.params["src"] == "fav") {
                favItem?.let { PlayTarget(it, it.name, ResumeKeys.movie(it.id)) }
            } else {
                val browse = if (stack.current.params["kind"] == VodKind.SHOWS.name) showsState else moviesState
                browse.titles.items.getOrNull(stack.current.params["item"]?.toIntOrNull() ?: -1)
                    ?.let { PlayTarget(it, it.name, ResumeKeys.movie(it.id), languageText = browse.categories.getOrNull(browse.selected)?.title) }
            }
            VodPlayerScreen(target = target, playback = vodPlayback, resume = resumeStore, memory = memory, portalUrl = portalUrl, history = recorder,
                findNext = nextFinder::find, autoPlayNext = autoPlayNext,
                onPlayNext = { next ->
                    playOverride = next
                    // Opened from the show page: Back lands on the episode now playing, not the one first chosen.
                    val below = stack.frames.getOrNull(stack.frames.size - 2)?.route
                    val page = showDetail
                    val key = io.github.ravindren_sm.openstream.data.NextEpisodeLogic.parseKey(next.resumeKey)
                    if (below == Route.SHOW_DETAIL && page != null && key != null && key.first == page.show.id) {
                        page.showPlayed(key.second, key.third)?.let { stack = stack.withPreviousFocus(it) }
                    }
                },
                catchUpPlayback = catchUpPlayback,
                trackPrefs = trackPrefs,
                sleepTimer = sleepTimer,
            )
        } else {
            TopNavBar(
                activeTab = topTab,
                memory = memory,
                onSelectTab = { tab ->
                    // A Kids profile needs the PIN to reach Settings (where profiles and the PIN live).
                    if (tab == Route.SETTINGS && isKids) withPin("Enter the PIN to open Settings") { stack = stack.resetToTab(tab) }
                    else stack = stack.resetToTab(tab)
                },
                tabs = KidsRoutes.tabs(isKids),
            )
            androidx.compose.foundation.layout.Box(Modifier.weight(1f).fillMaxSize()) {
            if (stack.current.route == Route.HOME) {
                HomeScreen(
                    continueTiles = continueTiles, recentTiles = recentTiles, portalUrl = portalUrl, memory = memory,
                    pinnedRows = pinnedRows,
                    onOpenPinnedTitle = { item ->
                        if (item.isSeries) {
                            detailVersions = emptyList()
                            if (showDetail?.show?.id != item.id) showDetail = ShowDetailState(item, vodCatalog)
                            stack = stack.navigate(Route.SHOW_DETAIL, emptyMap(), currentFocusId = memory.focusedId)
                        } else {
                            favItem = item; detailVersions = emptyList()
                            stack = stack.navigate(Route.MOVIE_DETAIL, mapOf("src" to "fav"), currentFocusId = memory.focusedId)
                        }
                    },
                    onOpenPinnedChannel = { r, list, i ->
                        liveFallbackCandidates = emptyList()
                        favPlayer = PagedChannels.fixed(list)
                        openLivePlayer(mapOf("item" to "$i", "src" to "fav", "from" to "homepin", "row" to "$r"))
                    },
                    favoriteChannels = favorites.channels(),
                    onRemoveFavoriteChannel = { f -> favorites.toggle(f.kind, f.refId, f.name, f.posterUri, f) },
                    onOpenFavoriteChannel = { i ->
                        liveFallbackCandidates = emptyList()
                        favPlayer = PagedChannels.fixed(favorites.channels().map(FavoriteItems::toChannel))
                        openLivePlayer(mapOf("item" to "$i", "src" to "fav", "from" to "home"))
                    },
                    onTileAction = { tile, action ->
                        tileScope.launch {
                            handleHomeTileAction(
                                tile = tile,
                                action = action,
                                profileId = profileId,
                                repo = repo,
                                resumeStore = resumeStore,
                                upNextResolver = upNextResolver,
                                reloadTiles = ::loadTiles,
                            )
                        }
                    },
                    onResume = { tile ->
                        // Rebuild the play target from what was stored: the command plays it, the resume key finds the position.
                        val file = VodItem(tile.resumeKey, tile.title, false, false, false, tile.playCmd, emptyList())
                        historyTarget = PlayTarget(
                            file, if (tile.subtitle != null) "${tile.title}: ${tile.subtitle}" else tile.title, tile.resumeKey,
                            kind = tile.kind, titleId = tile.titleId, subtitle = tile.subtitle, posterUri = tile.posterUri, historyTitle = tile.title,
                        )
                        openVodPlayer(mapOf("play" to "history"))
                    },
                    onDoor = { route -> stack = stack.enterTab(route).let { s -> memory.focusedId?.let(s::withPreviousFocus) ?: s } },   // Back returns to the button used, not the tab
                    liveAllowed = !isKids,
                    savedSearches = if (isKids) emptyList() else savedList,
                    onOpenSaved = { s ->
                        savedSelectedId = s.id
                        stack = stack.enterTab(Route.SAVED).let { st -> memory.focusedId?.let(st::withPreviousFocus) ?: st }   // Back returns to the tile used
                    },
                    pinnedCustomGroups = pinnedCustomGroups,
                    onOpenCustomGroupChannel = { _, list, i ->
                        liveFallbackCandidates = emptyList()
                        favPlayer = PagedChannels.fixed(list)
                        openLivePlayer(mapOf("item" to "$i", "src" to "fav", "from" to "home"))
                    },
                )
            } else if (stack.current.route == Route.MOVIES || stack.current.route == Route.SHOWS) {
                val browse = if (stack.current.route == Route.SHOWS) showsState else moviesState
                val kindKey = if (browse.kind == VodKind.SHOWS) PinKinds.SHOWS else PinKinds.MOVIES
                VodBrowseScreen(
                    state = browse, connected = connected, portalUrl = portalUrl, memory = memory, isFavorite = favorites::isVod,
                    isPinned = { c -> pins.any { it.kind == kindKey && it.categoryId == c.id } },
                    onTogglePin = { c -> togglePin(kindKey, c.id, c.title) },
                    hiddenCategoryIds = if (browse.kind == VodKind.SHOWS) hiddenShowIds else hiddenMovieIds,
                    onHideCategory = { c ->
                        if (profileId > 0L) {
                            shellScope.launch {
                                withContext(Dispatchers.IO) { repo.hideCategory(profileId, kindKey, c.id, PortalText.decodeEntities(c.title)) }
                                hiddenCategories = withContext(Dispatchers.IO) { repo.hiddenCategories(profileId) }
                            }
                        }
                    },
                    onOpen = { index, entry ->
                        // The portal keeps shows among the movies: the title's own flag decides which page opens.
                        val focusId = titleFocusId(index)
                        fun open(item: VodItem) {
                            val route = if (item.isSeries) Route.SHOW_DETAIL else Route.MOVIE_DETAIL
                            detailVersions = emptyList()
                            if (item.isSeries && showDetail?.show?.id != item.id) showDetail = ShowDetailState(item, vodCatalog)
                            stack = stack.navigate(route, mapOf("item" to "$index", "kind" to browse.kind.name), currentFocusId = focusId)
                        }
                        val category = browse.categories.getOrNull(browse.selected)
                        if (browse.usingIndex && entry.description == null && category != null) {
                            // A row from the device copy has no description or cast: fetch the full entry, then open.
                            tileScopeForSearch.launch {
                                val full = withContext(Dispatchers.IO) { tagEnricher.enrich(listOf(hydrator.hydrate(entry, category.id))).first() }
                                browse.titles.replaceAt(index, full)
                                open(full)
                            }
                        } else open(entry)
                    },
                )
            } else if (stack.current.route == Route.MOVIE_DETAIL) {
                val browse = if (stack.current.params["kind"] == VodKind.SHOWS.name) showsState else moviesState
                val index = stack.current.params["item"]?.toIntOrNull() ?: -1
                val movie = if (stack.current.params["src"] == "fav") favItem else browse.titles.items.getOrNull(index)
                val movieVersions = if (detailVersions.any { it.id == movie?.id }) detailVersions else emptyList()
                MovieDetailScreen(
                    item = movie, portalUrl = portalUrl, memory = memory,
                    onShowVersions = if (movieVersions.size > 1) ({ pickerOpen = true }) else null, versionCount = movieVersions.size,
                    favorite = movie?.let(favorites::isVod) ?: false,
                    onToggleFavorite = { movie?.let(favorites::toggleVod) },
                    onPlay = { openVodPlayer(stack.current.params) },
                    // Down from the tab bar comes back to Play, not to whichever button sits under the tab.
                    modifier = Modifier.enterAt(memory, setOf(FocusDirection.Down)) { DETAIL_PLAY_ID },
                )
            } else if (stack.current.route == Route.SHOW_DETAIL) {
                val detail = showDetail
                if (detail == null) {
                    UnavailableScreen()
                } else {
                    val showVersions = if (detailVersions.any { it.id == detail.show.id }) detailVersions else emptyList()
                    LaunchedEffect(profileId, detail.show.id, showHistoryTick) {
                        showCompletedKeys = if (profileId > 0L) {
                            withContext(Dispatchers.IO) {
                                repo.historyForTitle(profileId, detail.show.id).filter { it.completed }.mapTo(HashSet()) { it.resumeKey }
                            }
                        } else emptySet()
                    }
                    ShowDetailScreen(
                        state = detail, connected = connected, portalUrl = portalUrl, resume = resumeStore, memory = memory,
                        onShowVersions = if (showVersions.size > 1) ({ pickerOpen = true }) else null, versionCount = showVersions.size,
                        favorite = favorites.isVod(detail.show), onToggleFavorite = { favorites.toggleVod(detail.show) },
                        completedKeys = showCompletedKeys,
                        onToggleEpisodeWatched = { ep, watched ->
                            val season = detail.seasons.getOrNull(detail.selectedSeason)
                            if (season != null && profileId > 0L) {
                                shellScope.launch {
                                    withContext(Dispatchers.IO) { repo.markEpisodeWatched(profileId, detail.show, season, ep, watched) }
                                    upNextResolver.invalidateShow(profileId, detail.show.id)
                                    showHistoryTick++
                                }
                            }
                        },
                        onToggleSeasonWatched = { season, episodes, watched ->
                            if (profileId > 0L) {
                                shellScope.launch {
                                    withContext(Dispatchers.IO) { repo.markSeasonWatched(profileId, detail.show, season, episodes, watched) }
                                    upNextResolver.invalidateShow(profileId, detail.show.id)
                                    showHistoryTick++
                                }
                            }
                        },
                        onResumeNext = { target, returnFocusId ->
                            detail.playTarget = target
                            openVodPlayer(mapOf("play" to "episode"), returnFocusId = returnFocusId)
                        },
                        onPlay = { target, returnFocusId ->
                            detail.playTarget = target
                            openVodPlayer(mapOf("play" to "episode"), returnFocusId = returnFocusId)
                        },
                        modifier = Modifier.enterAt(memory, setOf(FocusDirection.Down)) { SHOW_PLAY_ID },
                    )
                }
            } else if (stack.current.route == Route.FAVORITES) {
                FavoritesScreen(
                    favorites = favorites, portalUrl = portalUrl, memory = memory,
                    healthRegistry = healthRegistry,
                    onOpenChannel = { i ->
                        liveFallbackCandidates = emptyList()
                        favPlayer = PagedChannels.fixed(favorites.channels().map(FavoriteItems::toChannel))
                        openLivePlayer(mapOf("item" to "$i", "src" to "fav", "from" to "tab"))
                    },
                    onOpenChannelGroup = { group, groups, i ->
                        liveFallbackCandidates = group.feeds
                        favPlayer = PagedChannels.fixed(groups.map { it.best })
                        openLivePlayer(mapOf("item" to "$i", "src" to "fav", "from" to "tab"))
                    },
                    onOpenTitle = { f ->
                        val item = FavoriteItems.toVod(f)
                        detailVersions = emptyList()
                        if (f.kind == Kinds.SHOW) {
                            if (showDetail?.show?.id != item.id) showDetail = ShowDetailState(item, vodCatalog)
                            stack = stack.navigate(Route.SHOW_DETAIL, emptyMap(), currentFocusId = memory.focusedId)
                        } else {
                            favItem = item
                            stack = stack.navigate(Route.MOVIE_DETAIL, mapOf("src" to "fav"), currentFocusId = memory.focusedId)
                        }
                    },
                    onRemove = { f -> favorites.toggle(f.kind, f.refId, f.name, f.posterUri, f) },
                    onRemoveChannelGroup = { feeds -> favorites.removeChannelGroup(feeds) },
                )
            } else if (stack.current.route == Route.SETTINGS) {
                AppShellSettingsRoute(
                    memory = memory,
                    sessionStatus = session.status,
                    indexStatus = indexer.status,
                    defaultFilters = searchState.defaultFilters?.summary(),
                    autoPlayNext = autoPlayNext,
                    version = appVersion,
                    updateStatus = updateStatus,
                    onCheckUpdates = {
                        updateStatus = UpdateStatus.Checking
                        updateInstallMessage = null
                        shellScope.launch { updateStatus = withContext(Dispatchers.IO) { effectiveUpdateChecker.check(force = true) } }
                    },
                    onChangePortal = { stack = NavStack.start(Route.SETUP) },
                    onBuildIndex = { indexer.enable(); indexTick++ },
                    onPauseIndex = { indexer.pause(); tileScopeForSearch.launch(Dispatchers.IO) { delay(300); indexer.refreshStatus() } },
                    onClearIndex = { tileScopeForSearch.launch(Dispatchers.IO) { indexer.clear() } },
                    onClearDefaultFilters = { searchPrefs.edit().remove("default_filters").apply(); searchState.defaultFilters = null },
                    onClearRecentSearches = { tileScopeForSearch.launch(Dispatchers.IO) { repo.clearRecentSearches(profileId) } },
                    onClearHistory = { tileScopeForSearch.launch(Dispatchers.IO) { repo.clearHistory(profileId); upNextResolver.clearCache(); showHistoryTick++; loadTiles() } },
                    onClearFavorites = { tileScopeForSearch.launch(Dispatchers.IO) { repo.clearFavorites(profileId); favorites.reload() } },
                    onToggleAutoPlay = { autoPlayNext = !autoPlayNext; searchPrefs.edit().putBoolean("autoplay_next", autoPlayNext).apply() },
                    contentPolicy = contentPolicy,
                    onSetMinRating = { v -> contentPolicy = contentPolicy.copy(minRating = v).also { policyStore.save(profileId, it) } },
                    orderByStats = orderByStats,
                    statsSummary = statsSummary,
                    onToggleOrderByStats = { orderByStats = !orderByStats; policyStore.setFlag(profileId, "order_by_stats", orderByStats) },
                    onResetStats = { tileScopeForSearch.launch(Dispatchers.IO) { repo.clearStats(profileId); statsTick++ } },
                    applyDefaultsEverywhere = applyDefaultsEverywhere,
                    defaultsSummary = searchState.defaultFilters?.summary()?.ifEmpty { null } ?: "None saved (set them in Search, Save as default)",
                    onToggleApplyDefaults = { applyDefaultsEverywhere = !applyDefaultsEverywhere; policyStore.setFlag(profileId, "apply_defaults", applyDefaultsEverywhere) },
                    profileSummary = profile?.let { "${it.name} (${if (it.isKids) "Kids" else "Adult"})" } ?: "No profile",
                    onSwitchProfile = { profileOverlay = ProfileOverlay.Pick(required = false, returnFocusId = memory.focusedId) },
                    onManageProfiles = { val returnId = memory.focusedId; withPin("Enter the PIN to manage profiles") { profileOverlay = ProfileOverlay.Manage(returnFocusId = returnId) } },
                    tagStatus = tagger.status,
                    onSetTagKey = { tagKeyDialog = true },
                    onToggleTagging = { tagPrefs.edit().putBoolean("tagging_on", !tagPrefs.getBoolean("tagging_on", false)).apply(); tagTick++ },
                    onClearTags = { shellScope.launch(Dispatchers.IO) { tagPrefs.edit().putBoolean("tagging_on", false).apply(); tagKeyStore.clear(); effectiveDb.titleTags().clear(); tagKey = null; tagTick++ } },
                    imdbCounts = imdbCounts,
                    imdbBusy = imdbBusy,
                    imdbMessage = imdbMessage,
                    onDownloadImdb = {
                        imdbBusy = true; imdbMessage = null
                        shellScope.launch(Dispatchers.IO) {
                            val result = ImdbRatingsLoader(effectiveDb.titleTags()).load()
                            imdbMessage = when (result) { is ImdbResult.Done -> null; is ImdbResult.Failed -> result.message }
                            imdbBusy = false
                        }
                    },
                    onClearImdb = { shellScope.launch(Dispatchers.IO) { effectiveDb.titleTags().forgetImdbScores(); tagTick++ } },
                    onToggleHideUnrated = { contentPolicy = contentPolicy.copy(hideUnrated = !contentPolicy.hideUnrated).also { policyStore.save(profileId, it) } },
                    hiddenCategories = hiddenCategories,
                    onUnhideCategory = { cat ->
                        shellScope.launch {
                            withContext(Dispatchers.IO) { repo.unhideCategory(profileId, cat.kind, cat.categoryId) }
                            hiddenCategories = withContext(Dispatchers.IO) { repo.hiddenCategories(profileId) }
                        }
                    },
                    onExportBackup = { backupDialogMode = BackupDialogMode.EXPORT },
                    onRestoreBackup = { backupDialogMode = BackupDialogMode.RESTORE },
                    onInstallUpdate = if ((updateStatus as? UpdateStatus.Available)?.apkUrl != null) ({
                        val avail = updateStatus as? UpdateStatus.Available
                        if (avail?.apkUrl != null && !updateDownloading) {
                            updateDownloading = true
                            updateDownloadProgress = "Starting download…"
                            updateInstallMessage = null
                            shellScope.launch {
                                val destDir = java.io.File(appContext.cacheDir, "updates")
                                var lastPct = -1L
                                val dl = withContext(Dispatchers.IO) {
                                    effectiveUpdateChecker.downloadApk(avail.toUpdateInfo(), destDir) { read, total ->
                                        val pct = if (total > 0L) (read * 100L / total).coerceIn(0L, 100L) else -1L
                                        if (pct != lastPct && (pct < 0 || pct % 10L == 0L || pct == 100L)) {
                                            lastPct = pct
                                            val msg = if (pct >= 0L) "Downloading update ($pct%)…" else "Downloading update…"
                                            shellScope.launch(Dispatchers.Main) { updateDownloadProgress = msg }
                                        }
                                    }
                                }
                                updateDownloading = false
                                updateDownloadProgress = null
                                when (dl) {
                                    is DownloadResult.Failed -> updateInstallMessage = dl.message
                                    is DownloadResult.Ready -> {
                                        updateInstallMessage = when (val res = onInstallApk(appContext, dl.file)) {
                                            is InstallLaunchResult.LaunchedInstaller -> "Opening package installer…"
                                            is InstallLaunchResult.RequestedUnknownSources ->
                                                "Allow installing apps from Cindercast, then press Install update again."
                                            is InstallLaunchResult.Failed -> res.message
                                        }
                                    }
                                }
                            }
                        }
                    }) else null,
                    updateDownloading = updateDownloading,
                    updateDownloadProgress = updateDownloadProgress,
                    updateInstallMessage = updateInstallMessage,
                )
            } else if (stack.current.route == Route.SPORTS) {
                // The groups the viewer may see (the same set the TV Guide offers), and the movie and show categories.
                LaunchedEffect(connected) {
                    if (!connected) return@LaunchedEffect
                    withContext(Dispatchers.IO) {
                        if (!liveState.genresLoaded) liveState.loadGenres()
                        if (!moviesState.categoriesLoaded) moviesState.loadCategories()
                        if (!showsState.categoriesLoaded) showsState.loadCategories()
                    }
                }
                val entries = remember(visibleGenres, moviesState.categories, showsState.categories) { sportsEntries(visibleGenres, moviesState.categories, showsState.categories) }
                SportsScreen(
                    state = sportsState, entries = entries, allGenres = visibleGenres,
                    loading = !liveState.genresLoaded || !moviesState.categoriesLoaded || !showsState.categoriesLoaded,
                    loader = guideLoader, playback = livePlayback, connected = connected, memory = memory,
                    reminderIds = reminderIds,
                    onToggleReminder = ::toggleReminder,
                    hiddenCategoryIds = hiddenLiveIds + allHiddenVodIds,
                    onOpenChannel = { list, i ->
                        liveFallbackCandidates = emptyList()
                        favPlayer = PagedChannels.fixed(list)
                        openLivePlayer(mapOf("item" to "$i", "src" to "fav", "from" to "sports"))
                    },
                    onOpenOnDemand = { e ->
                        val browse = if (e.kind == VodKind.SHOWS) showsState else moviesState
                        val index = browse.categories.indexOfFirst { it.id == e.category.id }
                        if (index >= 0) {
                            browse.select(index)
                            browse.categoryListState.requestScrollToItem(maxOf(index - 3, 0))
                            stack = stack.navigate(if (e.kind == VodKind.SHOWS) Route.SHOWS else Route.MOVIES, emptyMap(), currentFocusId = memory.focusedId)
                        }
                    },
                )
            } else if (stack.current.route == Route.TV_GUIDE) {
                GuideScreen(
                    state = guideState, favoriteCount = favorites.channels().size, genres = liveState.allGenres.filter { g -> liveState.genres.any { it.id == g.id } && (defaultScope?.groupAllowed(g) ?: true) }, loader = guideLoader,
                    connected = connected, memory = memory,
                    favoriteChannels = { favorites.channels().map(FavoriteItems::toChannel) },
                    onChooseGroup = { id, title ->
                        guideState.select(id, title,
                            if (id == FAVORITES_GROUP) PagedChannels.fixed(favorites.channels().map(FavoriteItems::toChannel))
                            else PagedChannels { page -> liveCatalog.channels(id, page) })
                    },
                    onOpenChannel = { list, i ->
                        liveFallbackCandidates = emptyList()
                        favPlayer = PagedChannels.fixed(list)
                        openLivePlayer(mapOf("item" to "$i", "src" to "fav", "from" to "guide"))
                    },
                    onOpenCatchUp = { ch, prog ->
                        val target = CatchUpPlayback.playTarget(ch, prog)
                        if (target != null) {
                            catchUpTarget = target
                            openVodPlayer(mapOf("play" to "catchup"))
                        } else {
                            shellNotice = "Catch-up playback is not available for this programme."
                        }
                    },
                    reminderIds = reminderIds,
                    onToggleReminder = ::toggleReminder,
                    hiddenCategoryIds = hiddenLiveIds,
                    miniPlayerActive = miniPlayer.isActive,
                    onFocusMiniPlayer = { memory.tryFocus(MINI_PLAYER_EXPAND_ID) },
                )
            } else if (stack.current.route == Route.SEARCH) {
                SearchScreen(
                    state = searchState, portalUrl = portalUrl, memory = memory, connected = connected,
                    isFavoriteVod = favorites::isVod, isFavoriteChannel = favorites::isChannel,
                    isKids = isKids,
                    onOpenChannel = { feeds ->
                        liveFallbackCandidates = feeds
                        favPlayer = PagedChannels.fixed(feeds)
                        openLivePlayer(mapOf("item" to "0", "src" to "fav", "from" to "search"))
                    },
                    onOpenMovie = { group ->
                        recordSearch(searchState.query)
                        favItem = group.best; detailVersions = group.versions
                        stack = stack.navigate(Route.MOVIE_DETAIL, mapOf("src" to "fav"), currentFocusId = memory.focusedId)
                    },
                    onOpenShow = { group ->
                        recordSearch(searchState.query)
                        detailVersions = group.versions
                        if (showDetail?.show?.id != group.best.id) showDetail = ShowDetailState(group.best, vodCatalog)
                        stack = stack.navigate(Route.SHOW_DETAIL, emptyMap(), currentFocusId = memory.focusedId)
                    },
                    onPickSuggestion = { sug -> searchState.query = sug.text; searchState.submitTick++ },
                    onEnableIndex = { indexer.enable(); indexTick++ },
                    onFiltersChange = { searchState.filters = it },
                    onBrowseFilters = { f ->
                        // The filters become a saved search (named from them), which opens in the Saved tab; edit or delete it there.
                        val made = io.github.ravindren_sm.openstream.data.SavedSearch.fromFilters(savedStore.newId(), f)
                        savedList = savedStore.save(profileId, made); savedSelectedId = made.id
                        stack = stack.enterTab(Route.SAVED).let { st -> memory.focusedId?.let(st::withPreviousFocus) ?: st }
                    },
                    onSaveDefaultFilters = {
                        searchPrefs.edit().putString("default_filters", searchState.filters.encode()).apply()
                        searchState.defaultFilters = searchState.filters
                    },
                    onPauseIndex = { indexer.pause(); tileScopeForSearch.launch(Dispatchers.IO) { delay(300); indexer.refreshStatus() } },
                )
            } else if (stack.current.route == Route.SAVED) {
                io.github.ravindren_sm.openstream.ui.screens.SavedSearchesScreen(
                    searches = savedList, selectedId = savedSelectedId, results = savedResults, loading = savedLoading,
                    indexReady = indexer.status.titles > 0, portalUrl = portalUrl, memory = memory, isFavorite = favorites::isVod,
                    onSelect = { savedSelectedId = it.id },
                    onOpen = { item ->
                        // A row from the device copy has no description or cast: fetch the full entry, then open it like the browse screens do.
                        tileScopeForSearch.launch {
                            val full = withContext(Dispatchers.IO) { tagEnricher.enrich(listOf(hydrator.hydrate(item, item.categoryId ?: ""))).first() }
                            favItem = full; detailVersions = emptyList()
                            if (full.isSeries) {
                                if (showDetail?.show?.id != full.id) showDetail = ShowDetailState(full, vodCatalog)
                                stack = stack.navigate(Route.SHOW_DETAIL, emptyMap(), currentFocusId = memory.focusedId)
                            } else stack = stack.navigate(Route.MOVIE_DETAIL, mapOf("src" to "fav"), currentFocusId = memory.focusedId)
                        }
                    },
                    onSave = { s -> savedList = savedStore.save(profileId, s); savedSelectedId = s.id },
                    onDelete = { s -> savedList = savedStore.delete(profileId, s.id); if (savedSelectedId == s.id) savedSelectedId = null },
                    newId = savedStore::newId,
                )
            } else if (stack.current.route == Route.LIVE_TV) {
                AppShellLiveTvRoute(
                    liveState = liveState,
                    connected = connected,
                    memory = memory,
                    favorites = favorites,
                    pinnedGenreId = pins.firstOrNull { it.kind == PinKinds.LIVE }?.categoryId,
                    onTogglePinGenre = { g -> togglePin(PinKinds.LIVE, g.id, g.title) },
                    guideLoader = guideLoader,
                    playback = if (miniPlayer.isActive) null else livePlayback,
                    portalUrl = portalUrl,
                    healthRegistry = healthRegistry,
                    onOpenChannel = { index, _ ->
                        liveFallbackCandidates = emptyList()
                        openLivePlayer(mapOf("item" to "$index"))
                    },
                    onOpenChannelGroup = { group, groups, index ->
                        liveFallbackCandidates = group.feeds
                        favPlayer = PagedChannels.fixed(groups.map { it.best })
                        openLivePlayer(mapOf("item" to "$index", "src" to "fav", "from" to "live"))
                    },
                    onOpenMultiView = if (isKids) null else ({ ch -> openMultiView(ch, liveState.channels.items) }),
                    hiddenLiveIds = hiddenLiveIds,
                    profileId = profileId,
                    repo = repo,
                    scope = shellScope,
                    customGroups = customGroups,
                    customGroupMembers = customGroupMembers,
                    pinnedCustomGroupIds = pinnedCustomGroupIds,
                    onTogglePinCustomGroup = { group -> togglePin(PIN_KIND_CUSTOM_GROUP, group.id.toString(), group.name) },
                    onHiddenUpdated = { hiddenCategories = it },
                    onCustomGroupsUpdated = { groups, members -> customGroups = groups; customGroupMembers = members },
                    onReloadPins = { loadPins() },
                    miniPlayerActive = miniPlayer.isActive,
                    onFocusMiniPlayer = { memory.tryFocus(MINI_PLAYER_EXPAND_ID) },
                )
            } else {
                UnavailableScreen(message = "This screen is not available.")
            }

            if (stack.current.route in setOf(Route.LIVE_TV, Route.TV_GUIDE) && miniPlayer.isActive) {
                CornerMiniPlayer(
                    controller = miniPlayer,
                    memory = memory,
                    onExpand = {
                        val ch = miniPlayer.activeChannel
                        val list = miniPlayer.sourceChannels.ifEmpty { listOfNotNull(ch) }
                        val idx = miniPlayer.sourceIndex.takeIf { it in list.indices } ?: 0
                        if (list.isNotEmpty()) {
                            liveFallbackCandidates = emptyList()
                            favPlayer = PagedChannels.fixed(list)
                            val from = if (stack.current.route == Route.TV_GUIDE) "guide" else "live"
                            openLivePlayer(
                                mapOf("item" to "$idx", "src" to "fav", "from" to from),
                            )
                        }
                    },
                    onClose = {
                        miniPlayer.stop()
                        val fallbackId = if (stack.current.route == Route.TV_GUIDE) GUIDE_GROUP_ID else channelFocusId(0)
                        memory.tryFocusFirst(fallbackId, LIVE_SORT_ID)
                    },
                    onExitFocus = {
                        val primary = if (stack.current.route == Route.TV_GUIDE) GUIDE_MINI_PLAYER_ID else LIVE_MINI_PLAYER_ID
                        val secondary = if (stack.current.route == Route.TV_GUIDE) GUIDE_GROUP_ID else channelFocusId(0)
                        memory.tryFocusFirst(primary, secondary)
                    },
                    modifier = Modifier
                        .align(if (stack.current.route == Route.LIVE_TV) Alignment.BottomEnd else Alignment.TopEnd)
                        .padding(horizontal = Spacing.SafeHorizontal, vertical = Spacing.S2),
                )
            }
            }
            // Connection state sits in its own strip below the screen content so it never overlaps the bottom row (e.g. Live TV groups).
            if (stack.current.route !in setOf(Route.SETUP, Route.LIVE_PLAYER, Route.VOD_PLAYER, Route.MULTI_VIEW)) {
                androidx.compose.foundation.layout.Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.SpaceBetween,
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    SessionStatusLine(session.status)
                    (updateStatus as? UpdateStatus.Available)?.let { avail ->
                        androidx.tv.material3.Text(
                            "Update available: ${avail.version} on GitHub Releases",
                            style = Tokens.Body,
                            color = Tokens.AccentPrimary,
                            modifier = Modifier.padding(end = Spacing.SafeHorizontal),
                        )
                    }
                }
            }
        }
    }
    if (pickerOpen) {
        val onShow = stack.current.route == Route.SHOW_DETAIL
        VersionPicker(
            versions = detailVersions, current = if (onShow) showDetail?.show else favItem, memory = memory,
            returnFocusId = if (onShow) SHOW_VERSIONS_ID else DETAIL_VERSIONS_ID,
            onPick = { v ->
                pickerOpen = false
                if (onShow) showDetail = ShowDetailState(v, vodCatalog) else favItem = v
            },
            onDismiss = { pickerOpen = false },
        )
    }
        if (tagKeyDialog) {
            TextEntryDialog(
                title = "Online tag service key", label = "Key", memory = memory,
                note = "Paste your free key from themoviedb.org (Settings, API). The app then sends only title names and years to that site, one title at a time, and keeps what comes back on this device. The key is stored sealed and never shown again.",
                companionMode = CompanionMode.TMDB,
                companionPort = companionPort,
                onCompanionServerChange = onCompanionServerChange,
                onCompanionSubmitted = { k -> tagKeyDialog = false; shellScope.launch(Dispatchers.IO) { tagKeyStore.save(k); tagKey = k; tagTick++ } },
                onSave = { k -> tagKeyDialog = false; shellScope.launch(Dispatchers.IO) { tagKeyStore.save(k); tagKey = k; tagTick++ } },
                onCancel = { tagKeyDialog = false },
            )
        }
        backupDialogMode?.let { mode ->
            AppShellBackupOverlay(
                mode = mode,
                memory = memory,
                storage = effectiveBackupStorage,
                repo = repo,
                store = store,
                tagKeyStore = tagKeyStore,
                policyStore = policyStore,
                savedStore = savedStore,
                trackPrefs = trackPrefs,
                searchPrefs = searchPrefs,
                liveGroupPrefs = liveGroupPrefs,
                autoPlayNext = autoPlayNext,
                profileId = profileId,
                onApplied = { restored ->
                    profiles = restored.profiles
                    profileId = restored.targetProfile.id
                    if (restored.targetProfile.isKids) {
                        miniPlayer.stop()
                        if (searchState.filters.scope == SearchScope.LIVE) {
                            searchState.filters = searchState.filters.copy(scope = SearchScope.ALL)
                        }
                    }
                    profilePrefs.edit().putLong("last_profile", restored.targetProfile.id).apply()
                    contentPolicy = policyStore.load(restored.targetProfile.id)
                    orderByStats = policyStore.flag(restored.targetProfile.id, "order_by_stats", true)
                    applyDefaultsEverywhere = policyStore.flag(restored.targetProfile.id, "apply_defaults", false)
                    autoPlayNext = searchPrefs.getBoolean("autoplay_next", true)
                    searchState.defaultFilters = searchPrefs.getString("default_filters", null)?.let(SearchFilters::decode)?.takeIf { it.isActive }
                    savedList = savedStore.list(restored.targetProfile.id)
                    pins = restored.pins
                    reminders = restored.extras.reminders
                    hiddenCategories = restored.extras.hidden
                    customGroups = restored.extras.customGroups
                    customGroupMembers = restored.extras.customMembers
                    kidsAllowed = restored.kidsAllowed
                    pinIsSet = restored.pinIsSet
                    upNextResolver.clearCache()
                    restored.portalSettings?.let { ps ->
                        session.configure(ps)
                        portalUrl = ps.portalUrl
                        portalEpoch++
                    }
                    restored.tmdbKey?.let { k ->
                        tagKey = k
                        tagTick++
                    }
                    statsTick++
                    withContext(Dispatchers.IO) { favorites.reload() }
                    loadTiles()
                },
                onClose = { backupDialogMode = null },
            )
        }
        when (val overlay = profileOverlay) {
            ProfileOverlay.Closed -> Unit
            is ProfileOverlay.Pick, is ProfileOverlay.Manage -> {
                val required = overlay is ProfileOverlay.Pick && overlay.required
                ProfilesScreen(
                    model = ProfilesModel(
                        profiles = profiles, currentId = profileId, pinIsSet = pinIsSet,
                        onClose = if (required) null else ({ profileOverlay = ProfileOverlay.Closed }),
                        onChoose = ::chooseProfile, onSave = ::saveProfile, onDelete = ::deleteProfile,
                        onChangePin = { if (pinIsSet) withPin("Enter the current PIN") { choosePin("Choose a new PIN") {} } else choosePin("Choose a household PIN") {} },
                        onRemovePin = { withPin("Enter the PIN to remove it") { shellScope.launch(Dispatchers.IO) { repo.pins.clear(); pinIsSet = false } } },
                        guardManage = { proceed -> withPin("Enter the PIN to manage profiles", proceed) },
                        kidsChoices = kidsChoices, kidsAllowed = kidsPickAllowed,
                        onOpenKidsCategories = { p ->
                            tileScopeForSearch.launch(Dispatchers.IO) {
                                val cats = listOf(VodKind.MOVIES, VodKind.SHOWS).flatMap { k -> (vodCatalog.categories(k) as? CatalogResult.Ok)?.value.orEmpty() }
                                kidsChoices = cats.filter { !CategoryRules.isAdult(it.title) }.distinctBy { it.id }.map { io.github.ravindren_sm.openstream.ui.components.Choice(it.id, PortalText.decodeEntities(it.title)) }
                                kidsPickAllowed = repo.kidsAllowed(p.id)
                            }
                        },
                        onToggleKidsCategory = { p, id ->
                            tileScopeForSearch.launch(Dispatchers.IO) {
                                if (id in kidsPickAllowed) repo.disallowKidsCategory(p.id, id)
                                else repo.allowKidsCategory(p.id, id, kidsChoices.firstOrNull { it.id == id }?.label ?: id)
                                kidsPickAllowed = repo.kidsAllowed(p.id)
                                if (p.id == profileId) kidsAllowed = kidsPickAllowed
                            }
                        },
                    ),
                    memory = memory, startInManage = overlay is ProfileOverlay.Manage,
                )
            }
        }
        pinPrompt?.let { prompt ->
            PinDialog(
                title = prompt.title, memory = memory, confirmTwice = prompt.choosing,
                onSubmit = { pin -> if (prompt.choosing) { withContext(Dispatchers.IO) { repo.pins.set(pin) }; null } else verifyPin(pin) },
                onDone = { pinPrompt = null; prompt.onAuthorized() }, onCancel = { pinPrompt = null },
            )
        }
        if (!isKids && dueReminder != null && backupDialogMode == null && !tagKeyDialog && pinPrompt == null && profileOverlay is ProfileOverlay.Closed) {
            ReminderToastOverlay(
                reminder = dueReminder,
                memory = memory,
                onSwitch = { r ->
                    dueReminder = null
                    shellScope.launch {
                        withContext(Dispatchers.IO) { repo.markReminderTriggered(profileId, r.reminderId) }
                        reminders = withContext(Dispatchers.IO) { repo.activeReminders(profileId) }
                    }
                    val ch = SportsReminderLogic.toLiveChannel(r)
                    liveFallbackCandidates = emptyList()
                    favPlayer = PagedChannels.fixed(listOf(ch))
                    openLivePlayer(mapOf("item" to "0", "src" to "fav", "from" to "sports"))
                },
                onDismiss = { r ->
                    dueReminder = null
                    shellScope.launch {
                        withContext(Dispatchers.IO) { repo.markReminderDismissed(profileId, r.reminderId) }
                        reminders = withContext(Dispatchers.IO) { repo.activeReminders(profileId) }
                    }
                },
            )
        }
        AppShellNoticeToast(
            message = shellNotice,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(horizontal = Spacing.SafeHorizontal, vertical = Spacing.SafeVertical),
        )
    }

    LaunchedEffect(stack.current.route == Route.VOD_PLAYER) {
        if (stack.current.route != Route.VOD_PLAYER) {
            playOverride = null
            catchUpTarget = null
        }
    }
    // Memory is tight on this stick (about 1.7 GB for everything): when a player opens, let go of the poster pictures kept for browsing.
    val inPlayer = stack.current.route == Route.LIVE_PLAYER || stack.current.route == Route.VOD_PLAYER || stack.current.route == Route.MULTI_VIEW
    // The screen a player was opened from keeps its loaded titles (Back returns to the same place); the other tab's pages are dropped.
    val routeBeforePlayer = remember { arrayOf<Route?>(null) }
    if (!inPlayer) routeBeforePlayer[0] = stack.current.route
    LaunchedEffect(inPlayer) {
        if (inPlayer) {
            PosterLoader.clearCache()
            // Keep the list of any tab the viewer will come back to: the one a player was opened from, and the tab under a movie or
            // show page (Movies > title > Play still needs the Movies list: the player reads the title from it). Only the other is dropped.
            val below = stack.frames.map { it.route }.toSet() + listOfNotNull(routeBeforePlayer[0])
            if (Route.MOVIES !in below) moviesState.release()
            if (Route.SHOWS !in below) showsState.release()
            System.gc()
        } else { delay(800); statsTick++; showHistoryTick++ }
    }

    // Read the history whenever Home is (re)entered; a short wait lets the player's last save land first.
    val onHome = stack.current.route == Route.HOME
    LaunchedEffect(onHome, profileId) {
        if (!onHome) { tilesFresh = false; return@LaunchedEffect }
        if (profileId <= 0L) return@LaunchedEffect
        delay(300)
        loadTiles()
        tilesFresh = true
    }

    // Cross-season "Up Next" runs asynchronously after initial Home render so homeReady focus is never delayed by portal calls.
    LaunchedEffect(onHome, tilesFresh, connected, profileId, lastFinishedForUpNext) {
        if (!onHome || !tilesFresh || !connected || profileId <= 0L) return@LaunchedEffect
        val currentContinue = continueTiles ?: return@LaunchedEffect
        val finished = lastFinishedForUpNext
        if (finished.isEmpty()) return@LaunchedEffect
        val synthesized = withContext(Dispatchers.IO) {
            upNextResolver.resolveAll(profileId, finished, currentContinue)
        }
        if (synthesized.isNotEmpty() && onHome) {
            val latestContinue = continueTiles.orEmpty()
            val existingTitleKeys = latestContinue.mapTo(HashSet()) { it.titleKey }
            val fresh = synthesized.filter { it.titleKey !in existingTitleKeys }
            if (fresh.isNotEmpty()) {
                val merged = (latestContinue + fresh).take(ContinueItems.MAX_TILES)
                continueTiles = merged
                recentTiles = ContinueItems.from(finished, exclude = merged.mapTo(HashSet()) { it.titleKey })
            }
        }
    }

    // Pinned rows: placeholders at once, then one portal request per row (cached), only while Home is showing and connected.
    LaunchedEffect(onHome, connected, pins, effectivePolicy, defaultScope?.summary(), hiddenLiveIds, hiddenMovieIds, hiddenShowIds) {
        if (!onHome || !connected) return@LaunchedEffect
        val visiblePins = pins.filterNot { p ->
            when (p.kind) {
                PinKinds.LIVE -> p.categoryId in hiddenLiveIds
                PinKinds.MOVIES -> p.categoryId in hiddenMovieIds
                PinKinds.SHOWS -> p.categoryId in hiddenShowIds
                else -> false
            }
        }
        val wanted = HomeRowPlan.titlePins(visiblePins) + if (isKids) emptyList() else listOfNotNull(HomeRowPlan.livePin(visiblePins))
        pinnedRows = wanted.map { PinnedRow(it, null, null, false) }
        wanted.forEachIndexed { i, pin ->
            val row = withContext(Dispatchers.IO) {
                if (pin.kind == PinKinds.LIVE) homeFeed.channelsOf(pin.categoryId)?.let { PinnedRow(pin, null, it, false) }
                else homeFeed.titlesOf(pin.categoryId, keep = { effectivePolicy.passes(it) && (defaultScope?.titlePasses(it) ?: true) })?.let { PinnedRow(pin, it, null, false) }
            } ?: PinnedRow(pin, null, null, true)
            pinnedRows = pinnedRows.toMutableList().also { if (i < it.size) it[i] = row }
        }
    }

    // After each stack change, once the new screen is on screen, put focus where it belongs. On Home that waits for
    // the history, so the first Continue watching tile (not a door) gets it.
    val homeReady = !onHome || tilesFresh
    LaunchedEffect(stack, homeReady) {
        if (!homeReady) return@LaunchedEffect
        androidx.compose.runtime.withFrameNanos { }   // let the new screen compose and attach
        // Movies, Shows and Live TV open on the category or group being shown (Sports can open them on any category).
        fun browseTarget() = when (stack.current.route) {
            Route.MOVIES -> categoryFocusId(moviesState.selected); Route.SHOWS -> categoryFocusId(showsState.selected)
            Route.LIVE_TV -> genreFocusId(liveState.selected); else -> null
        }
        val browseFocus = browseTarget()
        // A tab opened from a Home door starts inside its page, but the page's first item may still be loading (the channel
        // groups, the categories; right after launch the portal may still be connecting): wait for it, up to 8 s, instead of
        // settling on the tab bar. The target is read again each time, since the chosen group is known only once they load.
        if (stack.restoreFocusId == null && stack.current.route.isTab && stack.current.route != Route.HOME) {
            var tries = 0
            while (tries++ < 40) {
                val target = browseTarget() ?: initialFocusId(stack.current.route)
                if (memory.tryFocus(target)) return@LaunchedEffect
                delay(200)
            }
        }
        memory.tryFocusFirst(stack.restoreFocusId, browseFocus,
            if (stack.current.route == Route.SAVED && savedList.isNotEmpty()) io.github.ravindren_sm.openstream.ui.screens.savedRailFocusId(savedList.indexOfFirst { it.id == savedSelectedId }.coerceAtLeast(0)) else null,
            initialFocusId(stack.current.route), if (onHome) recentFocusId(0) else null, if (onHome) homeFavChannelFocusId(0) else null, if (onHome) doorFocusId(0) else null,
            *(if (stack.current.route == Route.FAVORITES) FAVORITES_INITIAL_IDS else emptyArray()), if (stack.current.route == Route.TV_GUIDE) GUIDE_GROUP_ID else null, if (stack.current.route == Route.SAVED) io.github.ravindren_sm.openstream.ui.screens.SAVED_NEW_ID else null, topTab?.let(::tabFocusId))
    }
}

private suspend fun handleHomeTileAction(
    tile: ContinueTile,
    action: TileAction,
    profileId: Long,
    repo: ProfileRepository,
    resumeStore: ProfileResumeStore,
    upNextResolver: UpNextResolver,
    reloadTiles: suspend () -> Unit,
) {
    withContext(Dispatchers.IO) {
        when (action) {
            TileAction.REMOVE -> {
                repo.forget(profileId, tile.resumeKey)
                resumeStore.clear(tile.resumeKey)
            }
            TileAction.TOGGLE_WATCHED -> {
                if (tile.isUpNext) {
                    val parsed = NextEpisodeLogic.parseKey(tile.resumeKey)
                    if (parsed != null) {
                        val (showId, seasonId, epId) = parsed
                        val parts = tile.subtitle.orEmpty().split(" · ", limit = 2)
                        val seasonName = if (parts.size == 2) parts[0] else ""
                        val epName = if (parts.size == 2) parts[1] else tile.subtitle.orEmpty()
                        val showItem = VodItem(id = showId, name = tile.title, isSeries = true, isSeason = false, isEpisode = false, cmd = null, episodeNumbers = emptyList(), posterUri = tile.posterUri)
                        val seasonItem = VodItem(id = seasonId, name = seasonName, isSeries = false, isSeason = true, isEpisode = false, cmd = null, episodeNumbers = emptyList())
                        val epItem = VodItem(id = epId, name = epName, isSeries = false, isSeason = false, isEpisode = true, cmd = tile.playCmd, episodeNumbers = emptyList(), posterUri = tile.posterUri)
                        repo.markEpisodeWatched(profileId, showItem, seasonItem, epItem, !tile.completed)
                    } else {
                        repo.recordProgress(
                            profileId = profileId,
                            resumeKey = tile.resumeKey,
                            kind = tile.kind,
                            titleId = tile.titleId,
                            title = tile.title,
                            subtitle = tile.subtitle,
                            posterUri = tile.posterUri,
                            positionMs = 60_000L,
                            durationMs = 60_000L,
                            playCmd = tile.playCmd,
                        )
                    }
                } else {
                    repo.setWatched(profileId, tile.resumeKey, !tile.completed)
                }
                resumeStore.clear(tile.resumeKey)
            }
        }
    }
    upNextResolver.invalidateShow(profileId, tile.titleId)
    reloadTiles()
}

@Composable
private fun AppShellLiveTvRoute(
    liveState: LiveBrowseState,
    connected: Boolean,
    memory: FocusMemory,
    favorites: FavoritesState,
    pinnedGenreId: String?,
    onTogglePinGenre: (io.github.ravindren_sm.openstream.provider.LiveGenre) -> Unit,
    guideLoader: GuideLoader,
    playback: LivePlayback?,
    portalUrl: String,
    healthRegistry: StreamHealthRegistry,
    onOpenChannel: (Int, LiveChannel) -> Unit,
    onOpenChannelGroup: (io.github.ravindren_sm.openstream.data.ChannelGroup, List<io.github.ravindren_sm.openstream.data.ChannelGroup>, Int) -> Unit,
    onOpenMultiView: ((LiveChannel) -> Unit)?,
    hiddenLiveIds: Set<String>,
    profileId: Long,
    repo: ProfileRepository,
    scope: CoroutineScope,
    customGroups: List<CustomChannelGroupEntity>,
    customGroupMembers: List<CustomChannelGroupMemberEntity>,
    pinnedCustomGroupIds: Set<Long>,
    onTogglePinCustomGroup: (CustomChannelGroupEntity) -> Unit,
    onHiddenUpdated: (List<HiddenCategoryEntity>) -> Unit,
    onCustomGroupsUpdated: (List<CustomChannelGroupEntity>, List<CustomChannelGroupMemberEntity>) -> Unit,
    onReloadPins: suspend () -> Unit,
    miniPlayerActive: Boolean,
    onFocusMiniPlayer: () -> Unit,
) {
    LiveTvScreen(
        state = liveState,
        connected = connected,
        memory = memory,
        isFavorite = favorites::isChannel,
        onToggleFavorite = favorites::toggleChannel,
        pinnedGenreId = pinnedGenreId,
        onTogglePinGenre = onTogglePinGenre,
        guide = guideLoader,
        playback = playback,
        portalUrl = portalUrl,
        healthRegistry = healthRegistry,
        onOpenChannel = onOpenChannel,
        onOpenChannelGroup = onOpenChannelGroup,
        onOpenMultiView = onOpenMultiView,
        hiddenCategoryIds = hiddenLiveIds,
        onHideCategory = { g ->
            if (profileId > 0L) {
                scope.launch {
                    withContext(Dispatchers.IO) { repo.hideCategory(profileId, PinKinds.LIVE, g.id, PortalText.decodeEntities(g.title)) }
                    onHiddenUpdated(withContext(Dispatchers.IO) { repo.hiddenCategories(profileId) })
                }
            }
        },
        customGroups = customGroups,
        customGroupMembers = customGroupMembers,
        pinnedCustomGroupIds = pinnedCustomGroupIds,
        onCreateCustomGroup = { name, initialChannel ->
            if (profileId > 0L && name.isNotBlank()) {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        val created = repo.createCustomGroup(profileId, name)
                        if (initialChannel != null) {
                            repo.addChannelToGroup(created.id, initialChannel.id, initialChannel.number, initialChannel.name, initialChannel.cmd, initialChannel.logo)
                        }
                    }
                    onCustomGroupsUpdated(
                        withContext(Dispatchers.IO) { repo.customGroups(profileId) },
                        withContext(Dispatchers.IO) { repo.allCustomGroupMembers(profileId) },
                    )
                }
            }
        },
        onToggleChannelInCustomGroup = { groupId, ch, add ->
            scope.launch {
                withContext(Dispatchers.IO) {
                    if (add) repo.addChannelToGroup(groupId, ch.id, ch.number, ch.name, ch.cmd, ch.logo)
                    else repo.removeChannelFromGroup(groupId, ch.id)
                }
                onCustomGroupsUpdated(
                    customGroups,
                    withContext(Dispatchers.IO) { repo.allCustomGroupMembers(profileId) },
                )
            }
        },
        onTogglePinCustomGroup = onTogglePinCustomGroup,
        onDeleteCustomGroup = { group ->
            scope.launch {
                withContext(Dispatchers.IO) {
                    repo.unpinCategory(profileId, PIN_KIND_CUSTOM_GROUP, group.id.toString())
                    repo.deleteCustomGroup(group.id)
                }
                onCustomGroupsUpdated(
                    withContext(Dispatchers.IO) { repo.customGroups(profileId) },
                    withContext(Dispatchers.IO) { repo.allCustomGroupMembers(profileId) },
                )
                onReloadPins()
            }
        },
        miniPlayerActive = miniPlayerActive,
        onFocusMiniPlayer = onFocusMiniPlayer,
    )
}

@Composable
private fun AppShellNoticeToast(
    message: String?,
    modifier: Modifier = Modifier,
) {
    if (message == null) return
    androidx.compose.foundation.layout.Box(
        modifier = modifier
            .background(Tokens.Surface1.copy(alpha = 0.96f), RoundedCornerShape(Radii.Lg))
            .border(2.dp, Tokens.AccentPrimary, RoundedCornerShape(Radii.Lg))
            .padding(horizontal = Spacing.S3, vertical = Spacing.S2),
    ) {
        androidx.tv.material3.Text(
            text = message,
            style = Tokens.Body,
            color = Tokens.TextPrimary,
        )
    }
}

private data class RestoredBackupState(
    val profiles: List<ProfileInfo>,
    val targetProfile: ProfileInfo,
    val pins: List<io.github.ravindren_sm.openstream.profiles.db.PinnedCategoryEntity>,
    val extras: ProfileExtras,
    val kidsAllowed: Set<String>,
    val pinIsSet: Boolean,
    val portalSettings: PortalSettings?,
    val tmdbKey: String?,
)

@Composable
private fun AppShellBackupOverlay(
    mode: BackupDialogMode,
    memory: FocusMemory,
    storage: BackupStorage,
    repo: ProfileRepository,
    store: SettingsStore,
    tagKeyStore: TmdbKeyStore,
    policyStore: ContentPolicyStore,
    savedStore: io.github.ravindren_sm.openstream.data.SavedSearchStore,
    trackPrefs: TrackPreferencesStore,
    searchPrefs: android.content.SharedPreferences,
    liveGroupPrefs: android.content.SharedPreferences,
    autoPlayNext: Boolean,
    profileId: Long,
    onApplied: suspend (RestoredBackupState) -> Unit,
    onClose: () -> Unit,
) {
    BackupDialog(
        initialMode = mode,
        memory = memory,
        storage = storage,
        onExport = { passphrase, destination, safUri ->
            runCatching {
                val snapshot = repo.exportSnapshot()
                val portalSettings = (store.load() as? SettingsStore.Loaded.Found)?.settings
                val tmdbKey = tagKeyStore.load()
                val policies = snapshot.profiles.associate { it.id to policyStore.load(it.id) }
                val saved = snapshot.profiles.mapNotNull { p ->
                    savedStore.list(p.id).takeIf { it.isNotEmpty() }?.let { p.id to it }
                }.toMap()
                val prefs = buildMap {
                    trackPrefs.exportAll().forEach { (k, pref) ->
                        put("tp:$k", TrackPreferencesStore.encode(pref))
                    }
                    snapshot.profiles.forEach { p ->
                        put("flag:${p.id}:order_by_stats", policyStore.flag(p.id, "order_by_stats", true).toString())
                        put("flag:${p.id}:apply_defaults", policyStore.flag(p.id, "apply_defaults", false).toString())
                    }
                    put("pref:autoplay_next", autoPlayNext.toString())
                    searchPrefs.getString("default_filters", null)?.let { put("pref:default_filters", it) }
                    liveGroupPrefs.getString("live_group", null)?.let { put("pref:live_group", it) }
                }
                val payload = BackupPayload(
                    exportedAtMs = System.currentTimeMillis(),
                    profileSnapshot = snapshot,
                    portalSettings = portalSettings,
                    tmdbKey = tmdbKey,
                    contentPolicies = policies,
                    savedSearches = saved,
                    playerPrefs = prefs,
                    lastProfileId = profileId.takeIf { it > 0L },
                )
                val sealed = BackupCodec.seal(payload, passphrase)
                if (destination == BackupDestination.SYSTEM_PICKER && safUri != null) {
                    storage.saveToUri(safUri, sealed).getOrThrow()
                    "Encrypted backup saved to selected file."
                } else {
                    val entry = storage.save(sealed).getOrThrow()
                    "Saved ${entry.displayName} (${entry.sourceLabel})"
                }
            }
        },
        onRestore = { bytes, passphrase, replaceExisting ->
            runCatching {
                val payload = BackupCodec.open(bytes, passphrase)
                val preExistingProfileIds = if (replaceExisting) repo.profiles().map { it.id } else emptyList()
                val idMap = repo.importSnapshot(payload.profileSnapshot, replaceExisting = replaceExisting)
                payload.contentPolicies.forEach { (oldId, policy) ->
                    val newId = idMap[oldId] ?: return@forEach
                    policyStore.save(newId, policy)
                }
                if (replaceExisting) {
                    (preExistingProfileIds + idMap.values).distinct().forEach { pid ->
                        savedStore.list(pid).forEach { savedStore.delete(pid, it.id) }
                    }
                }
                payload.savedSearches.forEach { (oldId, list) ->
                    val newId = idMap[oldId] ?: return@forEach
                    if (!replaceExisting) {
                        savedStore.list(newId).forEach { savedStore.delete(newId, it.id) }
                    }
                    list.forEach { savedStore.save(newId, it) }
                }
                val restoredTracks = linkedMapOf<String, io.github.ravindren_sm.openstream.data.TrackPreference>()
                payload.playerPrefs.forEach { (k, v) ->
                    when {
                        k.startsWith("tp:") -> {
                            TrackPreferencesStore.decode(v)?.let { restoredTracks[k.removePrefix("tp:")] = it }
                        }
                        k.startsWith("flag:") -> {
                            val rest = k.removePrefix("flag:")
                            val oldId = rest.substringBefore(':').toLongOrNull()
                            val flagName = rest.substringAfter(':', "")
                            val newId = oldId?.let { idMap[it] }
                            if (newId != null && flagName.isNotEmpty()) {
                                policyStore.setFlag(newId, flagName, v.toBoolean())
                            }
                        }
                        k == "pref:autoplay_next" -> searchPrefs.edit().putBoolean("autoplay_next", v.toBoolean()).apply()
                        k == "pref:default_filters" -> searchPrefs.edit().putString("default_filters", v).apply()
                        k == "pref:live_group" -> liveGroupPrefs.edit().putString("live_group", v).apply()
                    }
                }
                if (restoredTracks.isNotEmpty() || replaceExisting) {
                    trackPrefs.importAll(restoredTracks, replaceExisting = replaceExisting)
                }
                payload.portalSettings?.let { store.save(it) }
                payload.tmdbKey?.let { tagKeyStore.save(it) }

                val freshProfiles = repo.ensureDefaultProfile().let { repo.profiles() }
                val restoredLastId = payload.lastProfileId?.let { idMap[it] } ?: idMap.values.firstOrNull()
                val targetProfile = freshProfiles.firstOrNull { it.id == restoredLastId } ?: freshProfiles.first()
                val targetPins = listOf(PinKinds.MOVIES, PinKinds.SHOWS, PinKinds.LIVE, PIN_KIND_CUSTOM_GROUP)
                    .flatMap { repo.pinnedCategories(targetProfile.id, it) }
                val targetExtras = ProfileExtras(
                    reminders = repo.activeReminders(targetProfile.id),
                    hidden = repo.hiddenCategories(targetProfile.id),
                    customGroups = repo.customGroups(targetProfile.id),
                    customMembers = repo.allCustomGroupMembers(targetProfile.id),
                )
                val targetKidsAllowed = if (targetProfile.isKids) repo.kidsAllowed(targetProfile.id) else emptySet()
                val targetPinSet = repo.pins.isSet()
                val restoredState = RestoredBackupState(
                    profiles = freshProfiles,
                    targetProfile = targetProfile,
                    pins = targetPins,
                    extras = targetExtras,
                    kidsAllowed = targetKidsAllowed,
                    pinIsSet = targetPinSet,
                    portalSettings = payload.portalSettings,
                    tmdbKey = payload.tmdbKey,
                )
                withContext(Dispatchers.Main) {
                    onApplied(restoredState)
                }
                "Restored ${freshProfiles.size} profile(s)."
            }
        },
        onClose = onClose,
    )
}

@Composable
private fun AppShellSettingsRoute(
    memory: FocusMemory,
    sessionStatus: SessionStatus,
    indexStatus: io.github.ravindren_sm.openstream.data.IndexStatus,
    defaultFilters: String?,
    autoPlayNext: Boolean,
    version: String,
    updateStatus: UpdateStatus,
    onCheckUpdates: () -> Unit,
    onChangePortal: () -> Unit,
    onBuildIndex: () -> Unit,
    onPauseIndex: () -> Unit,
    onClearIndex: () -> Unit,
    onClearDefaultFilters: () -> Unit,
    onClearRecentSearches: () -> Unit,
    onClearHistory: () -> Unit,
    onClearFavorites: () -> Unit,
    onToggleAutoPlay: () -> Unit,
    contentPolicy: ContentPolicy,
    onSetMinRating: (Double?) -> Unit,
    orderByStats: Boolean,
    statsSummary: String,
    onToggleOrderByStats: () -> Unit,
    onResetStats: () -> Unit,
    applyDefaultsEverywhere: Boolean,
    defaultsSummary: String,
    onToggleApplyDefaults: () -> Unit,
    profileSummary: String,
    onSwitchProfile: () -> Unit,
    onManageProfiles: () -> Unit,
    tagStatus: io.github.ravindren_sm.openstream.data.tmdb.TaggerStatus,
    onSetTagKey: () -> Unit,
    onToggleTagging: () -> Unit,
    onClearTags: () -> Unit,
    imdbCounts: Pair<Int, Int>,
    imdbBusy: Boolean,
    imdbMessage: String?,
    onDownloadImdb: () -> Unit,
    onClearImdb: () -> Unit,
    onToggleHideUnrated: () -> Unit,
    hiddenCategories: List<HiddenCategoryEntity>,
    onUnhideCategory: (HiddenCategoryEntity) -> Unit,
    onExportBackup: () -> Unit,
    onRestoreBackup: () -> Unit,
    onInstallUpdate: (() -> Unit)?,
    updateDownloading: Boolean,
    updateDownloadProgress: String?,
    updateInstallMessage: String?,
) {
    SettingsScreen(
        memory = memory,
        model = SettingsModel(
            portalStatus = when (sessionStatus) {
                is SessionStatus.Ready -> "Connected" + (sessionStatus.expiry?.let { " · account active until $it" } ?: "")
                SessionStatus.Connecting -> "Connecting…"
                SessionStatus.Degraded -> "Connection check failed; retrying"
                is SessionStatus.Failed -> sessionStatus.message
                SessionStatus.Idle -> "Not connected"
            },
            index = indexStatus,
            defaultFilters = defaultFilters,
            autoPlayNext = autoPlayNext,
            posterCacheMb = PosterLoader.cacheBytes() / (1024 * 1024),
            version = version,
            updateStatus = updateStatus,
            onCheckUpdates = onCheckUpdates,
            onChangePortal = onChangePortal,
            onBuildIndex = onBuildIndex,
            onPauseIndex = onPauseIndex,
            onClearIndex = onClearIndex,
            onClearDefaultFilters = onClearDefaultFilters,
            onClearRecentSearches = onClearRecentSearches,
            onClearHistory = onClearHistory,
            onClearFavorites = onClearFavorites,
            onToggleAutoPlay = onToggleAutoPlay,
            onClearPosterCache = { PosterLoader.clearCache() },
            contentPolicy = contentPolicy,
            onSetMinRating = onSetMinRating,
            orderByStats = orderByStats,
            statsSummary = statsSummary,
            onToggleOrderByStats = onToggleOrderByStats,
            onResetStats = onResetStats,
            applyDefaultsEverywhere = applyDefaultsEverywhere,
            defaultsSummary = defaultsSummary,
            onToggleApplyDefaults = onToggleApplyDefaults,
            profileSummary = profileSummary,
            onSwitchProfile = onSwitchProfile,
            onManageProfiles = onManageProfiles,
            tagStatus = tagStatus,
            onSetTagKey = onSetTagKey,
            onToggleTagging = onToggleTagging,
            onClearTags = onClearTags,
            imdbWithId = imdbCounts.first,
            imdbScored = imdbCounts.second,
            imdbBusy = imdbBusy,
            imdbMessage = imdbMessage,
            onDownloadImdb = onDownloadImdb,
            onClearImdb = onClearImdb,
            onToggleHideUnrated = onToggleHideUnrated,
            hiddenCategories = hiddenCategories,
            onUnhideCategory = onUnhideCategory,
            onExportBackup = onExportBackup,
            onRestoreBackup = onRestoreBackup,
            onInstallUpdate = onInstallUpdate,
            updateDownloading = updateDownloading,
            updateDownloadProgress = updateDownloadProgress,
            updateInstallMessage = updateInstallMessage,
        ),
    )
}

/** How often the background games search reads the guides again. */
