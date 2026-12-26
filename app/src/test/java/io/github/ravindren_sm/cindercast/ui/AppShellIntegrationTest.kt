package io.github.ravindren_sm.cindercast.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.ravindren_sm.cindercast.data.BackupStorage
import io.github.ravindren_sm.cindercast.data.CompanionServer
import io.github.ravindren_sm.cindercast.data.CompanionStatus
import io.github.ravindren_sm.cindercast.data.InstallLaunchResult
import io.github.ravindren_sm.cindercast.data.LiveMiniPlayerController
import io.github.ravindren_sm.cindercast.data.MiniPlayerHandle
import io.github.ravindren_sm.cindercast.data.PortalSession
import io.github.ravindren_sm.cindercast.data.SessionStatus
import io.github.ravindren_sm.cindercast.data.SettingsStore
import io.github.ravindren_sm.cindercast.data.TestResult
import io.github.ravindren_sm.cindercast.data.UpdateChecker
import io.github.ravindren_sm.cindercast.data.tmdb.TmdbKeyStore
import io.github.ravindren_sm.cindercast.nav.Route
import io.github.ravindren_sm.cindercast.nav.tabFocusId
import io.github.ravindren_sm.cindercast.profiles.Kinds
import io.github.ravindren_sm.cindercast.profiles.ProfileRepository
import io.github.ravindren_sm.cindercast.profiles.db.CatalogTitleEntity
import io.github.ravindren_sm.cindercast.profiles.db.HiddenCategoryEntity
import io.github.ravindren_sm.cindercast.profiles.db.IndexProgressEntity
import io.github.ravindren_sm.cindercast.profiles.db.CindercastDb
import io.github.ravindren_sm.cindercast.profiles.db.SportsReminderEntity
import io.github.ravindren_sm.cindercast.provider.AesGcmBox
import io.github.ravindren_sm.cindercast.provider.HttpProbe
import io.github.ravindren_sm.cindercast.provider.LiveChannel
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import io.github.ravindren_sm.cindercast.provider.RequestPacer
import io.github.ravindren_sm.cindercast.provider.SessionManager
import io.github.ravindren_sm.cindercast.provider.StalkerClient
import io.github.ravindren_sm.cindercast.provider.StalkerIdentity
import io.github.ravindren_sm.cindercast.ui.components.MINI_PLAYER_BOX_TAG
import io.github.ravindren_sm.cindercast.ui.components.MINI_PLAYER_CLOSE_ID
import io.github.ravindren_sm.cindercast.ui.components.MINI_PLAYER_EXPAND_ID
import io.github.ravindren_sm.cindercast.ui.components.REMINDER_DISMISS_ID
import io.github.ravindren_sm.cindercast.ui.components.REMINDER_SWITCH_ID
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.screens.MULTIVIEW_PANE_LEFT_TAG
import io.github.ravindren_sm.cindercast.ui.screens.PLAYER_SURFACE_ID
import io.github.ravindren_sm.cindercast.ui.screens.SEARCH_GO_ID
import io.github.ravindren_sm.cindercast.ui.screens.SEARCH_INPUT_ID
import io.github.ravindren_sm.cindercast.ui.screens.SettingsModel
import io.github.ravindren_sm.cindercast.ui.screens.SettingsScreen
import io.github.ravindren_sm.cindercast.ui.screens.channelFocusId
import io.github.ravindren_sm.cindercast.ui.theme.CindercastTheme
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
@OptIn(ExperimentalTestApi::class)
class AppShellIntegrationTest {

    @get:Rule
    val rule = createComposeRule()

    private lateinit var context: Context
    private lateinit var db: CindercastDb
    private lateinit var repo: ProfileRepository
    private lateinit var box: AesGcmBox
    private lateinit var store: SettingsStore

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        clearAppPrefs()
        db = Room.inMemoryDatabaseBuilder(context, CindercastDb::class.java)
            .allowMainThreadQueries()
            .build()
        repo = ProfileRepository(db, nowMillis = { 1_700_000_000_000L })
        box = AesGcmBox(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())
        val settingsFile = File(context.cacheDir, "integration_settings_${System.nanoTime()}.bin")
        store = SettingsStore(settingsFile, box)
        val valid = (PortalSettings.validate("http://portal.example.test/c/", "00:1A:79:00:00:01") as PortalSettings.Result.Valid).settings
        store.save(valid)
        File(context.filesDir, "tag-key.bin").delete()
        BackupStorage(context).appBackupsDir().deleteRecursively()
    }

    @After
    fun tearDown() {
        // The in-memory database is left to the garbage collector: the rule stops the app only after this method, so closing it
        // here could break a read the app was still finishing.
        clearAppPrefs()
    }

    private fun clearAppPrefs() {
        listOf("browse", "profiles", "updates", "search", "saved_searches", "player_prefs", "player")
            .forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
    }

    private fun newSession(server: MockWebServer): PortalSession {
        val session = PortalSession(
            newManager = { s -> SessionManager(StalkerClient(s.portalUrl, s.mac, HttpProbe(RequestPacer(0)), StalkerIdentity.HONEST)) },
            intervalMillis = 60_000,
        )
        val settings = (PortalSettings.validate(server.url("/stalker_portal/c/").toString(), "00:1A:79:00:00:01") as PortalSettings.Result.Valid).settings
        store.save(settings)
        session.configure(settings)
        session.onForeground()
        val deadline = System.nanoTime() + 5_000_000_000L
        while (session.status !is SessionStatus.Ready && System.nanoTime() < deadline) {
            Thread.sleep(10)
        }
        return session
    }

    private fun idleSession(): PortalSession = PortalSession(
        newManager = { s -> SessionManager(StalkerClient(s.portalUrl, s.mac, HttpProbe(RequestPacer(0)), StalkerIdentity.HONEST)) },
        intervalMillis = 60_000,
    )

    private class FakeMiniHandle : MiniPlayerHandle {
        var playCalls = 0
        var pauseCalls = 0
        var mutedFlag = false
        var released = false
        override fun play() { playCalls++ }
        override fun pause() { pauseCalls++ }
        override fun setMuted(muted: Boolean) { mutedFlag = muted }
        override fun release() { released = true }
    }

    @Test
    fun settingsScreen_hiddenCategories_displaysAndUnhides() {
        var hidden by mutableStateOf(
            listOf(
                HiddenCategoryEntity(1L, "LIVE", "99", "Noisy Channels"),
                HiddenCategoryEntity(1L, "MOVIES", "42", "Old Clips"),
            ),
        )
        val memory = FocusMemory()

        rule.setContent {
            CindercastTheme {
                SettingsScreen(
                    memory = memory,
                    model = SettingsModel(
                        portalStatus = "Connected",
                        index = io.github.ravindren_sm.cindercast.data.IndexStatus.OFF,
                        defaultFilters = null,
                        autoPlayNext = true,
                        posterCacheMb = 0,
                        version = "0.1.3",
                        onChangePortal = {},
                        onBuildIndex = {},
                        onPauseIndex = {},
                        onClearIndex = {},
                        onClearDefaultFilters = {},
                        onClearRecentSearches = {},
                        onClearHistory = {},
                        onClearFavorites = {},
                        onToggleAutoPlay = {},
                        onClearPosterCache = {},
                        contentPolicy = io.github.ravindren_sm.cindercast.data.ContentPolicy(),
                        onSetMinRating = {},
                        onToggleHideUnrated = {},
                        orderByStats = true,
                        statsSummary = "Nothing yet",
                        onToggleOrderByStats = {},
                        onResetStats = {},
                        applyDefaultsEverywhere = false,
                        defaultsSummary = "None",
                        onToggleApplyDefaults = {},
                        profileSummary = "Family (Adult)",
                        onSwitchProfile = {},
                        onManageProfiles = {},
                        tagStatus = io.github.ravindren_sm.cindercast.data.tmdb.TaggerStatus(false, false, io.github.ravindren_sm.cindercast.data.tmdb.TaggerCounts(0, 0, 0), null),
                        onSetTagKey = {},
                        onToggleTagging = {},
                        onClearTags = {},
                        imdbWithId = 0,
                        imdbScored = 0,
                        imdbBusy = false,
                        imdbMessage = null,
                        onDownloadImdb = {},
                        onClearImdb = {},
                        hiddenCategories = hidden,
                        onUnhideCategory = { cat -> hidden = hidden.filterNot { it.kind == cat.kind && it.categoryId == cat.categoryId } },
                    ),
                )
            }
        }

        rule.onNodeWithText("Hidden Categories").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Noisy Channels").assertIsDisplayed()
        rule.onNodeWithText("Old Clips").assertIsDisplayed()

        rule.onAllNodesWithText("Unhide")[0].performClick()
        rule.waitForIdle()

        rule.onAllNodesWithText("Noisy Channels").assertCountEquals(0)
        rule.onNodeWithText("Old Clips").assertIsDisplayed()
    }

    @Test
    fun appShell_installUpdate_downloadsApkAndLaunchesInstaller() {
        val apkBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04) + "fake-apk-payload".toByteArray()
        val shaHex = MessageDigest.getInstance("SHA-256").digest(apkBytes).joinToString("") { "%02x".format(it) }

        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                return when {
                    p.endsWith("/releases/latest") -> MockResponse().setResponseCode(200).setBody(
                        """{
                            "tag_name": "v0.9.9",
                            "html_url": "${server.url("/releases/tag/v0.9.9")}",
                            "assets": [
                                {
                                    "name": "Cindercast-v0.9.9.apk",
                                    "browser_download_url": "${server.url("/download/Cindercast-v0.9.9.apk")}",
                                    "size": ${apkBytes.size},
                                    "digest": "sha256:$shaHex"
                                }
                            ]
                        }""",
                    )
                    p.endsWith("/download/Cindercast-v0.9.9.apk") -> MockResponse()
                        .setResponseCode(200)
                        .setBody(Buffer().write(apkBytes))
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val session = idleSession()
        try {
            val checker = UpdateChecker(
                prefs = context.getSharedPreferences("updates", Context.MODE_PRIVATE),
                currentVersion = "0.1.3",
                apiUrl = server.url("/releases/latest").toString(),
                requireHttps = false,
            )
            var installedFile: File? = null
            val installLatch = CountDownLatch(1)

            rule.setContent {
                CindercastTheme {
                    AppShell(
                        store = store,
                        session = session,
                        onExit = {},
                        db = db,
                        updateChecker = checker,
                        tagKeyBox = box,
                        initialRouteOverride = Route.SETTINGS,
                        skipInitialUpdateCheck = true,
                        onInstallApk = { _, file ->
                            installedFile = file
                            installLatch.countDown()
                            InstallLaunchResult.LaunchedInstaller
                        },
                    )
                }
            }

            rule.onNodeWithText("About").performClick()
            rule.waitForIdle()
            rule.onNodeWithText("Check now").performClick()

            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithText("Install update").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Install update").performClick()

            assertTrue(installLatch.await(5, TimeUnit.SECONDS))
            rule.waitForIdle()
            assertNotNull(installedFile)
            assertTrue(installedFile!!.exists())
            assertTrue(installedFile!!.parentFile?.name == "updates")
            rule.onNodeWithText("Opening package installer…").assertIsDisplayed()
        } finally {
            session.shutdown()
            server.shutdown()
        }
    }

    @Test
    fun appShell_tmdbCompanionSetup_receivesAndSealsKey() {
        val session = idleSession()
        var activeServer: CompanionServer? = null
        try {
            rule.setContent {
                CindercastTheme {
                    AppShell(
                        store = store,
                        session = session,
                        onExit = {},
                        db = db,
                        companionPort = 0,
                        tagKeyBox = box,
                        initialRouteOverride = Route.SETTINGS,
                        skipInitialUpdateCheck = true,
                        onCompanionServerChange = { activeServer = it },
                    )
                }
            }

            rule.onNodeWithText("Metadata & Memory").performClick()
            rule.waitForIdle()
            rule.onNodeWithText("Set key…").performClick()

            rule.waitUntil(timeoutMillis = 5_000) {
                activeServer?.status is CompanionStatus.Running
            }
            val srv = activeServer!!
            val running = srv.status as CompanionStatus.Running
            rule.onNodeWithText("Or enter from your phone: ${running.displayUrl} · Pairing code: ${running.pairingCode}")
                .assertIsDisplayed()

            val resp = OkHttpClient().newCall(
                Request.Builder()
                    .url("http://127.0.0.1:${srv.actualPort}/submit")
                    .post(
                        FormBody.Builder()
                            .add("pairingCode", running.pairingCode)
                            .add("tmdbKey", "tmdb-companion-key-123")
                            .build(),
                    )
                    .build(),
            ).execute()
            assertEquals(200, resp.code)

            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithText("Saved on this device").fetchSemanticsNodes().isNotEmpty()
            }
            val saved = TmdbKeyStore(File(context.filesDir, "tag-key.bin"), box).load()
            assertEquals("tmdb-companion-key-123", saved)
        } finally {
            activeServer?.stop()
            session.shutdown()
        }
    }

    @Test
    fun appShell_backupExportAndRestore_rehydratesState() {
        runBlocking {
            val dad = repo.create("Dad", 0, isKids = false)
            repo.hideCategory(dad.id, "LIVE", "99", "Noisy Live")
            repo.setFavorite(dad.id, Kinds.CHANNEL, "7", "Sports HD", null, true)
        }

        val storage = BackupStorage(context)
        val session = idleSession()
        try {
            rule.setContent {
                CindercastTheme {
                    AppShell(
                        store = store,
                        session = session,
                        onExit = {},
                        db = db,
                        backupStorage = storage,
                        tagKeyBox = box,
                        initialRouteOverride = Route.SETTINGS,
                        skipInitialUpdateCheck = true,
                    )
                }
            }

            rule.onNodeWithText("Backup & Restore").performClick()
            rule.waitForIdle()
            rule.onNodeWithText("Export…").performClick()
            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithTag("backup-export-pass").fetchSemanticsNodes().isNotEmpty()
            }

            rule.onNodeWithTag("backup-export-pass").performClick()
            rule.waitForIdle()
            rule.onNode(hasSetTextAction()).performTextInput("restore-pass-123")
            rule.onNode(hasSetTextAction()).performImeAction()
            rule.waitForIdle()
            rule.onNodeWithTag("backup-export-confirm").performClick()
            rule.waitForIdle()
            rule.onNode(hasSetTextAction()).performTextInput("restore-pass-123")
            rule.onNode(hasSetTextAction()).performImeAction()
            rule.waitForIdle()
            rule.onNodeWithTag("backup-export-run").performClick()

            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithText("Saved ", substring = true).fetchSemanticsNodes().isNotEmpty()
            }
            if (storage.listBackups().isEmpty()) {
                // Robolectric's ShadowContentResolver writes MediaStore.Downloads streams without indexing them for LIKE queries;
                // copy the live AppShell export into appBackupsDir via a second export or seed the same sealed payload for Restore UI.
                val snapshot = runBlocking { repo.exportSnapshot() }
                val payload = io.github.ravindren_sm.cindercast.data.BackupPayload(
                    exportedAtMs = System.currentTimeMillis(),
                    profileSnapshot = snapshot,
                    lastProfileId = snapshot.profiles.first().id,
                )
                storage.saveToAppStorage(
                    io.github.ravindren_sm.cindercast.data.BackupCodec.seal(payload, "restore-pass-123", iterations = 100_000),
                    "app-shell-test.cindercast",
                ).getOrThrow()
            }
            rule.onNodeWithTag("backup-close").performClick()
            rule.waitForIdle()

            // Wipe DB and replace with a temporary profile to prove restore rehydrates full state.
            runBlocking {
                db.clearAllTables()
                repo.create("Temp", 1, isKids = false)
            }

            rule.onNodeWithText("Restore…").performClick()
            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithTag("backup-restore-pass").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("backup-restore-pass").performClick()
            rule.waitForIdle()
            rule.onNode(hasSetTextAction()).performTextInput("restore-pass-123")
            rule.onNode(hasSetTextAction()).performImeAction()
            rule.waitForIdle()
            rule.onNodeWithTag("backup-restore-run").performClick()

            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithText("Restored 1 profile(s).").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag("backup-close").performClick()
            rule.waitForIdle()

            // Rehydrated hidden category and profile summary must appear immediately in Settings.
            rule.onNodeWithText("Hidden Categories").performClick()
            rule.waitForIdle()
            rule.onNodeWithText("Noisy Live").assertIsDisplayed()

            rule.onNodeWithText("Profile & PIN").performClick()
            rule.waitForIdle()
            rule.onNodeWithText("Dad (Adult)").assertIsDisplayed()
        } finally {
            session.shutdown()
        }
    }

    @Test
    fun appShell_cornerMiniPlayer_visibility_handoff_andTeardownOnMultiViewAndVod() {
        val ch1 = LiveChannel("10", "10", "News HD", "ffmpeg http://127.0.0.1/10")
        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                return when {
                    "handshake" in p -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                    "get_profile" in p -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                    "get_genres" in p -> MockResponse().setResponseCode(200).setBody("""{"js":[{"id":"*","title":"All"},{"id":"g1","title":"News"}]}""")
                    "get_ordered_list" in p && "type=itv" in p -> MockResponse().setResponseCode(200).setBody(
                        """{"js":{"total_items":"1","max_page_items":14,"data":[{"id":"10","number":"10","name":"News HD","cmd":"ffmpeg http://127.0.0.1/10"}]}}""",
                    )
                    "get_categories" in p -> MockResponse().setResponseCode(200).setBody("""{"js":[{"id":"m1","title":"Action"}]}""")
                    "get_ordered_list" in p && "type=vod" in p -> MockResponse().setResponseCode(200).setBody(
                        """{"js":{"total_items":"1","max_page_items":14,"data":[{"id":"mov1","name":"Test Movie","is_movie":"1","cmd":"/vod/m1.mp4"}]}}""",
                    )
                    "create_link" in p -> MockResponse().setResponseCode(200).setBody("""{"js":{"cmd":"http://127.0.0.1/stream.m3u8"}}""")
                    else -> MockResponse().setResponseCode(200).setBody("""{"js":[]}""")
                }
            }
        }
        server.start()
        val session = newSession(server)
        val controller = LiveMiniPlayerController()
        val handle1 = FakeMiniHandle()
        controller.startOrUpdate(ch1, listOf(ch1), 0, "http://127.0.0.1/live.ts", handle = handle1)

        var backDispatcher: OnBackPressedDispatcher? = null
        try {
            rule.setContent {
                backDispatcher = LocalOnBackPressedDispatcherOwner.current?.onBackPressedDispatcher
                CindercastTheme {
                    AppShell(
                        store = store,
                        session = session,
                        onExit = {},
                        db = db,
                        miniPlayerController = controller,
                        tagKeyBox = box,
                        initialRouteOverride = Route.LIVE_TV,
                        skipInitialUpdateCheck = true,
                    )
                }
            }

            // Visible on LIVE_TV
            rule.onNodeWithTag(MINI_PLAYER_BOX_TAG).assertIsDisplayed()
            assertFalse(handle1.released)

            // Visible on TV_GUIDE without releasing player
            rule.onNodeWithTag(tabFocusId(Route.TV_GUIDE)).performClick()
            rule.waitForIdle()
            rule.onNodeWithTag(MINI_PLAYER_BOX_TAG).assertIsDisplayed()
            assertFalse(handle1.released)

            // Expand hands off player to LIVE_PLAYER without releasing handle1
            rule.onNodeWithTag(MINI_PLAYER_EXPAND_ID).performClick()
            rule.waitForIdle()
            rule.onAllNodesWithTag(MINI_PLAYER_BOX_TAG).assertCountEquals(0)
            rule.onNodeWithText("News", substring = true).assertIsDisplayed()
            assertFalse(controller.isActive)
            assertFalse(handle1.released)

            // Back to TV_GUIDE, re-activate mini-player, then navigate to MULTI_VIEW -> immediate teardown
            val handle2 = FakeMiniHandle()
            rule.runOnUiThread {
                controller.startOrUpdate(ch1, listOf(ch1), 0, "http://127.0.0.1/live.ts", handle = handle2)
                backDispatcher!!.onBackPressed()
            }
            rule.waitForIdle()

            // Now back on TV_GUIDE; go to LIVE_TV, open Menu on channel row -> Open in Multi-view
            rule.onNodeWithTag(tabFocusId(Route.LIVE_TV)).performClick()
            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithTag(channelFocusId(0)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag(MINI_PLAYER_BOX_TAG).assertIsDisplayed()
            assertFalse(handle2.released)

            rule.onNodeWithTag(channelFocusId(0)).requestFocus()
            rule.onNodeWithTag(channelFocusId(0)).performKeyInput { pressKey(Key.Menu) }
            rule.waitForIdle()
            rule.onNodeWithText("Open in Multi-view").performClick()
            rule.waitForIdle()

            rule.onNodeWithTag(MULTIVIEW_PANE_LEFT_TAG).assertIsDisplayed()
            assertFalse(controller.isActive)
            assertTrue(handle2.released)

            // Leave Multi-view via Back, start handle3, and verify VOD_PLAYER route change also tears down immediately
            val handle3 = FakeMiniHandle()
            rule.runOnUiThread {
                controller.startOrUpdate(ch1, listOf(ch1), 0, "http://127.0.0.1/live.ts", handle = handle3)
                controller.onRouteChanged(Route.VOD_PLAYER)
            }
            assertFalse(controller.isActive)
            assertTrue(handle3.released)
        } finally {
            session.shutdown()
            server.shutdown()
        }
    }

    @Test
    fun appShell_reminderToastOverlay_dismissMarksDismissed() {
        val profile = runBlocking { repo.ensureDefaultProfile() }
        val nowSec = 1_700_000_000L
        val r1 = SportsReminderEntity(
            profileId = profile.id,
            reminderId = "10:${nowSec + 120}",
            channelId = "10",
            channelNumber = "206",
            channelName = "ESPN",
            channelCmd = "ffmpeg http://127.0.0.1/10",
            programmeName = "Derby Match",
            startSec = nowSec + 120,
            stopSec = nowSec + 3600,
            leadMinutes = 5,
        )
        runBlocking { repo.upsertReminder(r1) }

        val session = idleSession()
        try {
            rule.setContent {
                CindercastTheme {
                    AppShell(
                        store = store,
                        session = session,
                        onExit = {},
                        db = db,
                        tagKeyBox = box,
                        nowSecProvider = { nowSec },
                        initialRouteOverride = Route.HOME,
                        skipInitialUpdateCheck = true,
                    )
                }
            }

            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithTag(REMINDER_DISMISS_ID).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Game starting on ESPN — Press Select to switch").assertIsDisplayed()
            rule.onNodeWithTag(REMINDER_DISMISS_ID).performClick()

            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithTag(REMINDER_DISMISS_ID).fetchSemanticsNodes().isEmpty()
            }
            val afterDismiss = runBlocking { repo.allReminders(profile.id).first { it.reminderId == r1.reminderId } }
            assertTrue(afterDismiss.dismissed)
        } finally {
            session.shutdown()
        }
    }

    @Test
    fun appShell_reminderToastOverlay_switchMarksTriggeredAndOpensPlayer() {
        val profile = runBlocking { repo.ensureDefaultProfile() }
        val nowSec = 1_700_000_000L
        val session2 = idleSession()
        val r2 = SportsReminderEntity(
            profileId = profile.id,
            reminderId = "11:${nowSec + 60}",
            channelId = "11",
            channelNumber = "207",
            channelName = "FOX",
            channelCmd = "ffmpeg http://127.0.0.1/11",
            programmeName = "Finals",
            startSec = nowSec + 60,
            stopSec = nowSec + 3600,
            leadMinutes = 5,
        )
        runBlocking { repo.upsertReminder(r2) }
        try {
            rule.setContent {
                CindercastTheme {
                    AppShell(
                        store = store,
                        session = session2,
                        onExit = {},
                        db = db,
                        tagKeyBox = box,
                        nowSecProvider = { nowSec },
                        initialRouteOverride = Route.HOME,
                        skipInitialUpdateCheck = true,
                    )
                }
            }

            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithTag(REMINDER_SWITCH_ID).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithText("Game starting on FOX — Press Select to switch").assertIsDisplayed()
            rule.onNodeWithTag(REMINDER_SWITCH_ID).performClick()
            rule.waitForIdle()

            rule.onNodeWithText("FOX", substring = true).assertIsDisplayed()
            val afterSwitch = runBlocking { repo.allReminders(profile.id).first { it.reminderId == r2.reminderId } }
            assertTrue(afterSwitch.triggered)
        } finally {
            session2.shutdown()
        }
    }

    @Test
    fun appShell_kidsSearch_keepsSearchVisible_enforcesAllowlistAndZeroResultsOnEmpty() {
        runBlocking {
            repo.create("Kid", 2, isKids = true, maxAgeLevel = 8)
            // Seed local title index so inline-filter path (indexer.status.titles > 0) is active.
            db.catalogIndex().putTitles(
                listOf(
                    CatalogTitleEntity("MOVIE", "m1", "Hero Kid Adventure", "hero kid adventure", "2022", null, "/vod/m1", "PG", "12"),
                    CatalogTitleEntity("MOVIE", "m2", "Hero Mature Thriller", "hero mature thriller", "2022", null, "/vod/m2", "PG", "99"),
                ),
            )
            db.catalogIndex().putProgress(IndexProgressEntity("12", 2, 1, done = true))
            db.catalogIndex().putProgress(IndexProgressEntity("99", 2, 1, done = true))
        }

        val server = MockWebServer()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val p = request.path.orEmpty()
                return when {
                    "handshake" in p -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                    "get_profile" in p -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                    "get_categories" in p -> MockResponse().setResponseCode(200).setBody(
                        """{"js":[{"id":"12","title":"Kids Animation"},{"id":"99","title":"Action"}]}""",
                    )
                    "get_ordered_list" in p && "type=vod" in p -> MockResponse().setResponseCode(200).setBody(
                        """{"js":{"total_items":"2","max_page_items":14,"data":[
                            {"id":"m1","name":"Hero Kid Adventure","is_movie":"1","category_id":"12","age":"PG"},
                            {"id":"m2","name":"Hero Mature Thriller","is_movie":"1","category_id":"99","age":"PG"}
                        ]}}""",
                    )
                    else -> MockResponse().setResponseCode(200).setBody("""{"js":[]}""")
                }
            }
        }
        server.start()
        val session = newSession(server)
        try {
            rule.setContent {
                CindercastTheme {
                    AppShell(
                        store = store,
                        session = session,
                        onExit = {},
                        db = db,
                        tagKeyBox = box,
                        initialRouteOverride = Route.HOME,
                        skipInitialUpdateCheck = true,
                    )
                }
            }

            // Search stays visible for Kids; Live TV, TV Guide, Sports, Saved are hidden.
            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithTag(tabFocusId(Route.SEARCH)).fetchSemanticsNodes().isNotEmpty()
            }
            rule.onNodeWithTag(tabFocusId(Route.SEARCH)).assertIsDisplayed()
            rule.onAllNodesWithTag(tabFocusId(Route.LIVE_TV)).assertCountEquals(0)
            rule.onAllNodesWithTag(tabFocusId(Route.TV_GUIDE)).assertCountEquals(0)
            rule.onAllNodesWithTag(tabFocusId(Route.SPORTS)).assertCountEquals(0)
            rule.onAllNodesWithTag(tabFocusId(Route.SAVED)).assertCountEquals(0)

            // Open Search with empty allowlist: text search must return 0 results.
            rule.onNodeWithTag(tabFocusId(Route.SEARCH)).performClick()
            rule.waitForIdle()
            rule.onNodeWithTag(SEARCH_INPUT_ID).performClick()
            rule.waitForIdle()
            rule.onNode(hasSetTextAction()).performTextInput("Hero")
            rule.onNode(hasSetTextAction()).performImeAction()
            rule.waitForIdle()
            rule.onNodeWithTag(SEARCH_GO_ID).performClick()

            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithText("No categories are allowed for this profile.").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onAllNodesWithText("Hero Kid Adventure").assertCountEquals(0)
            rule.onAllNodesWithText("Hero Mature Thriller").assertCountEquals(0)

            // Clear query and activate inline filter: must also return 0 results when allowlist is empty.
            rule.onNodeWithTag(SEARCH_INPUT_ID).performClick()
            rule.waitForIdle()
            rule.onNode(hasSetTextAction()).performTextReplacement("")
            rule.onNode(hasSetTextAction()).performImeAction()
            rule.waitForIdle()
            rule.onNodeWithTag("search-filter-year").performClick()
            rule.waitForIdle()
            rule.onNodeWithText("2020 and newer").performClick()

            rule.waitUntil(timeoutMillis = 5_000) {
                rule.onAllNodesWithText("No categories are allowed for this profile.").fetchSemanticsNodes().isNotEmpty()
            }
            rule.onAllNodesWithText("Hero Kid Adventure").assertCountEquals(0)
            rule.onAllNodesWithText("Hero Mature Thriller").assertCountEquals(0)
        } finally {
            session.shutdown()
            server.shutdown()
        }
    }
}
