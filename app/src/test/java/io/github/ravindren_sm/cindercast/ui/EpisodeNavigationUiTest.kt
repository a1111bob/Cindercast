package io.github.ravindren_sm.cindercast.ui

import android.content.Context
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.ravindren_sm.cindercast.data.CatalogEpisodeBrowser
import io.github.ravindren_sm.cindercast.data.CatalogResult
import io.github.ravindren_sm.cindercast.data.EpisodeBrowser
import io.github.ravindren_sm.cindercast.data.PlayTarget
import io.github.ravindren_sm.cindercast.data.PortalSession
import io.github.ravindren_sm.cindercast.data.ResumeKeys
import io.github.ravindren_sm.cindercast.data.ResumeStore
import io.github.ravindren_sm.cindercast.data.SessionStatus
import io.github.ravindren_sm.cindercast.data.SettingsStore
import io.github.ravindren_sm.cindercast.data.VodCatalog
import io.github.ravindren_sm.cindercast.data.VodPlayback
import io.github.ravindren_sm.cindercast.profiles.ContinueTile
import io.github.ravindren_sm.cindercast.profiles.ProfileRepository
import io.github.ravindren_sm.cindercast.profiles.db.CindercastDb
import io.github.ravindren_sm.cindercast.provider.AesGcmBox
import io.github.ravindren_sm.cindercast.provider.HttpProbe
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import io.github.ravindren_sm.cindercast.provider.RequestPacer
import io.github.ravindren_sm.cindercast.provider.SessionManager
import io.github.ravindren_sm.cindercast.provider.StalkerClient
import io.github.ravindren_sm.cindercast.provider.StalkerIdentity
import io.github.ravindren_sm.cindercast.provider.VodItem
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.screens.HomeScreen
import io.github.ravindren_sm.cindercast.ui.screens.PLAYER_SURFACE_ID
import io.github.ravindren_sm.cindercast.ui.screens.VOD_EPISODES_BTN_ID
import io.github.ravindren_sm.cindercast.ui.screens.VOD_EPISODES_OVERLAY_TAG
import io.github.ravindren_sm.cindercast.ui.screens.VOD_NEXT_EPISODE_BTN_ID
import io.github.ravindren_sm.cindercast.ui.screens.VOD_NEXT_THUMB_TAG
import io.github.ravindren_sm.cindercast.ui.screens.VOD_QUICK_BAR_TAG
import io.github.ravindren_sm.cindercast.ui.screens.VOD_SPEED_BTN_ID
import io.github.ravindren_sm.cindercast.ui.screens.VodPlayerScreen
import io.github.ravindren_sm.cindercast.ui.screens.continueFocusId
import io.github.ravindren_sm.cindercast.ui.screens.vodOverlayEpisodeId
import io.github.ravindren_sm.cindercast.ui.screens.vodOverlaySeasonId
import io.github.ravindren_sm.cindercast.ui.theme.CindercastTheme
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import javax.crypto.KeyGenerator

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
class EpisodeNavigationUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val servers = mutableListOf<MockWebServer>()
    private val sessions = mutableListOf<PortalSession>()
    private val dbs = mutableListOf<CindercastDb>()

    @Before
    fun setUp() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        listOf("search", "browse", "profiles", "updates", "tags", "saved_searches", "player", "policy").forEach {
            context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit()
        }
    }

    @After
    fun tearDown() {
        sessions.forEach { it.shutdown() }
        servers.forEach { runCatching { it.shutdown() } }
        dbs.forEach { it.close() }
    }

    private fun startFakeShowServer(
        orderedListCalls: AtomicInteger = AtomicInteger(0),
    ): MockWebServer {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                return when (url.queryParameter("action")) {
                    "handshake" -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                    "get_profile" -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                    "create_link" -> MockResponse().setResponseCode(200)
                        .setBody("""{"js":{"cmd":"ffmpeg http://127.0.0.1:9999/stream.m3u8","error":""}}""")
                    "get_ordered_list" -> {
                        orderedListCalls.incrementAndGet()
                        val seasonId = url.queryParameter("season_id") ?: "0"
                        val episodeId = url.queryParameter("episode_id") ?: "0"
                        val body = when {
                            seasonId == "0" && episodeId == "0" -> """
                                {"js":{"total_items":2,"max_page_items":14,"data":[
                                  {"id":"s2","name":"Season 2","is_season":1,"is_series":0,"is_episode":0,"series":[]},
                                  {"id":"s1","name":"Season 1","is_season":1,"is_series":0,"is_episode":0,"series":[]}
                                ]}}
                            """.trimIndent()
                            seasonId == "s1" && episodeId == "0" -> """
                                {"js":{"total_items":2,"max_page_items":14,"data":[
                                  {"id":"e2","name":"Episode 2 - Drift","is_season":0,"is_series":0,"is_episode":1,"screenshot_uri":"/img/s1e2.jpg"},
                                  {"id":"e1","name":"Episode 1 - Spark","is_season":0,"is_series":0,"is_episode":1,"screenshot_uri":"/img/s1e1.jpg"}
                                ]}}
                            """.trimIndent()
                            seasonId == "s2" && episodeId == "0" -> """
                                {"js":{"total_items":1,"max_page_items":14,"data":[
                                  {"id":"e1","name":"Episode 1 - Ember","is_season":0,"is_series":0,"is_episode":1,"screenshot_uri":"/img/s2e1.jpg"}
                                ]}}
                            """.trimIndent()
                            episodeId != "0" -> """
                                {"js":{"total_items":1,"max_page_items":14,"data":[
                                  {"id":"f-${seasonId}-${episodeId}","name":"1080p","cmd":"ffmpeg http://127.0.0.1/${seasonId}-${episodeId}"}
                                ]}}
                            """.trimIndent()
                            else -> """{"js":{"total_items":0,"max_page_items":14,"data":[]}}"""
                        }
                        MockResponse().setResponseCode(200).setBody(body)
                    }
                    else -> MockResponse().setResponseCode(200).setBody("""{"js":{"total_items":0,"max_page_items":14,"data":[]}}""")
                }
            }
        }
        server.start()
        servers += server
        return server
    }

    private fun fakeSession(server: MockWebServer): PortalSession {
        val portalUrl = server.url("/stalker_portal/c/").toString()
        val session = PortalSession(newManager = { settings ->
            SessionManager(
                StalkerClient(
                    settings.portalUrl,
                    settings.mac,
                    HttpProbe(RequestPacer(minIntervalMillis = 0L), 1_000_000),
                    StalkerIdentity.HONEST,
                ),
            )
        })
        sessions += session
        val valid = PortalSettings.validate(portalUrl, "00:1A:79:00:00:01") as PortalSettings.Result.Valid
        session.configure(valid.settings)
        session.onForeground()
        val deadline = System.currentTimeMillis() + 3_000L
        while (session.status !is SessionStatus.Ready && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        return session
    }

    private fun memResume(initial: Map<String, Long> = emptyMap()): ResumeStore = object : ResumeStore {
        private val map = initial.toMutableMap()
        override fun get(id: String): Long? = map[id]
        override fun put(id: String, positionMillis: Long) { map[id] = positionMillis }
        override fun clear(id: String) { map.remove(id) }
    }

    private fun fakeEpisodeBrowser(): EpisodeBrowser {
        val s1 = VodItem("s1", "Season 1", false, true, false, null, emptyList())
        val s2 = VodItem("s2", "Season 2", false, true, false, null, emptyList())
        val s1e1 = VodItem("e1", "Episode 1 - Spark", false, false, true, null, emptyList(), posterUri = "/img/s1e1.jpg")
        val s1e2 = VodItem("e2", "Episode 2 - Drift", false, false, true, null, emptyList(), posterUri = "/img/s1e2.jpg")
        val s2e1 = VodItem("e1", "Episode 1 - Ember", false, false, true, null, emptyList(), posterUri = "/img/s2e1.jpg")
        return object : EpisodeBrowser {
            override fun seasons(showId: String, showName: String) = CatalogResult.Ok(listOf(s1, s2))
            override fun episodes(showId: String, showName: String, season: VodItem) = CatalogResult.Ok(
                when (season.id) {
                    "s1" -> listOf(s1e1, s1e2)
                    "s2" -> listOf(s2e1)
                    else -> emptyList()
                },
            )
            override fun resolvePlayTarget(current: PlayTarget, season: VodItem, episode: VodItem): CatalogResult<PlayTarget> {
                val file = VodItem("f-${season.id}-${episode.id}", "1080p", false, false, false, "ffmpeg http://127.0.0.1/${season.id}/${episode.id}", emptyList())
                return CatalogResult.Ok(
                    PlayTarget(
                        file = file,
                        title = "${current.historyTitle}: ${episode.name}",
                        resumeKey = ResumeKeys.episode("show1", season.id, episode.id),
                        kind = "EPISODE",
                        titleId = "show1",
                        subtitle = "${season.name} · ${episode.name}",
                        posterUri = episode.posterUri ?: current.posterUri,
                        historyTitle = current.historyTitle,
                    ),
                )
            }
        }
    }

    @Test
    fun `Home clicking partially watched episode opens show detail while movie resumes directly`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val db = Room.inMemoryDatabaseBuilder(context, CindercastDb::class.java)
            .allowMainThreadQueries()
            .build()
        dbs += db
        var now = 1_700_000_000_000L
        val repo = ProfileRepository(db, nowMillis = { now })
        val server = startFakeShowServer()
        val session = fakeSession(server)
        val box = AesGcmBox(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())
        val settingsFile = File(context.cacheDir, "ep_nav_settings_${System.nanoTime()}.bin")
        val store = SettingsStore(settingsFile, box)
        val valid = PortalSettings.validate(server.url("/stalker_portal/c/").toString(), "00:1A:79:00:00:01") as PortalSettings.Result.Valid
        store.save(valid.settings)

        runBlocking {
            val profile = repo.ensureDefaultProfile()
            // Record Solaris first, then Starlight later so Starlight is deterministically index 0 under updatedAt DESC.
            repo.recordProgress(
                profileId = profile.id,
                resumeKey = "mov1",
                kind = "MOVIE",
                titleId = "mov1",
                title = "Solaris",
                subtitle = null,
                posterUri = null,
                positionMs = 300_000L,
                durationMs = 5_400_000L,
                playCmd = "ffmpeg http://127.0.0.1/mov1",
            )
            now += 10_000L
            repo.recordProgress(
                profileId = profile.id,
                resumeKey = "show1/s1/e1",
                kind = "EPISODE",
                titleId = "show1",
                title = "Starlight",
                subtitle = "Season 1 · Episode 1 - Spark",
                posterUri = null,
                positionMs = 120_000L,
                durationMs = 1_800_000L,
                playCmd = "ffmpeg http://127.0.0.1/s1e1",
            )
        }

        var backDispatcher: OnBackPressedDispatcher? = null
        rule.setContent {
            backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
            CindercastTheme {
                AppShell(
                    store = store,
                    session = session,
                    onExit = {},
                    db = db,
                    tagKeyBox = box,
                    skipInitialUpdateCheck = true,
                )
            }
        }

        // Wait for Home tiles to appear.
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("Starlight").fetchSemanticsNodes().isNotEmpty()
        }

        // Click partially watched episode tile -> should open ShowDetailScreen (seasons + episodes).
        rule.onNodeWithTag(continueFocusId(0)).requestFocus()
        rule.waitForIdle()
        rule.onNodeWithTag(continueFocusId(0)).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("Season 1").fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithText("Episode 1 - Spark").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Season 2").assertIsDisplayed()

        // Go back to Home and click the partially watched movie tile -> opens VodPlayerScreen directly.
        // Wait for Home's tilesFresh focus restore onto continueFocusId(0) before moving focus to tile 1.
        rule.runOnUiThread { backDispatcher!!.onBackPressed() }
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("Solaris").fetchSemanticsNodes().isNotEmpty() &&
                rule.onAllNodesWithTag(continueFocusId(0)).fetchSemanticsNodes()
                    .any { it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Focused) { false } }
        }
        rule.mainClock.advanceTimeBy(450)
        rule.waitForIdle()
        rule.onNodeWithTag(continueFocusId(1)).requestFocus()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithTag(continueFocusId(1)).fetchSemanticsNodes()
                .any { it.config.getOrElse(androidx.compose.ui.semantics.SemanticsProperties.Focused) { false } }
        }
        rule.onNodeWithTag(continueFocusId(1)).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntil(5_000) {
            rule.onAllNodesWithTag(PLAYER_SURFACE_ID).fetchSemanticsNodes().isNotEmpty()
        }
    }

    @Test
    fun `Home TileMenu shows Seasons and episodes and Resume now for episode tiles only`() {
        val memory = FocusMemory()
        val epTile = ContinueTile(
            resumeKey = "show1/s1/e1",
            kind = "EPISODE",
            titleId = "show1",
            title = "Starlight",
            subtitle = "Season 1 · Episode 1 - Spark",
            posterUri = null,
            playCmd = "cmd-ep",
            progress = 0.25f,
            timeLeft = "20 min left",
            positionMs = 120_000L,
            completed = false,
            isUpNext = false,
        )
        val movieTile = ContinueTile(
            resumeKey = "mov1",
            kind = "MOVIE",
            titleId = "mov1",
            title = "Solaris",
            subtitle = null,
            posterUri = null,
            playCmd = "cmd-mov",
            progress = 0.4f,
            timeLeft = "50 min left",
            positionMs = 300_000L,
            completed = false,
            isUpNext = false,
        )
        var openedShow: Pair<ContinueTile, String?>? = null
        var playedNow: Pair<ContinueTile, String?>? = null

        rule.setContent {
            CindercastTheme {
                HomeScreen(
                    continueTiles = listOf(epTile, movieTile),
                    recentTiles = emptyList(),
                    favoriteChannels = emptyList(),
                    onOpenFavoriteChannel = {},
                    pinnedRows = emptyList(),
                    onOpenPinnedTitle = {},
                    onOpenPinnedChannel = { _, _, _ -> },
                    portalUrl = "http://127.0.0.1/",
                    memory = memory,
                    onResume = {},
                    onDoor = {},
                    onTileAction = { _, _ -> },
                    onOpenShow = { tile, focusId -> openedShow = tile to focusId },
                    onPlayNow = { tile, focusId -> playedNow = tile to focusId },
                )
            }
        }

        // Open Menu on episode tile (index 0).
        rule.runOnUiThread { memory.tryFocus(continueFocusId(0)) }
        rule.onNodeWithTag(continueFocusId(0)).performKeyInput { pressKey(Key.Menu) }
        rule.onNodeWithText("Seasons & episodes").assertIsDisplayed()
        rule.onNodeWithText("Resume now").assertIsDisplayed()

        // Selecting first menu item ("Seasons & episodes") invokes onOpenShow with pre-menu focus ID.
        rule.waitUntil(3_000) { memory.focusedId == "home-menu-0" }
        rule.onNodeWithTag("home-menu-0").performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(epTile, openedShow?.first)
        assertEquals(continueFocusId(0), openedShow?.second)

        // Open Menu on movie tile (index 1) -> must NOT show Seasons & episodes or Resume now.
        rule.runOnUiThread { memory.tryFocus(continueFocusId(1)) }
        rule.onNodeWithTag(continueFocusId(1)).performKeyInput { pressKey(Key.Menu) }
        rule.onNodeWithText("Remove from Home").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("Seasons & episodes").fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithText("Resume now").fetchSemanticsNodes().isEmpty())
        assertEquals(null, playedNow)
    }

    @Test
    fun `VodPlayerScreen QuickBar displays Episodes button and Next episode card with thumbnail and switches on select`() {
        val memory = FocusMemory()
        val server = startFakeShowServer()
        val session = fakeSession(server)
        val vodPlayback = VodPlayback(session)
        val browser = fakeEpisodeBrowser()
        val current = PlayTarget(
            file = VodItem("f-s1-e1", "1080p", false, false, false, "ffmpeg http://127.0.0.1/s1e1", emptyList()),
            title = "Starlight: Episode 1 - Spark",
            resumeKey = "show1/s1/e1",
            kind = "EPISODE",
            titleId = "show1",
            subtitle = "Season 1 · Episode 1 - Spark",
            posterUri = "/img/show.jpg",
            historyTitle = "Starlight",
        )
        val nextTarget = PlayTarget(
            file = VodItem("f-s1-e2", "1080p", false, false, false, "ffmpeg http://127.0.0.1/s1e2", emptyList()),
            title = "Starlight: Episode 2 - Drift",
            resumeKey = "show1/s1/e2",
            kind = "EPISODE",
            titleId = "show1",
            subtitle = "Season 1 · Episode 2 - Drift",
            posterUri = "/img/s1e2.jpg",
            historyTitle = "Starlight",
        )
        var playedNext: PlayTarget? = null

        rule.setContent {
            CindercastTheme {
                VodPlayerScreen(
                    target = current,
                    playback = vodPlayback,
                    resume = memResume(),
                    memory = memory,
                    portalUrl = "http://127.0.0.1/",
                    findNext = { nextTarget },
                    onPlayNext = { playedNext = it },
                    episodeBrowser = browser,
                )
            }
        }

        rule.waitUntil(3_000) { memory.focusedId == PLAYER_SURFACE_ID }
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag(VOD_QUICK_BAR_TAG).assertIsDisplayed()
        rule.waitUntil(3_000) { memory.focusedId == VOD_SPEED_BTN_ID }
        rule.onNodeWithTag(VOD_EPISODES_BTN_ID).assertIsDisplayed()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithText("Next episode").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Season 1 · Episode 2 - Drift").assertIsDisplayed()
        rule.onNodeWithTag(VOD_NEXT_THUMB_TAG, useUnmergedTree = true).assertIsDisplayed()

        rule.runOnUiThread { memory.tryFocus(VOD_NEXT_EPISODE_BTN_ID) }
        rule.onNodeWithTag(VOD_NEXT_EPISODE_BTN_ID).performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals("show1/s1/e2", playedNext?.resumeKey)
        assertEquals("/img/s1e2.jpg", playedNext?.posterUri)
    }

    @Test
    fun `VodPlayerScreen Episodes overlay shows status badges, switches season, selects episode, and closes on Back`() {
        val memory = FocusMemory()
        val server = startFakeShowServer()
        val session = fakeSession(server)
        val vodPlayback = VodPlayback(session)
        val browser = fakeEpisodeBrowser()
        val current = PlayTarget(
            file = VodItem("f-s1-e2", "1080p", false, false, false, "ffmpeg http://127.0.0.1/s1e2", emptyList()),
            title = "Starlight: Episode 2 - Drift",
            resumeKey = "show1/s1/e2",
            kind = "EPISODE",
            titleId = "show1",
            subtitle = "Season 1 · Episode 2 - Drift",
            posterUri = "/img/show.jpg",
            historyTitle = "Starlight",
        )
        var switchedTo: PlayTarget? = null
        val resume = memResume(mapOf("show1/s2/e1" to 90_000L))

        rule.setContent {
            CindercastTheme {
                VodPlayerScreen(
                    target = current,
                    playback = vodPlayback,
                    resume = resume,
                    memory = memory,
                    portalUrl = "http://127.0.0.1/",
                    episodeBrowser = browser,
                    completedKeys = setOf("show1/s1/e1"),
                    onPlayNext = { switchedTo = it },
                )
            }
        }

        rule.waitUntil(3_000) { memory.focusedId == PLAYER_SURFACE_ID }
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag(VOD_QUICK_BAR_TAG).assertIsDisplayed()
        rule.waitUntil(3_000) { memory.focusedId == VOD_SPEED_BTN_ID }
        rule.runOnUiThread { memory.tryFocus(VOD_EPISODES_BTN_ID) }
        rule.onNodeWithTag(VOD_EPISODES_BTN_ID).performKeyInput { pressKey(Key.DirectionCenter) }

        rule.onNodeWithTag(VOD_EPISODES_OVERLAY_TAG).assertIsDisplayed()
        rule.waitUntil(3_000) {
            rule.onAllNodesWithText("Episode 1 - Spark").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Watched").assertIsDisplayed()
        rule.onNodeWithText("Playing").assertIsDisplayed()

        // Press Back closes overlay and returns focus to PLAYER_SURFACE_ID.
        rule.onRoot().performKeyInput { pressKey(Key.Back) }
        rule.waitUntil(3_000) { memory.focusedId == PLAYER_SURFACE_ID }

        // Re-open Episodes overlay, switch to Season 2, verify Resume badge, and select S2E1.
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag(VOD_QUICK_BAR_TAG).assertIsDisplayed()
        rule.waitUntil(3_000) { memory.focusedId == VOD_SPEED_BTN_ID }
        rule.runOnUiThread { memory.tryFocus(VOD_EPISODES_BTN_ID) }
        rule.onNodeWithTag(VOD_EPISODES_BTN_ID).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntil(3_000) {
            rule.onAllNodesWithText("Season 2").fetchSemanticsNodes().isNotEmpty()
        }
        rule.waitUntil(3_000) {
            rule.onAllNodesWithText("Episode 1 - Spark").fetchSemanticsNodes().isNotEmpty()
        }
        // Wait for VodEpisodesOverlay's initial episode-focus effect to settle before moving focus to Season 2.
        rule.waitUntil(5_000) { memory.focusedId == vodOverlayEpisodeId(1) }
        rule.runOnUiThread { memory.tryFocus(vodOverlaySeasonId(1)) }
        rule.waitUntil(3_000) { memory.focusedId == vodOverlaySeasonId(1) }
        rule.onNodeWithTag(vodOverlaySeasonId(1)).assertIsFocused()
        rule.onNodeWithTag(vodOverlaySeasonId(1)).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntil(3_000) {
            rule.onAllNodesWithText("Episode 1 - Ember").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Resume 1:30").assertIsDisplayed()

        rule.runOnUiThread { memory.tryFocus(vodOverlayEpisodeId(0)) }
        rule.waitUntil(3_000) { memory.focusedId == vodOverlayEpisodeId(0) }
        rule.waitForIdle()
        rule.onNodeWithTag(vodOverlayEpisodeId(0)).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntil(5_000) { switchedTo != null }
        assertEquals("show1/s2/e1", switchedTo?.resumeKey)
        assertEquals("/img/s2e1.jpg", switchedTo?.posterUri)
    }

    @Test
    fun `CatalogEpisodeBrowser orders seasons and episodes, caches results, and prefers episode thumbnail`() {
        val calls = AtomicInteger(0)
        val server = startFakeShowServer(orderedListCalls = calls)
        val session = fakeSession(server)
        val browser = CatalogEpisodeBrowser(VodCatalog(session))

        val seasons1 = (browser.seasons("show1", "Starlight") as CatalogResult.Ok).value
        assertEquals(listOf("s1", "s2"), seasons1.map { it.id })
        val callsAfterFirstSeasons = calls.get()

        // Second call hits cache with zero extra portal requests.
        val seasons2 = (browser.seasons("show1", "Starlight") as CatalogResult.Ok).value
        assertEquals(listOf("s1", "s2"), seasons2.map { it.id })
        assertEquals(callsAfterFirstSeasons, calls.get())

        val eps1 = (browser.episodes("show1", "Starlight", seasons1[0]) as CatalogResult.Ok).value
        assertEquals(listOf("e1", "e2"), eps1.map { it.id })
        val callsAfterFirstEps = calls.get()

        val eps2 = (browser.episodes("show1", "Starlight", seasons1[0]) as CatalogResult.Ok).value
        assertEquals(listOf("e1", "e2"), eps2.map { it.id })
        assertEquals(callsAfterFirstEps, calls.get())

        val current = PlayTarget(
            file = VodItem("f-s1-e1", "1080p", false, false, false, "ffmpeg http://127.0.0.1/s1e1", emptyList()),
            title = "Starlight: Episode 1 - Spark",
            resumeKey = "show1/s1/e1",
            kind = "EPISODE",
            titleId = "show1",
            subtitle = "Season 1 · Episode 1 - Spark",
            posterUri = "/img/show.jpg",
            historyTitle = "Starlight",
        )
        val next = browser.findNext(current)!!
        assertEquals("show1/s1/e2", next.resumeKey)
        assertEquals("Season 1 · Episode 2 - Drift", next.subtitle)
        assertEquals("/img/s1e2.jpg", next.posterUri)

        val s2e1 = (browser.episodes("show1", "Starlight", seasons1[1]) as CatalogResult.Ok).value.first()
        val resolved = (browser.resolvePlayTarget(current, seasons1[1], s2e1) as CatalogResult.Ok).value
        assertEquals("show1/s2/e1", resolved.resumeKey)
        assertEquals("/img/s2e1.jpg", resolved.posterUri)
    }
}
