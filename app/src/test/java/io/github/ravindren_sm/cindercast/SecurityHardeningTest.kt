package io.github.ravindren_sm.cindercast

import android.content.Context
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.ravindren_sm.cindercast.data.PortalSession
import io.github.ravindren_sm.cindercast.data.SettingsStore
import io.github.ravindren_sm.cindercast.data.SportsGuideJob
import io.github.ravindren_sm.cindercast.nav.Route
import io.github.ravindren_sm.cindercast.nav.tabFocusId
import io.github.ravindren_sm.cindercast.profiles.ProfileRepository
import io.github.ravindren_sm.cindercast.profiles.db.CindercastDb
import io.github.ravindren_sm.cindercast.provider.AesGcmBox
import io.github.ravindren_sm.cindercast.provider.HttpProbe
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import io.github.ravindren_sm.cindercast.provider.RequestPacer
import io.github.ravindren_sm.cindercast.provider.SessionManager
import io.github.ravindren_sm.cindercast.provider.StalkerClient
import io.github.ravindren_sm.cindercast.provider.StalkerIdentity
import io.github.ravindren_sm.cindercast.ui.AppShell
import io.github.ravindren_sm.cindercast.ui.screens.settingFocusId
import io.github.ravindren_sm.cindercast.ui.screens.settingRailFocusId
import io.github.ravindren_sm.cindercast.ui.theme.CindercastTheme
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.nio.file.Files
import javax.crypto.KeyGenerator

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
@OptIn(ExperimentalTestApi::class)
class SecurityHardeningTest {
    @get:Rule val rule = createComposeRule()

    private var activeDb: CindercastDb? = null
    private var activeSession: PortalSession? = null
    private var tempDir: File? = null

    @After fun tearDown() {
        activeSession?.shutdown()
        activeSession = null
        activeDb?.close()
        activeDb = null
        tempDir?.deleteRecursively()
        tempDir = null
    }

    private fun testBox(): AesGcmBox =
        AesGcmBox(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())

    @Test fun `SportsGuideJob defaults to opt-in off and seals listings while deleting legacy plaintext`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences("sports_job", Context.MODE_PRIVATE).edit().clear().commit()
        assertFalse(SportsGuideJob.isEnabled(ctx))

        SportsGuideJob.setEnabled(ctx, true)
        assertTrue(SportsGuideJob.isEnabled(ctx))
        SportsGuideJob.setEnabled(ctx, false)
        assertFalse(SportsGuideJob.isEnabled(ctx))

        val dir = Files.createTempDirectory("sports-sealed").toFile().also { tempDir = it }
        val box = testBox()
        val legacy = File(dir, SportsGuideJob.FILE_NAME).apply { writeText("secret-cmd-payload") }
        assertTrue(legacy.exists())

        val migrated = SportsGuideJob.readListingsText(dir, box)
        assertEquals("secret-cmd-payload", migrated)
        assertFalse("Legacy plaintext file must be deleted after migration", legacy.exists())
        assertTrue(File(dir, SportsGuideJob.SEALED_FILE_NAME).exists())
        val rawSealed = File(dir, SportsGuideJob.SEALED_FILE_NAME).readText(Charsets.ISO_8859_1)
        assertFalse(rawSealed.contains("secret-cmd-payload"))
        assertEquals("secret-cmd-payload", SportsGuideJob.readListingsText(dir, box))
    }

    @Test fun `Settings backup export requires household PIN when configured`() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val box = testBox()
        val dir = Files.createTempDirectory("sec-pin").toFile().also { tempDir = it }
        val store = SettingsStore(File(dir, "settings.sealed"), box)
        val settings = (PortalSettings.validate("http://127.0.0.1:1/stalker_portal/c/", "00:1A:79:00:00:01") as PortalSettings.Result.Valid).settings
        store.save(settings)

        val db = Room.inMemoryDatabaseBuilder(ctx, CindercastDb::class.java).allowMainThreadQueries().build().also { activeDb = it }
        val repo = ProfileRepository(db)
        runBlocking {
            val adult = repo.create("Adult", 0, isKids = false)
            repo.pins.set("2468")
            ctx.getSharedPreferences("profiles", Context.MODE_PRIVATE).edit().putLong("last_profile", adult.id).commit()
        }
        val session = PortalSession(
            newManager = { s -> SessionManager(StalkerClient(s.portalUrl, s.mac, HttpProbe(RequestPacer(0)), StalkerIdentity.HONEST)) },
            intervalMillis = 60_000,
        ).also { activeSession = it }

        rule.setContent {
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

        rule.waitUntil(5_000) { rule.onAllNodesWithTag(tabFocusId(Route.SETTINGS)).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(tabFocusId(Route.SETTINGS)).performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Backup & Restore").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag(settingRailFocusId(7)).performClick()
        rule.waitForIdle()
        rule.onNodeWithTag(settingFocusId(0)).performClick()
        rule.waitUntil(5_000) {
            rule.onAllNodesWithText("Enter the PIN to export a backup").fetchSemanticsNodes().isNotEmpty()
        }
        rule.onNodeWithText("Enter the PIN to export a backup").assertIsDisplayed()
        assertTrue(rule.onAllNodesWithText("Export backup").fetchSemanticsNodes().isEmpty())
    }
}
