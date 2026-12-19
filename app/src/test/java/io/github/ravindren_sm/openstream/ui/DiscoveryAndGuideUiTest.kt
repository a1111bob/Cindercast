package io.github.ravindren_sm.openstream.ui

import android.content.Context
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.room.Room
import io.github.ravindren_sm.openstream.data.GuideGrid
import io.github.ravindren_sm.openstream.data.GuideLoader
import io.github.ravindren_sm.openstream.data.League
import io.github.ravindren_sm.openstream.data.LiveCatalog
import io.github.ravindren_sm.openstream.data.LivePlayback
import io.github.ravindren_sm.openstream.data.PagedChannels
import io.github.ravindren_sm.openstream.data.PlayTarget
import io.github.ravindren_sm.openstream.data.PortalSession
import io.github.ravindren_sm.openstream.data.ResumeKeys
import io.github.ravindren_sm.openstream.data.ResumeStore
import io.github.ravindren_sm.openstream.data.SessionStatus
import io.github.ravindren_sm.openstream.data.SportsLogic
import io.github.ravindren_sm.openstream.data.SportsReminderLogic
import io.github.ravindren_sm.openstream.data.StreamHealthRegistry
import io.github.ravindren_sm.openstream.data.VodCatalog
import io.github.ravindren_sm.openstream.data.VodKind
import io.github.ravindren_sm.openstream.profiles.ContinueTile
import io.github.ravindren_sm.openstream.profiles.FavoritesState
import io.github.ravindren_sm.openstream.profiles.Kinds
import io.github.ravindren_sm.openstream.profiles.ProfileRepository
import io.github.ravindren_sm.openstream.profiles.db.CustomChannelGroupEntity
import io.github.ravindren_sm.openstream.profiles.db.CustomChannelGroupMemberEntity
import io.github.ravindren_sm.openstream.profiles.db.OpenStreamDb
import io.github.ravindren_sm.openstream.profiles.db.SportsReminderEntity
import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.HttpProbe
import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.LiveGenre
import io.github.ravindren_sm.openstream.provider.PortalSettings
import io.github.ravindren_sm.openstream.provider.RequestPacer
import io.github.ravindren_sm.openstream.provider.SessionManager
import io.github.ravindren_sm.openstream.provider.StalkerClient
import io.github.ravindren_sm.openstream.provider.StalkerIdentity
import io.github.ravindren_sm.openstream.provider.VodItem
import io.github.ravindren_sm.openstream.ui.components.REMINDER_DISMISS_ID
import io.github.ravindren_sm.openstream.ui.components.REMINDER_SWITCH_ID
import io.github.ravindren_sm.openstream.ui.components.ReminderToastOverlay
import io.github.ravindren_sm.openstream.ui.focus.FocusMemory
import io.github.ravindren_sm.openstream.ui.screens.FavoritesScreen
import io.github.ravindren_sm.openstream.ui.screens.GUIDE_GROUP_ID
import io.github.ravindren_sm.openstream.ui.screens.GUIDE_MINI_PLAYER_ID
import io.github.ravindren_sm.openstream.ui.screens.GuideScreen
import io.github.ravindren_sm.openstream.ui.screens.GuideState
import io.github.ravindren_sm.openstream.ui.screens.HomeScreen
import io.github.ravindren_sm.openstream.ui.screens.LIVE_MINI_PLAYER_ID
import io.github.ravindren_sm.openstream.ui.screens.LiveBrowseState
import io.github.ravindren_sm.openstream.ui.screens.LiveTvScreen
import io.github.ravindren_sm.openstream.ui.screens.PinnedCustomGroupRow
import io.github.ravindren_sm.openstream.ui.screens.SHOW_RESUME_ID
import io.github.ravindren_sm.openstream.ui.screens.SHOW_SEASON_WATCHED_ID
import io.github.ravindren_sm.openstream.ui.screens.ShowDetailScreen
import io.github.ravindren_sm.openstream.ui.screens.ShowDetailState
import io.github.ravindren_sm.openstream.ui.screens.SportsEntry
import io.github.ravindren_sm.openstream.ui.screens.SportsScreen
import io.github.ravindren_sm.openstream.ui.screens.SportsState
import io.github.ravindren_sm.openstream.ui.screens.VodBrowseScreen
import io.github.ravindren_sm.openstream.ui.screens.VodBrowseState
import io.github.ravindren_sm.openstream.ui.screens.episodeFocusId
import io.github.ravindren_sm.openstream.ui.screens.favChannelFocusId
import io.github.ravindren_sm.openstream.ui.screens.guideCellFocusId
import io.github.ravindren_sm.openstream.ui.screens.sportsRowFocusId
import io.github.ravindren_sm.openstream.ui.theme.OpenStreamTheme
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
@OptIn(ExperimentalTestApi::class)
class DiscoveryAndGuideUiTest {

    @get:Rule
    val rule = createComposeRule()

    private fun newSession(server: MockWebServer): PortalSession {
        val session = PortalSession(
            newManager = { s -> SessionManager(StalkerClient(s.portalUrl, s.mac, HttpProbe(RequestPacer(0)), StalkerIdentity.HONEST)) },
            intervalMillis = 10_000,
        )
        val settings = (PortalSettings.validate(server.url("/stalker_portal/c/").toString(), "00:1A:79:00:00:01") as PortalSettings.Result.Valid).settings
        session.configure(settings)
        session.onForeground()
        val deadline = System.nanoTime() + 5_000_000_000L
        while (session.status !is SessionStatus.Ready && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        return session
    }

    @Test
    fun reminderToastOverlay_displaysMessage_andHandlesSwitchAndDismiss() {
        val reminder = SportsReminderEntity(
            profileId = 1L,
            reminderId = "10:1700003600",
            channelId = "10",
            channelNumber = "206",
            channelName = "ESPN",
            channelCmd = "ffmpeg http://localhost/ch/10",
            programmeName = "Bills at Chiefs",
            startSec = 1_700_003_600L,
            stopSec = 1_700_010_800L,
        )
        var switched: SportsReminderEntity? = null
        var dismissed: SportsReminderEntity? = null
        val memory = FocusMemory()

        rule.setContent {
            OpenStreamTheme {
                ReminderToastOverlay(
                    reminder = reminder,
                    memory = memory,
                    onSwitch = { switched = it },
                    onDismiss = { dismissed = it },
                )
            }
        }

        rule.onNodeWithText("Game starting on ESPN — Press Select to switch").assertIsDisplayed()
        rule.onNodeWithText("Bills at Chiefs").assertIsDisplayed()
        rule.onNodeWithTag(REMINDER_SWITCH_ID).performClick()
        assertEquals("10:1700003600", switched?.reminderId)
        rule.onNodeWithTag(REMINDER_DISMISS_ID).performClick()
        assertEquals("10:1700003600", dismissed?.reminderId)
    }

    @Test
    fun guideScreen_rendersCatchUpBadge_invokesCatchUpAndReminderToggle_andHidesCategories() {
        val nowSec = System.currentTimeMillis() / 1000
        val baseSec = GuideGrid.floorToSlot(nowSec)
        val pastStart = baseSec - 3600L
        val pastStop = baseSec - 1800L
        val futureStart = baseSec + 1800L
        val futureStop = baseSec + 3600L

        val server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val q = request.path.orEmpty()
                    return when {
                        "handshake" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                        "get_profile" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                        "get_short_epg" in q -> MockResponse().setResponseCode(200).setBody(
                            """{"js":[
                                {"id":"f1","name":"Upcoming Match","start_timestamp":"$futureStart","stop_timestamp":"$futureStop"}
                            ]}"""
                        )
                        "get_simple_data_table" in q -> MockResponse().setResponseCode(200).setBody(
                            """{"js":{"data":[
                                {"id":"p1","name":"Morning Replay","start_timestamp":"$pastStart","stop_timestamp":"$pastStop","mark_archive":"1","cmd":"auto /arc/1.ts"}
                            ]}}"""
                        )
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            start()
        }
        val session = newSession(server)
        try {
            val loader = GuideLoader(session)
            val ch = LiveChannel("10", "10", "Sports HD", "ffmpeg http://localhost/10", tvArchive = true, tvArchiveDurationHours = 24)
            val guideState = GuideState().apply {
                select("g1", "Sports", PagedChannels.fixed(listOf(ch)))
                slotOffset = -2
            }
            val genres = listOf(LiveGenre("g1", "Sports"), LiveGenre("hidden1", "Noisy Genre"))
            var catchUpOpened: Pair<LiveChannel, EpgProgramme>? = null
            var reminderToggled: Pair<LiveChannel, EpgProgramme>? = null
            var miniFocused = false
            val memory = FocusMemory()

            rule.setContent {
                OpenStreamTheme {
                    GuideScreen(
                        state = guideState,
                        favoriteCount = 0,
                        genres = genres,
                        loader = loader,
                        connected = true,
                        memory = memory,
                        onChooseGroup = { _, _ -> },
                        onOpenChannel = { _, _ -> },
                        onOpenCatchUp = { c, p -> catchUpOpened = c to p },
                        reminderIds = setOf(SportsReminderLogic.reminderId("10", futureStart)),
                        onToggleReminder = { c, p -> reminderToggled = c to p },
                        hiddenCategoryIds = setOf("hidden1"),
                        miniPlayerActive = true,
                        onFocusMiniPlayer = { miniFocused = true },
                    )
                }
            }

            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithText("Morning Replay").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Catch-up").assertIsDisplayed()
            rule.onNodeWithTag(guideCellFocusId(0, pastStart)).performClick()
            assertEquals("Morning Replay", catchUpOpened?.second?.name)

            rule.onNodeWithText("🔔").assertIsDisplayed()
            rule.onNodeWithTag(guideCellFocusId(0, futureStart)).requestFocus()
            rule.onNodeWithTag(guideCellFocusId(0, futureStart)).performKeyInput {
                pressKey(Key.Menu)
            }
            assertEquals("Upcoming Match", reminderToggled?.second?.name)

            rule.onNodeWithTag(GUIDE_MINI_PLAYER_ID).performClick()
            assertTrue(miniFocused)

            rule.onNodeWithTag(GUIDE_GROUP_ID).performClick()
            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithText("✓  Sports").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("✓  Sports").assertIsDisplayed()
            rule.onAllNodesWithText("Noisy Genre", substring = true).assertCountEquals(0)
        } finally {
            session.shutdown()
            server.shutdown()
        }
    }

    @Test
    fun sportsScreen_togglesUpcomingGameReminder_andHidesCategories() {
        val nowSec = System.currentTimeMillis() / 1000
        val startSec = nowSec + 3600L
        val stopSec = startSec + 7200L
        val server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val q = request.path.orEmpty()
                    return when {
                        "handshake" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                        "get_profile" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                        else -> MockResponse().setResponseCode(200).setBody("""{"js":[]}""")
                    }
                }
            }
            start()
        }
        val session = newSession(server)
        try {
            val catalog = LiveCatalog(session)
            val loader = GuideLoader(session)
            val state = SportsState(catalog, loader)
            val ch = LiveChannel("20", "206", "ESPN HD", "ffmpeg http://localhost/20")
            val prog = EpgProgramme("Bills at Chiefs", null, null, startSec, stopSec)
            state.games.restore(listOf(SportsLogic.NflListing(ch, prog, live = false, game = true)), nowSec * 1000L)

            val entries = listOf(
                SportsEntry.Games(League.NFL),
                SportsEntry.Live(LiveGenre("vis", "Visible Sports")),
                SportsEntry.Live(LiveGenre("hid", "Hidden Sports")),
            )
            var toggled: Pair<LiveChannel, EpgProgramme>? = null
            val memory = FocusMemory()

            rule.setContent {
                OpenStreamTheme {
                    SportsScreen(
                        state = state,
                        entries = entries,
                        allGenres = listOf(LiveGenre("vis", "Visible Sports"), LiveGenre("hid", "Hidden Sports")),
                        loading = false,
                        loader = loader,
                        playback = LivePlayback(session),
                        connected = true,
                        memory = memory,
                        onOpenChannel = { _, _ -> },
                        onOpenOnDemand = {},
                        reminderIds = setOf(SportsReminderLogic.reminderId("20", startSec)),
                        onToggleReminder = { c, p -> toggled = c to p },
                        hiddenCategoryIds = setOf("hid"),
                    )
                }
            }

            rule.onNodeWithText("Visible Sports").assertIsDisplayed()
            rule.onAllNodesWithText("Hidden Sports").assertCountEquals(0)
            rule.onNodeWithText("🔔").assertIsDisplayed()

            rule.onNodeWithTag(sportsRowFocusId(0)).requestFocus()
            rule.onNodeWithTag(sportsRowFocusId(0)).performKeyInput {
                pressKey(Key.Menu)
            }
            assertEquals("Bills at Chiefs", toggled?.second?.name)
        } finally {
            session.shutdown()
            server.shutdown()
        }
    }

    @Test
    fun showDetailScreen_showsWatchedState_togglesEpisodeAndSeasonWatched_andOffersUpNext() {
        val server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val q = request.path.orEmpty()
                    return when {
                        "handshake" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                        "get_profile" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                        "get_ordered_list" in q -> {
                            val seasonId = Regex("[?&]season_id=([^&]*)").find(q)?.groupValues?.get(1) ?: "0"
                            val epId = Regex("[?&]episode_id=([^&]*)").find(q)?.groupValues?.get(1) ?: "0"
                            when {
                                seasonId == "0" -> MockResponse().setResponseCode(200).setBody(
                                    """{"js":{"total_items":"1","max_page_items":14,"data":[{"id":"s1","name":"Season 1","is_season":"1"}]}}"""
                                )
                                epId == "0" -> MockResponse().setResponseCode(200).setBody(
                                    """{"js":{"total_items":"2","max_page_items":14,"data":[
                                        {"id":"e1","name":"Episode 1","is_episode":"1","cmd":"/media/1.mkv"},
                                        {"id":"e2","name":"Episode 2","is_episode":"1","cmd":"/media/2.mkv"}
                                    ]}}"""
                                )
                                else -> MockResponse().setResponseCode(200).setBody(
                                    """{"js":{"total_items":"1","max_page_items":14,"data":[
                                        {"id":"f1","name":"1080p","is_file":"1","cmd":"/media/ep.mkv"}
                                    ]}}"""
                                )
                            }
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            start()
        }
        val session = newSession(server)
        try {
            val show = VodItem("sh1", "Test Show", isSeries = true, isSeason = false, isEpisode = false, cmd = null, episodeNumbers = emptyList())
            val state = ShowDetailState(show, VodCatalog(session))
            val resume = object : ResumeStore {
                override fun get(id: String): Long? = null
                override fun put(id: String, positionMillis: Long) {}
                override fun clear(id: String) {}
            }
            var epToggled: Pair<VodItem, Boolean>? = null
            var seasonToggled: Triple<VodItem, List<VodItem>, Boolean>? = null
            var resumedTarget: PlayTarget? = null
            val memory = FocusMemory()
            val completed = setOf(ResumeKeys.episode("sh1", "s1", "e1"))

            rule.setContent {
                OpenStreamTheme {
                    ShowDetailScreen(
                        state = state,
                        connected = true,
                        portalUrl = "",
                        resume = resume,
                        memory = memory,
                        onPlay = { _, _ -> },
                        completedKeys = completed,
                        onToggleEpisodeWatched = { ep, watched -> epToggled = ep to watched },
                        onToggleSeasonWatched = { s, eps, watched -> seasonToggled = Triple(s, eps, watched) },
                        onResumeNext = { t, _ -> resumedTarget = t },
                    )
                }
            }

            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithText("Episode 1").fetchSemanticsNodes().isNotEmpty()
            }

            rule.onNodeWithText("Watched").assertIsDisplayed()

            rule.onNodeWithTag(episodeFocusId(1)).requestFocus()
            rule.onNodeWithTag(episodeFocusId(1)).performKeyInput {
                pressKey(Key.Menu)
            }
            assertEquals("e2" to true, epToggled?.let { it.first.id to it.second })

            rule.onNodeWithTag(SHOW_SEASON_WATCHED_ID).performClick()
            assertEquals("s1", seasonToggled?.first?.id)
            assertEquals(2, seasonToggled?.second?.size)
            assertEquals(true, seasonToggled?.third)

            rule.onNodeWithTag(SHOW_RESUME_ID).assertIsDisplayed().performClick()
            rule.waitUntil(timeoutMillis = 5_000) { resumedTarget != null }
            assertEquals("sh1/s1/e2", resumedTarget!!.resumeKey)
        } finally {
            session.shutdown()
            server.shutdown()
        }
    }

    @Test
    fun homeScreen_rendersUpNextBadge_andPinnedCustomChannelGroups() {
        val upNext = ContinueTile(
            resumeKey = "sh1/s2/e1",
            kind = "EPISODE",
            titleId = "sh1",
            title = "Space Show",
            subtitle = "Season 2 · Episode 1",
            posterUri = null,
            playCmd = "/media/s2e1.mkv",
            progress = 0f,
            timeLeft = "Up next",
            positionMs = 0L,
            completed = false,
            isUpNext = true,
        )
        val customGroup = CustomChannelGroupEntity(id = 5L, profileId = 1L, name = "Sunday Football", position = 0)
        val cgChannel = LiveChannel("77", "77", "RedZone HD", "ffmpeg http://localhost/77")
        val memory = FocusMemory()
        var openedCustom: LiveChannel? = null

        rule.setContent {
            OpenStreamTheme {
                HomeScreen(
                    continueTiles = listOf(upNext),
                    recentTiles = emptyList(),
                    favoriteChannels = emptyList(),
                    onOpenFavoriteChannel = {},
                    pinnedRows = emptyList(),
                    onOpenPinnedTitle = {},
                    onOpenPinnedChannel = { _, _, _ -> },
                    portalUrl = "",
                    memory = memory,
                    onResume = {},
                    onDoor = {},
                    onTileAction = { _, _ -> },
                    pinnedCustomGroups = listOf(PinnedCustomGroupRow(customGroup, listOf(cgChannel))),
                    onOpenCustomGroupChannel = { _, list, i -> openedCustom = list[i] },
                )
            }
        }

        rule.onNodeWithText("Up next").assertIsDisplayed()
        val cwTexts = rule.onNodeWithTag(io.github.ravindren_sm.openstream.ui.screens.continueFocusId(0))
            .fetchSemanticsNode().config[androidx.compose.ui.semantics.SemanticsProperties.Text]
            .map { it.text }
        assertEquals(2, cwTexts.count { it == "Up next" })
        rule.onNodeWithText("Sunday Football").assertIsDisplayed()
        rule.onNodeWithText("RedZone").assertIsDisplayed()
        rule.onNodeWithText("RedZone").performClick()
        assertEquals("77", openedCustom?.id)
    }

    @Test
    fun liveTvScreen_collapsesDuplicates_filtersHidden_andShowsCustomGroupsAndMiniPlayer() {
        val server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val q = request.path.orEmpty()
                    return when {
                        "handshake" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                        "get_profile" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                        "get_genres" in q -> MockResponse().setResponseCode(200).setBody(
                            """{"js":[{"id":"*","title":"All channels"},{"id":"10","title":"Sports"},{"id":"99","title":"Noisy"}]}"""
                        )
                        "itv" in q -> MockResponse().setResponseCode(200).setBody(
                            """{"js":{"total_items":"2","max_page_items":14,"data":[
                                {"id":"c1","number":"10","name":"ESPN HD","cmd":"ffmpeg http://localhost/10"},
                                {"id":"c2","number":"11","name":"ESPN 4K","cmd":"ffmpeg http://localhost/11"}
                            ]}}"""
                        )
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            start()
        }
        val session = newSession(server)
        try {
            val health = StreamHealthRegistry()
            val liveState = LiveBrowseState(LiveCatalog(session))
            val memory = FocusMemory()
            var miniFocused = false

            rule.setContent {
                OpenStreamTheme {
                    LiveTvScreen(
                        state = liveState,
                        connected = true,
                        memory = memory,
                        onOpenChannel = { _, _ -> },
                        healthRegistry = health,
                        hiddenCategoryIds = setOf("99"),
                        customGroups = listOf(CustomChannelGroupEntity(id = 1L, profileId = 1L, name = "Kids", position = 0)),
                        customGroupMembers = listOf(CustomChannelGroupMemberEntity(1L, "c2", "11", "ESPN 4K", null, null, 0)),
                        miniPlayerActive = true,
                        onFocusMiniPlayer = { miniFocused = true },
                    )
                }
            }

            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithText("2 feeds").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("2 feeds").assertIsDisplayed()
            rule.onNodeWithText("4K").assertIsDisplayed()
            rule.onNodeWithText("Kids").assertIsDisplayed()
            rule.onAllNodesWithText("Noisy").assertCountEquals(0)
            rule.onNodeWithTag(LIVE_MINI_PLAYER_ID).performClick()
            assertTrue(miniFocused)
        } finally {
            session.shutdown()
            server.shutdown()
        }
    }

    @Test
    fun vodBrowseScreen_filtersHiddenCategories() {
        val server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val q = request.path.orEmpty()
                    return when {
                        "handshake" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                        "get_profile" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                        "get_categories" in q -> MockResponse().setResponseCode(200).setBody(
                            """{"js":[{"id":"m1","title":"Action"},{"id":"m99","title":"Noisy Movies"}]}"""
                        )
                        "get_ordered_list" in q -> MockResponse().setResponseCode(200).setBody(
                            """{"js":{"total_items":"0","max_page_items":14,"data":[]}}"""
                        )
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            start()
        }
        val session = newSession(server)
        try {
            val vodState = VodBrowseState(VodCatalog(session), VodKind.MOVIES)
            val memory = FocusMemory()
            rule.setContent {
                OpenStreamTheme {
                    VodBrowseScreen(
                        state = vodState,
                        connected = true,
                        portalUrl = "",
                        memory = memory,
                        onOpen = { _, _ -> },
                        hiddenCategoryIds = setOf("m99"),
                    )
                }
            }
            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithText("Action").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Action").assertIsDisplayed()
            rule.onAllNodesWithText("Noisy Movies").assertCountEquals(0)
        } finally {
            session.shutdown()
            server.shutdown()
        }
    }

    @Test
    fun favoritesScreen_collapsesDuplicates_andMenuRemovesAllFeedsInGroup() {
        val context: Context = RuntimeEnvironment.getApplication()
        val db = Room.inMemoryDatabaseBuilder(context, OpenStreamDb::class.java).allowMainThreadQueries().build()
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.Unconfined)
        try {
            val repo = ProfileRepository(db)
            val favState = runBlocking {
                val profile = repo.create("User", 0, isKids = false)
                val hd = LiveChannel("c1", "10", "ESPN HD", "ffmpeg http://localhost/10")
                val k4 = LiveChannel("c2", "11", "ESPN 4K", "ffmpeg http://localhost/11")
                repo.setFavorite(profile.id, Kinds.CHANNEL, hd.id, hd.name, null, true)
                repo.setFavorite(profile.id, Kinds.CHANNEL, k4.id, k4.name, null, true)
                FavoritesState(repo, { profile.id }, scope).also { it.reload() }
            }

            val health = StreamHealthRegistry()
            var removedFeeds: List<LiveChannel>? = null
            val memory = FocusMemory()
            rule.setContent {
                OpenStreamTheme {
                    FavoritesScreen(
                        favorites = favState,
                        portalUrl = "",
                        memory = memory,
                        onOpenChannel = {},
                        onOpenTitle = {},
                        onRemove = {},
                        healthRegistry = health,
                        onRemoveChannelGroup = { removedFeeds = it },
                    )
                }
            }

            rule.onNodeWithText("2 feeds").assertIsDisplayed()
            rule.onNodeWithText("4K").assertIsDisplayed()
            rule.onNodeWithTag(favChannelFocusId(0)).requestFocus()
            rule.onNodeWithTag(favChannelFocusId(0)).performKeyInput {
                pressKey(Key.Menu)
            }
            assertNotNull(removedFeeds)
            assertEquals(setOf("c1", "c2"), removedFeeds!!.map { it.id }.toSet())
        } finally {
            scope.cancel()
            db.close()
        }
    }
}
