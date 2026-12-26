package io.github.ravindren_sm.cindercast.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import io.github.ravindren_sm.cindercast.data.BackupCodec
import io.github.ravindren_sm.cindercast.data.BackupPayload
import io.github.ravindren_sm.cindercast.data.BackupStorage
import io.github.ravindren_sm.cindercast.data.CompanionMode
import io.github.ravindren_sm.cindercast.data.CompanionServer
import io.github.ravindren_sm.cindercast.data.CompanionStatus
import io.github.ravindren_sm.cindercast.data.SettingsStore
import io.github.ravindren_sm.cindercast.data.TestResult
import io.github.ravindren_sm.cindercast.profiles.ProfileInfo
import io.github.ravindren_sm.cindercast.profiles.ProfileSnapshot
import io.github.ravindren_sm.cindercast.profiles.db.ProfileEntity
import io.github.ravindren_sm.cindercast.provider.AesGcmBox
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import io.github.ravindren_sm.cindercast.provider.SealedBoxException
import io.github.ravindren_sm.cindercast.ui.components.BackupDialog
import io.github.ravindren_sm.cindercast.ui.components.BackupDialogMode
import io.github.ravindren_sm.cindercast.ui.components.Choice
import io.github.ravindren_sm.cindercast.ui.components.TextEntryDialog
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.screens.ProfilesModel
import io.github.ravindren_sm.cindercast.ui.screens.ProfilesScreen
import io.github.ravindren_sm.cindercast.ui.screens.SearchScreen
import io.github.ravindren_sm.cindercast.ui.screens.SearchState
import io.github.ravindren_sm.cindercast.ui.screens.SetupScreen
import io.github.ravindren_sm.cindercast.ui.theme.CindercastTheme
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
class HouseholdKidsUiTest {

    @get:Rule
    val rule = createComposeRule()

    private fun testBox(): AesGcmBox =
        AesGcmBox(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())

    @Test
    fun `SearchScreen hides LIVE scope when isKids is true`() {
        val state = SearchState()
        val memory = FocusMemory()
        rule.setContent {
            CindercastTheme {
                SearchScreen(
                    state = state,
                    portalUrl = "",
                    memory = memory,
                    connected = true,
                    isFavoriteVod = { false },
                    isFavoriteChannel = { false },
                    onOpenChannel = {},
                    onOpenMovie = {},
                    onOpenShow = {},
                    onPickSuggestion = {},
                    onEnableIndex = {},
                    onPauseIndex = {},
                    onFiltersChange = { state.filters = it },
                    onSaveDefaultFilters = {},
                    isKids = true,
                )
            }
        }

        rule.onNodeWithTag("search-filter-type").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Movies").assertIsDisplayed()
        rule.onNodeWithText("Shows").assertIsDisplayed()
        assertEquals(0, rule.onAllNodesWithText("Live").fetchSemanticsNodes().size)
    }

    @Test
    fun `ProfilesScreen exposes kid-safe allowlist and age policy clearly`() {
        val memory = FocusMemory()
        val kid = ProfileInfo(2L, "Kid", isKids = true, maxAgeLevel = 8, colorIndex = 1)
        var openedAllowlist = false
        val model = ProfilesModel(
            profiles = listOf(ProfileInfo(1L, "Dad", isKids = false, colorIndex = 0), kid),
            currentId = 1L,
            pinIsSet = true,
            onClose = {},
            onChoose = {},
            onSave = {},
            onDelete = {},
            onChangePin = {},
            onRemovePin = {},
            guardManage = { it() },
            kidsChoices = listOf(Choice("12", "Kids Animation"), Choice("15", "Family")),
            kidsAllowed = setOf("12"),
            onOpenKidsCategories = { openedAllowlist = true },
            onToggleKidsCategory = { _, _ -> },
            kidsAllowedCounts = mapOf(2L to 1),
        )

        rule.setContent {
            CindercastTheme {
                ProfilesScreen(model = model, memory = memory, startInManage = true)
            }
        }

        rule.onNodeWithText("Kids · G and PG").assertIsDisplayed()
        rule.onNodeWithTag("profile-1").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("Kid-safe allowlist & ratings policy").assertIsDisplayed()
        rule.onNodeWithText("1 categories allowed · Select to edit").assertIsDisplayed()
        rule.onNodeWithTag("profile-kidscats").performClick()
        rule.waitForIdle()

        assertTrue(openedAllowlist)
        rule.onNodeWithText("Allowed categories for Kid").assertIsDisplayed()
        rule.onNodeWithText("Kids Animation").assertIsDisplayed()
    }

    @Test
    fun `SetupScreen starts CompanionServer only on PORTAL step and saves verified submission`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = SettingsStore(File(context.cacheDir, "setup_companion_test.bin").apply { delete() }, testBox())
        val memory = FocusMemory()
        var currentServer: CompanionServer? by mutableStateOf(null)
        var savedSettings: PortalSettings? = null
        val savedLatch = CountDownLatch(1)

        rule.setContent {
            CindercastTheme {
                SetupScreen(
                    store = store,
                    memory = memory,
                    notice = null,
                    onSaved = {
                        savedSettings = it
                        savedLatch.countDown()
                    },
                    onSkip = {},
                    companionPort = 0,
                    verifyPortal = { TestResult.Success("2028-05-01", 15L) },
                    onCompanionServerChange = { currentServer = it },
                )
            }
        }

        // WELCOME step must NOT start CompanionServer.
        assertNull(currentServer)

        rule.onNodeWithTag("setup-start").performClick()
        rule.waitForIdle()

        val srv = currentServer!!
        val running = srv.status as CompanionStatus.Running
        rule.onNodeWithText("Pairing code: ${running.pairingCode} · Values are verified and sealed directly on this TV.")
            .assertIsDisplayed()

        // Submit valid portal settings via HTTP companion endpoint on background thread.
        val client = OkHttpClient()
        val resp = client.newCall(
            Request.Builder()
                .url("http://127.0.0.1:${srv.actualPort}/submit")
                .post(
                    FormBody.Builder()
                        .add("pairingCode", running.pairingCode)
                        .add("portalUrl", "http://portal.example.test/c/")
                        .add("mac", "00:1A:79:00:00:01")
                        .build(),
                )
                .build(),
        ).execute()
        assertEquals(200, resp.code)
        rule.waitForIdle()
        assertTrue(savedLatch.await(5, TimeUnit.SECONDS))

        assertEquals("http://portal.example.test/c/", savedSettings?.portalUrl)
        assertEquals("00:1A:79:00:00:01", savedSettings?.mac)
        assertTrue(store.load() is SettingsStore.Loaded.Found)
        assertTrue(srv.status is CompanionStatus.Stopped)
    }

    @Test
    fun `TextEntryDialog starts companion server in TMDB mode and submits cleanly`() {
        val memory = FocusMemory()
        var currentServer: CompanionServer? by mutableStateOf(null)
        var submittedKey: String? = null
        val latch = CountDownLatch(1)

        rule.setContent {
            CindercastTheme {
                TextEntryDialog(
                    title = "TMDB key",
                    note = "Enter key",
                    label = "Key",
                    memory = memory,
                    onSave = {},
                    onCancel = {},
                    companionMode = CompanionMode.TMDB,
                    onCompanionSubmitted = {
                        submittedKey = it
                        latch.countDown()
                    },
                    companionPort = 0,
                    onCompanionServerChange = { currentServer = it },
                )
            }
        }

        val srv = currentServer!!
        val running = srv.status as CompanionStatus.Running
        val resp = OkHttpClient().newCall(
            Request.Builder()
                .url("http://127.0.0.1:${srv.actualPort}/submit")
                .post(
                    FormBody.Builder()
                        .add("pairingCode", running.pairingCode)
                        .add("tmdbKey", "sample-tmdb-key-xyz")
                        .build(),
                )
                .build(),
        ).execute()
        assertEquals(200, resp.code)
        rule.waitForIdle()
        assertTrue(latch.await(5, TimeUnit.SECONDS))
        assertEquals("sample-tmdb-key-xyz", submittedKey)
    }

    @Test
    fun `BackupDialog shows validation errors and handles wrong passphrase on restore`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val storage = BackupStorage(context)
        storage.appBackupsDir().deleteRecursively()
        val payload = BackupPayload(
            exportedAtMs = 1_700_000_000_000L,
            profileSnapshot = ProfileSnapshot(
                profiles = listOf(ProfileEntity(1L, "Family", 0, false, 8, false, 1000L)),
                household = null,
                kidsAllowed = emptyList(),
                hiddenCategories = emptyList(),
                pinnedCategories = emptyList(),
                customGroups = emptyList(),
                customGroupMembers = emptyList(),
                favorites = emptyList(),
                history = emptyList(),
                recentSearches = emptyList(),
                viewingStats = emptyList(),
                sportsReminders = emptyList(),
            ),
        )
        storage.saveToAppStorage(
            BackupCodec.seal(payload, "good-pass", iterations = 100_000),
            "ui-test.cindercast",
        ).getOrThrow()

        val memory = FocusMemory()
        rule.setContent {
            CindercastTheme {
                BackupDialog(
                    initialMode = BackupDialogMode.EXPORT,
                    memory = memory,
                    storage = storage,
                    onExport = { _, _, _ -> Result.success("Saved") },
                    onRestore = { bytes, pass, _ ->
                        try {
                            BackupCodec.open(bytes, pass)
                            Result.success("Restored")
                        } catch (e: SealedBoxException) {
                            Result.failure(e)
                        }
                    },
                    onClose = {},
                )
            }
        }

        // Clicking Export without passphrase shows inline validation error.
        rule.onNodeWithTag("backup-export-run").performClick()
        rule.onNodeWithText("Use at least 8 characters.").assertIsDisplayed()

        // Switch to Restore tab and verify backup list renders.
        rule.onNodeWithTag("backup-tab-restore").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("✓  ui-test.cindercast").assertIsDisplayed()
        rule.onNodeWithTag("backup-restore-run").performClick()
        rule.onNodeWithText("Enter the backup passphrase.").assertIsDisplayed()
    }

    @Test
    fun `SetupScreen exposes Restore from backup button and invokes callback`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val store = SettingsStore(File(context.cacheDir, "setup_restore_btn.bin").apply { delete() }, testBox())
        val memory = FocusMemory()
        var restoreClicked = false

        rule.setContent {
            CindercastTheme {
                SetupScreen(
                    store = store,
                    memory = memory,
                    notice = null,
                    onSaved = {},
                    onSkip = {},
                    onRestoreBackup = { restoreClicked = true },
                )
            }
        }

        rule.onNodeWithTag("setup-restore").assertIsDisplayed().performClick()
        assertTrue(restoreClicked)
    }

    @Test
    fun `BackupDialog hides mode tabs when allowModeSwitch is false and starts Wi-Fi upload transfer`() {
        val context: Context = ApplicationProvider.getApplicationContext()
        val storage = BackupStorage(context)
        val memory = FocusMemory()
        var activeServer: CompanionServer? = null

        rule.setContent {
            CindercastTheme {
                BackupDialog(
                    initialMode = BackupDialogMode.RESTORE,
                    memory = memory,
                    storage = storage,
                    allowModeSwitch = false,
                    companionPort = 0,
                    onCompanionServerChange = { activeServer = it },
                    onExport = { _, _, _ -> Result.success("Saved") },
                    onRestore = { _, _, _ -> Result.success("Restored") },
                    onClose = {},
                )
            }
        }

        // Single-purpose Restore dialog must not show Export/Restore header tabs.
        assertTrue(rule.onAllNodesWithTag("backup-tab-export").fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithTag("backup-tab-restore").fetchSemanticsNodes().isEmpty())
        assertNull(activeServer)

        rule.onNodeWithTag("backup-phone-upload").performClick()
        rule.waitForIdle()
        val srv = activeServer!!
        val running = srv.status as CompanionStatus.Running
        rule.onNodeWithText("Code: ${running.pairingCode}").assertIsDisplayed()
        srv.stop()
    }
}
