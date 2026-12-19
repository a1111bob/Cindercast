package io.github.ravindren_sm.openstream.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.ravindren_sm.openstream.data.ArchiveLinkLookup
import io.github.ravindren_sm.openstream.data.CatchUpPlayback
import io.github.ravindren_sm.openstream.data.LiveCatalog
import io.github.ravindren_sm.openstream.data.LiveMiniPlayerController
import io.github.ravindren_sm.openstream.data.LivePlayback
import io.github.ravindren_sm.openstream.data.MiniPlayerHandle
import io.github.ravindren_sm.openstream.data.PagedChannels
import io.github.ravindren_sm.openstream.data.PortalSession
import io.github.ravindren_sm.openstream.data.ResumeStore
import io.github.ravindren_sm.openstream.data.SessionStatus
import io.github.ravindren_sm.openstream.data.VodPlayback
import io.github.ravindren_sm.openstream.profiles.FavoritesState
import io.github.ravindren_sm.openstream.profiles.Kinds
import io.github.ravindren_sm.openstream.profiles.ProfileRepository
import io.github.ravindren_sm.openstream.profiles.RoomHistoryRecorder
import io.github.ravindren_sm.openstream.profiles.db.OpenStreamDb
import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.HttpProbe
import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.PortalSettings
import io.github.ravindren_sm.openstream.provider.RequestPacer
import io.github.ravindren_sm.openstream.provider.SessionManager
import io.github.ravindren_sm.openstream.provider.StalkerClient
import io.github.ravindren_sm.openstream.provider.StalkerIdentity
import io.github.ravindren_sm.openstream.ui.focus.FocusMemory
import io.github.ravindren_sm.openstream.ui.screens.LiveBrowseState
import io.github.ravindren_sm.openstream.ui.screens.LivePlayerScreen
import io.github.ravindren_sm.openstream.ui.screens.LiveTvScreen
import io.github.ravindren_sm.openstream.ui.screens.PLAYER_SURFACE_ID
import io.github.ravindren_sm.openstream.ui.screens.VodPlayerScreen
import io.github.ravindren_sm.openstream.ui.screens.channelFocusId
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
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.CopyOnWriteArrayList

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
class ChallengerR1R2UiTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: OpenStreamDb
    private lateinit var repo: ProfileRepository
    private val servers = mutableListOf<MockWebServer>()
    private val sessions = mutableListOf<PortalSession>()

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, OpenStreamDb::class.java)
            .allowMainThreadQueries()
            .build()
        repo = ProfileRepository(db, nowMillis = { 1_700_000_000_000L })
    }

    @After
    fun tearDown() {
        sessions.forEach { it.shutdown() }
        servers.forEach { runCatching { it.shutdown() } }
        db.close()
    }

    private fun startPortal(handler: (RecordedRequest) -> MockResponse): PortalSession {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val action = request.requestUrl?.queryParameter("action")
                return when (action) {
                    "handshake" -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                    "get_profile" -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                    else -> handler(request)
                }
            }
        }
        server.start()
        servers += server
        val portalUrl = server.url("/stalker_portal/c/").toString()
        val session = PortalSession(newManager = { s ->
            SessionManager(
                StalkerClient(
                    s.portalUrl,
                    s.mac,
                    HttpProbe(RequestPacer(0L), 1_000_000),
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

    @Test
    fun `VodPlayerScreen CATCHUP never writes Continue Watching or overwrites existing resume`() {
        val profile = runBlocking { repo.create("Alex", 0, isKids = false) }
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.Unconfined)
        val recorder = RoomHistoryRecorder(repo, { profile.id }, scope)
        val existingResume = mutableMapOf("m:99" to 555_000L)
        val resume = object : ResumeStore {
            override fun get(id: String): Long? = existingResume[id]
            override fun put(id: String, positionMillis: Long) { existingResume[id] = positionMillis }
            override fun clear(id: String) { existingResume.remove(id) }
        }
        val session = startPortal { MockResponse().setResponseCode(404) }
        val ch = LiveChannel("10", "10", "News", "ffmpeg http://127.0.0.1/10", tvArchive = true, tvArchiveDurationHours = 24)
        val prog = EpgProgramme("Evening News", null, null, 1_700_000_000, 1_700_003_600, id = "arc10", markArchive = true, archiveCmd = "arc10")
        val target = CatchUpPlayback.playTarget(ch, prog)!!
        val catchUp = CatchUpPlayback { _, _ -> ArchiveLinkLookup.Answered(true, "http://127.0.0.1:9999/arc.m3u8") }
        var showPlayer by mutableStateOf(true)

        try {
            rule.setContent {
                OpenStreamTheme {
                    if (showPlayer) {
                        VodPlayerScreen(
                            target = target,
                            playback = VodPlayback(session),
                            resume = resume,
                            memory = FocusMemory(),
                            portalUrl = "http://127.0.0.1/",
                            history = recorder,
                            catchUpPlayback = catchUp,
                        )
                    }
                }
            }
            rule.waitForIdle()
            // Dispose VodPlayerScreen (triggers onDispose -> savePosition()).
            showPlayer = false
            rule.waitForIdle()
            runBlocking { job.children.toList().forEach { it.join() } }

            assertEquals(555_000L, existingResume["m:99"])
            assertEquals(1, existingResume.size)
            runBlocking {
                assertTrue(repo.continueWatching(profile.id).isEmpty())
                assertTrue(repo.recentlyWatched(profile.id).isEmpty())
            }
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `LivePlayerScreen with invalid startIndex does not steal active miniPlayer`() {
        val session = startPortal { MockResponse().setResponseCode(404) }
        val miniPlayer = LiveMiniPlayerController()
        val ch = LiveChannel("1", "1", "One", "ffmpeg http://127.0.0.1/1")
        var released = false
        val handle = object : MiniPlayerHandle {
            override fun play() {}
            override fun pause() {}
            override fun setMuted(muted: Boolean) {}
            override fun release() { released = true }
        }
        miniPlayer.startOrUpdate(ch, listOf(ch), 0, "http://127.0.0.1/live.m3u8", handle = handle)

        rule.setContent {
            OpenStreamTheme {
                LivePlayerScreen(
                    channels = PagedChannels.fixed(emptyList()),
                    startIndex = -1,
                    playback = LivePlayback(session),
                    memory = FocusMemory(),
                    onChannelChanged = {},
                    miniPlayer = miniPlayer,
                )
            }
        }
        rule.waitForIdle()
        // Opening LivePlayerScreen with no target channel must stop miniPlayer cleanly rather than claiming it.
        assertFalse(miniPlayer.isActive)
        assertTrue("Expected mini-player handle to be released instead of stolen for a missing channel", released)
    }

    @Test
    fun `LivePlayerScreen minimizes fallback channel and expands without re-calling create_link`() {
        val linkRequests = CopyOnWriteArrayList<String>()
        val ch4k = LiveChannel("10", "10", "ESPN 4K", "ffmpeg http://127.0.0.1/10")
        val chHd = LiveChannel("11", "11", "ESPN HD", "ffmpeg http://127.0.0.1/11")

        val session = startPortal { req ->
            val url = req.requestUrl!!
            if (url.queryParameter("action") == "create_link") {
                val cmd = url.queryParameter("cmd").orEmpty()
                linkRequests += cmd
                if (cmd.contains("/10")) {
                    MockResponse().setResponseCode(200).setBody("""{"js":{"cmd":"","error":"nothing_to_play"}}""")
                } else {
                    MockResponse().setResponseCode(200).setBody("""{"js":{"cmd":"ffmpeg http://127.0.0.1:9999/espn_hd.m3u8","error":""}}""")
                }
            } else {
                MockResponse().setResponseCode(404)
            }
        }

        val miniPlayer = LiveMiniPlayerController()
        var mode by mutableStateOf("PLAYER")
        var expandList: List<LiveChannel> = emptyList()
        var expandIdx = 0

        rule.setContent {
            OpenStreamTheme {
                if (mode == "PLAYER") {
                    LivePlayerScreen(
                        channels = PagedChannels.fixed(listOf(ch4k)),
                        startIndex = 0,
                        playback = LivePlayback(session),
                        memory = FocusMemory(),
                        onChannelChanged = {},
                        miniPlayer = miniPlayer,
                        onMinimizeToMiniPlayer = { mode = "MINIMIZED" },
                        fallbackCandidates = listOf(ch4k, chHd),
                    )
                } else if (mode == "EXPANDED") {
                    LivePlayerScreen(
                        channels = PagedChannels.fixed(expandList),
                        startIndex = expandIdx,
                        playback = LivePlayback(session),
                        memory = FocusMemory(),
                        onChannelChanged = {},
                        miniPlayer = miniPlayer,
                    )
                }
            }
        }

        // Wait until fallback switches to ESPN HD (chHd).
        rule.waitUntil(5_000) { linkRequests.any { it.contains("/11") } }
        val requestsBeforeMinimize = linkRequests.size

        // Minimize via Key.N
        rule.waitUntil(3_000) { rule.onAllNodesWithText("ESPN HD", substring = true).fetchSemanticsNodes().isNotEmpty() }
        rule.onRoot().performKeyInput { pressKey(Key.N) }
        rule.waitUntil(3_000) { mode == "MINIMIZED" && miniPlayer.isActive }
        assertEquals("11", miniPlayer.activeChannel?.id)

        // Expand back exactly as AppShell's CornerMiniPlayer.onExpand does
        expandList = miniPlayer.sourceChannels.ifEmpty { listOfNotNull(miniPlayer.activeChannel) }
        expandIdx = miniPlayer.sourceIndex.takeIf { it in expandList.indices } ?: 0
        mode = "EXPANDED"
        rule.waitUntil(3_000) { !miniPlayer.isActive }

        // Must hand off existing player without calling create_link again!
        assertEquals(
            "Expanding mini-player after fallback must reuse running stream without extra create_link calls (requests: $linkRequests)",
            requestsBeforeMinimize,
            linkRequests.size,
        )
    }

    @Test
    fun `LivePlayerScreen does not leak ESPN fallbackCandidates when zapping to CNN`() {
        val linkRequests = CopyOnWriteArrayList<String>()
        val espn4k = LiveChannel("10", "10", "ESPN 4K", "ffmpeg http://127.0.0.1/espn4k")
        val espnFhd = LiveChannel("11", "11", "ESPN FHD", "ffmpeg http://127.0.0.1/espnfhd")
        val cnn4k = LiveChannel("20", "20", "CNN 4K", "ffmpeg http://127.0.0.1/cnn4k")

        val session = startPortal { req ->
            val url = req.requestUrl!!
            if (url.queryParameter("action") == "create_link") {
                val cmd = url.queryParameter("cmd").orEmpty()
                linkRequests += cmd
                if (cmd.contains("cnn4k")) {
                    MockResponse().setResponseCode(200).setBody("""{"js":{"cmd":"","error":"nothing_to_play"}}""")
                } else {
                    MockResponse().setResponseCode(200).setBody("""{"js":{"cmd":"ffmpeg http://127.0.0.1:9999/ok.m3u8","error":""}}""")
                }
            } else {
                MockResponse().setResponseCode(404)
            }
        }

        val memory = FocusMemory()
        rule.setContent {
            OpenStreamTheme {
                LivePlayerScreen(
                    channels = PagedChannels.fixed(listOf(espn4k, cnn4k)),
                    startIndex = 0,
                    playback = LivePlayback(session),
                    memory = memory,
                    onChannelChanged = {},
                    fallbackCandidates = listOf(espn4k, espnFhd),
                )
            }
        }

        rule.waitUntil(3_000) { linkRequests.any { it.contains("espn4k") } }
        rule.waitUntil(3_000) { memory.focusedId == PLAYER_SURFACE_ID }

        // Zap to CNN 4K (index 1). CNN 4K fails; it must fail on CNN rather than falling back to ESPN!
        rule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }
        rule.waitUntil(5_000) { linkRequests.any { it.contains("cnn4k") } }
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("Select to try again").fetchSemanticsNodes().isNotEmpty() ||
                linkRequests.count { it.contains("espn") } > 1
        }

        assertEquals(
            "Zapping to CNN 4K must not fall back to ESPN feeds from previous channel's fallbackCandidates ($linkRequests)",
            1,
            linkRequests.count { it.contains("espn") },
        )
    }

    @Test
    fun `FavoritesState removeChannelGroup removes all feeds and LiveTvScreen Menu removes all feeds of collapsed group`() {
        val profile = runBlocking { repo.create("User", 0, isKids = false) }
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.Unconfined)
        val favs = FavoritesState(repo, { profile.id }, scope)

        val espnHd = LiveChannel("2", "11", "ESPN HD", "ffmpeg http://127.0.0.1/2")
        val espn4k = LiveChannel("4", "13", "ESPN 4K", "ffmpeg http://127.0.0.1/4")
        val espnFhd = LiveChannel("3", "12", "ESPN FHD", "ffmpeg http://127.0.0.1/3")

        try {
            // Favorite all 3 feeds directly, then remove via FavoritesState.removeChannelGroup.
            runBlocking {
                repo.setFavorite(profile.id, Kinds.CHANNEL, espnHd.id, espnHd.name, null, true)
                repo.setFavorite(profile.id, Kinds.CHANNEL, espn4k.id, espn4k.name, null, true)
                repo.setFavorite(profile.id, Kinds.CHANNEL, espnFhd.id, espnFhd.name, null, true)
                favs.reload()
            }
            assertEquals(1, favs.channelGroups().size)
            favs.removeChannelGroup(listOf(espn4k, espnFhd, espnHd))
            runBlocking { job.children.toList().forEach { it.join() } }
            assertTrue(favs.channelGroups().isEmpty())
            assertFalse(favs.isChannel(espnHd))
            assertFalse(favs.isChannel(espn4k))
            assertFalse(favs.isChannel(espnFhd))

            // Now favorite ONLY espnHd ("2") while LiveTvScreen displays collapsed ESPN (best = espn4k "4").
            runBlocking {
                repo.setFavorite(profile.id, Kinds.CHANNEL, espnHd.id, espnHd.name, null, true)
                favs.reload()
            }
            val session = startPortal { req ->
                val url = req.requestUrl!!
                when (url.queryParameter("action")) {
                    "get_genres" -> MockResponse().setResponseCode(200).setBody("""{"js":[{"id":"*","title":"All"}]}""")
                    "get_ordered_list" -> MockResponse().setResponseCode(200).setBody(
                        """{"js":{"total_items":"2","max_page_items":14,"data":[
                            {"id":"2","number":"11","name":"ESPN HD","cmd":"ffmpeg http://127.0.0.1/2"},
                            {"id":"4","number":"13","name":"ESPN 4K","cmd":"ffmpeg http://127.0.0.1/4"}
                        ]}}"""
                    )
                    else -> MockResponse().setResponseCode(200).setBody("""{"js":[]}""")
                }
            }
            val browseState = LiveBrowseState(LiveCatalog(session))
            val memory = FocusMemory()
            rule.setContent {
                OpenStreamTheme {
                    LiveTvScreen(
                        state = browseState,
                        connected = true,
                        memory = memory,
                        onOpenChannel = { _, _ -> },
                        isFavorite = favs::isChannel,
                        onToggleFavorite = favs::toggleChannel,
                    )
                }
            }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithTag(channelFocusId(0)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.waitForIdle()
            rule.onNodeWithTag(channelFocusId(0)).requestFocus()
            rule.waitForIdle()
            rule.onNodeWithTag(channelFocusId(0)).performKeyInput { pressKey(Key.Menu) }
            rule.waitUntil(5_000) {
                rule.onAllNodesWithText("Remove from favorites").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Remove from favorites").performClick()
            rule.waitForIdle()
            runBlocking { job.children.toList().forEach { it.join() } }

            // Removing the collapsed group from favorites must remove espnHd ("2") and NOT add espn4k ("4").
            assertFalse("espnHd should be removed from favorites", favs.isChannel(espnHd))
            assertFalse("espn4k should not be added when removing group from favorites", favs.isChannel(espn4k))
        } finally {
            scope.cancel()
        }
    }
}
