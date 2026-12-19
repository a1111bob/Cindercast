package io.github.ravindren_sm.openstream.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertHeightIsEqualTo
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertIsNotFocused
import androidx.compose.ui.test.assertWidthIsEqualTo
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.openstream.data.ArchiveLinkLookup
import io.github.ravindren_sm.openstream.data.CatchUpPlayback
import io.github.ravindren_sm.openstream.data.LiveMiniPlayerController
import io.github.ravindren_sm.openstream.data.LivePlayback
import io.github.ravindren_sm.openstream.data.MiniPlayerHandle
import io.github.ravindren_sm.openstream.data.MultiViewPane
import io.github.ravindren_sm.openstream.data.MultiViewState
import io.github.ravindren_sm.openstream.data.PagedChannels
import io.github.ravindren_sm.openstream.data.PortalSession
import io.github.ravindren_sm.openstream.data.ResumeStore
import io.github.ravindren_sm.openstream.data.SessionStatus
import io.github.ravindren_sm.openstream.data.SleepTimerController
import io.github.ravindren_sm.openstream.data.SleepTimerPreset
import io.github.ravindren_sm.openstream.data.VodPlayback
import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.HttpProbe
import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.PortalSettings
import io.github.ravindren_sm.openstream.provider.RequestPacer
import io.github.ravindren_sm.openstream.provider.SessionManager
import io.github.ravindren_sm.openstream.provider.StalkerClient
import io.github.ravindren_sm.openstream.provider.StalkerIdentity
import io.github.ravindren_sm.openstream.ui.components.ChannelPreview
import io.github.ravindren_sm.openstream.ui.components.CornerMiniPlayer
import io.github.ravindren_sm.openstream.ui.components.FocusVariant
import io.github.ravindren_sm.openstream.ui.components.MINI_PLAYER_BOX_TAG
import io.github.ravindren_sm.openstream.ui.components.MINI_PLAYER_CLOSE_ID
import io.github.ravindren_sm.openstream.ui.components.MINI_PLAYER_EXPAND_ID
import io.github.ravindren_sm.openstream.ui.components.OsFocusable
import io.github.ravindren_sm.openstream.ui.components.PREVIEW_SETTLE_MILLIS
import io.github.ravindren_sm.openstream.ui.components.SLEEP_TIMER_OVERLAY_TAG
import io.github.ravindren_sm.openstream.ui.components.SleepTimerOverlay
import io.github.ravindren_sm.openstream.ui.components.sleepTimerRowId
import io.github.ravindren_sm.openstream.ui.focus.FocusMemory
import io.github.ravindren_sm.openstream.ui.screens.LivePlayerScreen
import io.github.ravindren_sm.openstream.ui.screens.MULTIVIEW_AUDIO_LEFT_TAG
import io.github.ravindren_sm.openstream.ui.screens.MULTIVIEW_AUDIO_RIGHT_TAG
import io.github.ravindren_sm.openstream.ui.screens.MULTIVIEW_PANE_LEFT_TAG
import io.github.ravindren_sm.openstream.ui.screens.MULTIVIEW_PANE_RIGHT_TAG
import io.github.ravindren_sm.openstream.ui.screens.MULTIVIEW_PICKER_TAG
import io.github.ravindren_sm.openstream.ui.screens.MULTIVIEW_SURFACE_ID
import io.github.ravindren_sm.openstream.ui.screens.MultiViewScreen
import io.github.ravindren_sm.openstream.ui.screens.PLAYER_SURFACE_ID
import io.github.ravindren_sm.openstream.ui.screens.VOD_QUICK_BAR_TAG
import io.github.ravindren_sm.openstream.ui.screens.VOD_SPEED_BADGE_TAG
import io.github.ravindren_sm.openstream.ui.screens.VOD_SPEED_BTN_ID
import io.github.ravindren_sm.openstream.ui.screens.VodPlayerScreen
import io.github.ravindren_sm.openstream.ui.theme.OpenStreamTheme
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
class PlayerFeaturesUiTest {

    @get:Rule
    val rule = createComposeRule()

    private val servers = mutableListOf<MockWebServer>()
    private val sessions = mutableListOf<PortalSession>()

    @After fun tearDown() {
        sessions.forEach { it.shutdown() }
        servers.forEach { runCatching { it.shutdown() } }
    }

    private fun fakeSession(createLinkCount: AtomicInteger? = null): PortalSession {
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                return when (url.queryParameter("action")) {
                    "handshake" -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                    "get_profile" -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                    "create_link" -> {
                        createLinkCount?.incrementAndGet()
                        MockResponse().setResponseCode(200).setBody("""{"js":{"cmd":"ffmpeg http://127.0.0.1:9999/stream.m3u8","error":""}}""")
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        servers += server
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

    @Test fun `CornerMiniPlayer has 352x198 16to9 dimensions and isolates focus from D-pad Down and Right`() {
        val memory = FocusMemory()
        val controller = LiveMiniPlayerController()
        val ch = LiveChannel("10", "10", "News One HD", "ffmpeg http://127.0.0.1/10")
        val handle = object : MiniPlayerHandle {
            override fun play() {}
            override fun pause() {}
            override fun setMuted(muted: Boolean) {}
            override fun release() {}
        }
        controller.startOrUpdate(ch, listOf(ch), 0, "http://127.0.0.1/10.m3u8", handle = handle)

        var expanded = false
        var closed = false

        rule.setContent {
            OpenStreamTheme {
                LaunchedEffect(Unit) {
                    withFrameNanos { }
                    memory.tryFocus("nav-top")
                }
                Box(Modifier.fillMaxSize()) {
                    Column(Modifier.align(Alignment.TopStart).padding(48.dp)) {
                        OsFocusable(id = "nav-top", memory = memory, variant = FocusVariant.TAB) { _ ->
                            Text("Top Nav")
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            OsFocusable(id = "grid-item", memory = memory, variant = FocusVariant.ROW) { _ ->
                                Text("Grid Row")
                            }
                        }
                    }
                    CornerMiniPlayer(
                        controller = controller,
                        memory = memory,
                        onExpand = { expanded = true },
                        onClose = { closed = true; controller.stop() },
                        onExitFocus = { memory.tryFocus("grid-item") },
                        modifier = Modifier.align(Alignment.BottomEnd).padding(48.dp),
                    )
                }
            }
        }

        rule.onNodeWithTag(MINI_PLAYER_BOX_TAG)
            .assertIsDisplayed()
            .assertWidthIsEqualTo(352.dp)
            .assertHeightIsEqualTo(198.dp)

        // Down from nav-top lands on grid-item; Right from grid-item must NOT jump into CornerMiniPlayer.
        rule.onNodeWithTag("nav-top").assertIsFocused()
        rule.onNodeWithTag("nav-top").performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag("grid-item").assertIsFocused()
        rule.onNodeWithTag("grid-item").performKeyInput { pressKey(Key.DirectionRight) }
        rule.onNodeWithTag(MINI_PLAYER_EXPAND_ID).assertIsNotFocused()
        rule.onNodeWithTag(MINI_PLAYER_CLOSE_ID).assertIsNotFocused()

        // Explicit entry via FocusMemory focuses Full screen, and Select triggers onExpand.
        rule.runOnUiThread { assertTrue(memory.tryFocus(MINI_PLAYER_EXPAND_ID)) }
        rule.onNodeWithTag(MINI_PLAYER_EXPAND_ID).assertIsFocused()
        rule.onNodeWithTag(MINI_PLAYER_EXPAND_ID).performKeyInput { pressKey(Key.DirectionCenter) }
        assertTrue(expanded)

        // Move Right inside focusGroup to Close, and Select triggers onClose.
        rule.onNodeWithTag(MINI_PLAYER_EXPAND_ID).performKeyInput { pressKey(Key.DirectionRight) }
        rule.onNodeWithTag(MINI_PLAYER_CLOSE_ID).assertIsFocused()
        rule.onNodeWithTag(MINI_PLAYER_CLOSE_ID).performKeyInput { pressKey(Key.Enter) }
        assertTrue(closed)
        assertFalse(controller.isActive)
    }

    @Test fun `MultiViewScreen enforces 2-up layout, switches audio with Left Right, and opens channel picker`() {
        val memory = FocusMemory()
        val session = fakeSession()
        val playback = LivePlayback(session)
        val c1 = LiveChannel("1", "1", "Sports 1", "ffmpeg http://127.0.0.1/1")
        val c2 = LiveChannel("2", "2", "Sports 2", "ffmpeg http://127.0.0.1/2")
        val c3 = LiveChannel("3", "3", "News 3", "ffmpeg http://127.0.0.1/3")
        val mvState = MultiViewState(c1, c2)

        rule.setContent {
            OpenStreamTheme {
                MultiViewScreen(
                    initialLeft = c1,
                    initialRight = c2,
                    channels = listOf(c1, c2, c3),
                    playback = playback,
                    memory = memory,
                    state = mvState,
                )
            }
        }

        rule.onNodeWithTag(MULTIVIEW_PANE_LEFT_TAG).assertIsDisplayed()
        rule.onNodeWithTag(MULTIVIEW_PANE_RIGHT_TAG).assertIsDisplayed()
        assertEquals(MultiViewPane.LEFT, mvState.activeAudio)

        // Wait for initial surface focus, then press DirectionRight to move audio to RIGHT pane.
        rule.waitUntil(3_000) { memory.focusedId == MULTIVIEW_SURFACE_ID }
        rule.onNodeWithTag(MULTIVIEW_AUDIO_LEFT_TAG).assertIsDisplayed()
        rule.onNodeWithTag(MULTIVIEW_AUDIO_RIGHT_TAG).assertIsDisplayed()

        rule.onNodeWithText("Multi-view (2-up)").assertIsDisplayed()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionRight) }
        rule.waitForIdle()
        assertEquals(MultiViewPane.RIGHT, mvState.activeAudio)

        rule.onRoot().performKeyInput { pressKey(Key.DirectionLeft) }
        rule.waitForIdle()
        assertEquals(MultiViewPane.LEFT, mvState.activeAudio)

        // Pressing Menu opens the in-screen channel picker.
        rule.onRoot().performKeyInput { pressKey(Key.Menu) }
        rule.onNodeWithTag(MULTIVIEW_PICKER_TAG).assertIsDisplayed()
        rule.onNodeWithText("Choose channel for Left pane").assertIsDisplayed()
    }

    @Test fun `SleepTimerOverlay selects 30 min preset and closes`() {
        val memory = FocusMemory()
        val controller = SleepTimerController()
        var closed = false

        rule.setContent {
            OpenStreamTheme {
                SleepTimerOverlay(
                    controller = controller,
                    memory = memory,
                    onClose = { closed = true },
                )
            }
        }

        rule.onNodeWithTag(SLEEP_TIMER_OVERLAY_TAG).assertIsDisplayed()
        rule.onNodeWithTag(sleepTimerRowId(SleepTimerPreset.M30)).assertIsDisplayed()
        rule.onNodeWithTag(sleepTimerRowId(SleepTimerPreset.M60)).assertIsDisplayed()
        rule.onNodeWithTag(sleepTimerRowId(SleepTimerPreset.M90)).assertIsDisplayed()

        rule.waitUntil(3_000) { memory.focusedId == sleepTimerRowId(SleepTimerPreset.OFF) }
        rule.onNodeWithTag(sleepTimerRowId(SleepTimerPreset.OFF)).performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag(sleepTimerRowId(SleepTimerPreset.M30)).assertIsFocused()
        rule.onNodeWithTag(sleepTimerRowId(SleepTimerPreset.M30)).performKeyInput { pressKey(Key.DirectionCenter) }
        assertEquals(SleepTimerPreset.M30, controller.preset)
        assertTrue(closed)
    }

    @Test fun `VodPlayerScreen plays CATCHUP via CatchUpPlayback without writing resume and shows 1_25x speed badge`() {
        val memory = FocusMemory()
        val session = fakeSession()
        val vodPlayback = VodPlayback(session)
        var resolvedCmd: String? = null
        val catchUp = CatchUpPlayback { cmd, storage ->
            resolvedCmd = "$cmd@$storage"
            ArchiveLinkLookup.Answered(ok = true, url = "http://127.0.0.1:9999/archive.m3u8")
        }
        val putCalls = AtomicInteger(0)
        val clearCalls = AtomicInteger(0)
        val resume = object : ResumeStore {
            override fun get(id: String): Long? = null
            override fun put(id: String, positionMillis: Long) { putCalls.incrementAndGet() }
            override fun clear(id: String) { clearCalls.incrementAndGet() }
        }
        val ch = LiveChannel("77", "77", "Classic TV", "ffmpeg http://127.0.0.1/77", tvArchive = true, tvArchiveDurationHours = 24)
        val prog = EpgProgramme("Yesterday Show", null, null, 1_700_000_000, 1_700_003_600, id = "prog77", markArchive = true, archiveCmd = "arc77")
        val target = CatchUpPlayback.playTarget(ch, prog)!!

        rule.setContent {
            OpenStreamTheme {
                VodPlayerScreen(
                    target = target,
                    playback = vodPlayback,
                    resume = resume,
                    memory = memory,
                    portalUrl = "http://127.0.0.1/",
                    catchUpPlayback = catchUp,
                )
            }
        }

        rule.waitUntil(3_000) { resolvedCmd == "arc77@0" }
        assertEquals(0, putCalls.get())
        assertEquals(0, clearCalls.get())

        // Down opens the VOD QuickBar, Select on Speed cycles 1.0x -> 1.25x and shows "1.25x" OSD badge.
        rule.waitUntil(3_000) { memory.focusedId == PLAYER_SURFACE_ID }
        rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }
        rule.onNodeWithTag(VOD_QUICK_BAR_TAG).assertIsDisplayed()
        rule.waitUntil(3_000) { memory.focusedId == VOD_SPEED_BTN_ID }
        rule.onNodeWithTag(VOD_SPEED_BTN_ID).performKeyInput { pressKey(Key.DirectionCenter) }
        rule.onNodeWithTag(VOD_SPEED_BADGE_TAG).assertIsDisplayed()
        rule.onNodeWithText("1.25x").assertIsDisplayed()
    }

    @Test fun `LivePlayerScreen restores mini-player without redundant create_link and ChannelPreview suppresses when miniPlayerActive`() {
        val createLinks = AtomicInteger(0)
        val session = fakeSession(createLinkCount = createLinks)
        val playback = LivePlayback(session)
        val memory = FocusMemory()
        val ch = LiveChannel("5", "5", "Sports 5", "ffmpeg http://127.0.0.1/5")

        // Pre-populate mini-player as if LivePlayerScreen had minimized earlier.
        val miniPlayer = LiveMiniPlayerController()
        val handle = object : MiniPlayerHandle {
            override fun play() {}
            override fun pause() {}
            override fun setMuted(muted: Boolean) {}
            override fun release() {}
        }
        miniPlayer.startOrUpdate(
            channel = ch,
            channels = listOf(ch),
            index = 0,
            streamUrl = "http://127.0.0.1:9999/already-live.m3u8",
            handle = handle,
        )

        var showPreviewOnly by mutableStateOf(false)
        rule.setContent {
            OpenStreamTheme {
                if (!showPreviewOnly) {
                    LivePlayerScreen(
                        channels = PagedChannels.fixed(listOf(ch)),
                        startIndex = 0,
                        playback = playback,
                        memory = memory,
                        onChannelChanged = {},
                        miniPlayer = miniPlayer,
                    )
                } else {
                    ChannelPreview(
                        channel = ch,
                        playback = playback,
                        miniPlayerActive = true,
                    )
                }
            }
        }

        rule.waitUntil(3_000) { !miniPlayer.isActive }
        rule.waitForIdle()
        // Restoring from mini-player issued ZERO create_link requests!
        assertEquals(0, createLinks.get())

        // Switch to ChannelPreview with miniPlayerActive = true: even after PREVIEW_SETTLE_MILLIS, 0 create_link requests!
        showPreviewOnly = true
        rule.mainClock.advanceTimeBy(PREVIEW_SETTLE_MILLIS + 500L)
        rule.waitForIdle()
        assertEquals(0, createLinks.get())
        rule.onNodeWithText("Mini-player is playing").assertIsDisplayed()
    }
}
