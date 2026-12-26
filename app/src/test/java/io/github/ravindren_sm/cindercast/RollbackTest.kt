package io.github.ravindren_sm.cindercast

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import io.github.ravindren_sm.cindercast.data.ContentPolicy
import io.github.ravindren_sm.cindercast.data.IndexStatus
import io.github.ravindren_sm.cindercast.data.InstallLaunchResult
import io.github.ravindren_sm.cindercast.data.RollbackStorage
import io.github.ravindren_sm.cindercast.data.UpdateChecker
import io.github.ravindren_sm.cindercast.data.tmdb.TaggerCounts
import io.github.ravindren_sm.cindercast.data.tmdb.TaggerStatus
import io.github.ravindren_sm.cindercast.ui.components.ROLLBACK_BACKUP_ID
import io.github.ravindren_sm.cindercast.ui.components.ROLLBACK_DIALOG_TAG
import io.github.ravindren_sm.cindercast.ui.components.ROLLBACK_DOWNLOAD_ID
import io.github.ravindren_sm.cindercast.ui.components.ROLLBACK_UNINSTALL_ID
import io.github.ravindren_sm.cindercast.ui.components.RollbackDialog
import io.github.ravindren_sm.cindercast.ui.components.rollbackVersionFocusId
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.screens.SettingsModel
import io.github.ravindren_sm.cindercast.ui.screens.SettingsScreen
import io.github.ravindren_sm.cindercast.ui.screens.settingFocusId
import io.github.ravindren_sm.cindercast.ui.screens.settingRailFocusId
import io.github.ravindren_sm.cindercast.ui.theme.CindercastTheme
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
@OptIn(ExperimentalTestApi::class)
class RollbackTest {
    @get:Rule val rule = createComposeRule()

    private var server: MockWebServer? = null
    private var tempDir: File? = null

    @After fun tearDown() {
        server?.shutdown()
        tempDir?.deleteRecursively()
        server = null
        tempDir = null
    }

    private fun fakeApk(size: Int = 4096): ByteArray = ByteArray(size).also { b ->
        b[0] = 0x50; b[1] = 0x4B; b[2] = 0x03; b[3] = 0x04
        for (i in 4 until size) b[i] = (i and 0xFF).toByte()
    }

    private fun sha256(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    @Test fun `RollbackStorage saves and finds versioned APK`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dir = Files.createTempDirectory("rb-storage").toFile().also { tempDir = it }
        val src = File(dir, "source.apk").apply { writeBytes(fakeApk()) }
        val storage = RollbackStorage(ctx)
        storage.fallbackDir().deleteRecursively()

        val savedLocal = storage.saveApkFile(src, "0.2.9", preferDownloads = false).getOrThrow()
        assertEquals("Cindercast-v0.2.9.apk", savedLocal.fileName)
        assertEquals(src.length(), savedLocal.sizeBytes)

        val found = storage.findSavedApk("v0.2.9")
        assertNotNull(found)
        assertEquals("Cindercast-v0.2.9.apk", found?.fileName)
        assertEquals(src.length(), found?.sizeBytes)

        val savedDownloads = storage.saveApkFile(src, "0.2.9", preferDownloads = true).getOrThrow()
        assertEquals("Cindercast-v0.2.9.apk", savedDownloads.fileName)
        assertEquals(src.length(), savedDownloads.sizeBytes)
    }

    @Test fun `RollbackDialog prioritizes last known good, downloads verified APK, opens backup, and confirms uninstall`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val dir = Files.createTempDirectory("rb-dialog").toFile().also { tempDir = it }
        val apkBytes = fakeApk(8192)
        val digest = sha256(apkBytes)
        val srv = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val path = request.requestUrl?.encodedPath.orEmpty()
                    return when {
                        path.endsWith("/releases") -> MockResponse().setResponseCode(200).setBody(
                            """
                            [
                              {
                                "tag_name": "v0.2.9",
                                "draft": false,
                                "prerelease": false,
                                "html_url": "https://github.com/ravindren-sm/Cindercast/releases/tag/v0.2.9",
                                "assets": [{
                                  "name": "Cindercast-v0.2.9.apk",
                                  "browser_download_url": "${url("/Cindercast-v0.2.9.apk")}",
                                  "size": ${apkBytes.size},
                                  "digest": "sha256:$digest"
                                }]
                              },
                              {
                                "tag_name": "v0.3.0",
                                "draft": false,
                                "prerelease": false,
                                "html_url": "https://github.com/ravindren-sm/Cindercast/releases/tag/v0.3.0",
                                "assets": [{
                                  "name": "Cindercast-v0.3.0.apk",
                                  "browser_download_url": "${url("/Cindercast-v0.3.0.apk")}",
                                  "size": ${apkBytes.size},
                                  "digest": "sha256:$digest"
                                }]
                              }
                            ]
                            """.trimIndent(),
                        )
                        path.endsWith("/Cindercast-v0.2.9.apk") -> MockResponse()
                            .setResponseCode(200)
                            .setBody(Buffer().write(apkBytes))
                            .addHeader("Content-Length", apkBytes.size.toString())
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            start()
        }.also { server = it }

        val prefs = ctx.getSharedPreferences("rb_dialog_prefs", Context.MODE_PRIVATE).apply { edit().clear().commit() }
        val checker = UpdateChecker(
            prefs = prefs,
            currentVersion = "0.3.1",
            releasesApiUrl = srv.url("/repos/ravindren-sm/Cindercast/releases").toString(),
            requireHttps = false,
        )
        val storage = RollbackStorage(ctx)
        val memory = FocusMemory()
        var backupOpened = false
        var uninstalled = false

        rule.setContent {
            CindercastTheme {
                RollbackDialog(
                    currentVersion = "0.3.1",
                    lastKnownGoodVersion = "0.2.9",
                    backupCompleted = false,
                    memory = memory,
                    updateChecker = checker,
                    rollbackStorage = storage,
                    cacheDir = dir,
                    onOpenBackup = { backupOpened = true },
                    onUninstall = {
                        uninstalled = true
                        InstallLaunchResult.LaunchedInstaller
                    },
                    onClose = {},
                )
            }
        }

        rule.onNodeWithTag(ROLLBACK_DIALOG_TAG).assertIsDisplayed()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("Last known good").fetchSemanticsNodes().isNotEmpty()
        }
        // Last known good (v0.2.9) is moved to slot 0 even though v0.3.0 is newer.
        rule.onNodeWithTag(rollbackVersionFocusId(0)).assertIsDisplayed()
        rule.onNodeWithText("v0.2.9").assertIsDisplayed()

        // Step 1: Backup opens backup dialog.
        rule.onNodeWithTag(ROLLBACK_BACKUP_ID).performClick()
        assertTrue(backupOpened)

        // Step 2: Download & verify saves Cindercast-v0.2.9.apk.
        rule.onNodeWithTag(ROLLBACK_DOWNLOAD_ID).performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("Cindercast-v0.2.9.apk", substring = true).fetchSemanticsNodes().isNotEmpty()
        }

        // Step 3: First click asks for confirmation, second launches uninstall.
        rule.onNodeWithTag(ROLLBACK_UNINSTALL_ID).performClick()
        assertTrue(!uninstalled)
        rule.onNodeWithText("Confirm uninstall").assertIsDisplayed()
        rule.onNodeWithTag(ROLLBACK_UNINSTALL_ID).performClick()
        assertTrue(uninstalled)
    }

    @Test fun `SettingsScreen About shows Revert row with last known good and keeps Updates at setting-0`() {
        val memory = FocusMemory()
        var opened = false
        val model = SettingsModel(
            portalStatus = "Connected",
            index = IndexStatus(enabled = false, titles = 0, complete = false, percent = 0),
            defaultFilters = null,
            autoPlayNext = true,
            posterCacheMb = 0,
            version = "0.3.1",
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
            contentPolicy = ContentPolicy(),
            onSetMinRating = {},
            onToggleHideUnrated = {},
            orderByStats = true,
            statsSummary = "Nothing yet",
            onToggleOrderByStats = {},
            onResetStats = {},
            applyDefaultsEverywhere = false,
            defaultsSummary = "",
            onToggleApplyDefaults = {},
            profileSummary = "Main",
            onSwitchProfile = {},
            onManageProfiles = {},
            tagStatus = TaggerStatus(hasKey = false, running = false, counts = TaggerCounts(0, 0, 0), message = null),
            onSetTagKey = {},
            onToggleTagging = {},
            onClearTags = {},
            imdbWithId = 0,
            imdbScored = 0,
            imdbBusy = false,
            imdbMessage = null,
            onDownloadImdb = {},
            onClearImdb = {},
            lastKnownGoodVersion = "0.2.9",
            onOpenRollback = { opened = true },
        )

        rule.setContent {
            CindercastTheme {
                SettingsScreen(model = model, memory = memory)
            }
        }

        rule.onNodeWithTag(settingRailFocusId(9)).performClick()
        rule.onNodeWithText("Revert to previous version").assertIsDisplayed()
        rule.onNodeWithText("Last known good: 0.2.9").assertIsDisplayed()
        // Updates stays at setting-0 (setting-1 is Revert, setting-2 is Diagnostics).
        rule.onNodeWithTag(settingFocusId(0)).assertIsDisplayed()
        rule.onNodeWithTag(settingFocusId(1)).performClick()
        assertTrue(opened)
    }
}
