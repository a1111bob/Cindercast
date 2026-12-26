package io.github.ravindren_sm.cindercast.data

import android.content.ActivityNotFoundException
import android.content.Context
import androidx.room.Room
import io.github.ravindren_sm.cindercast.profiles.Kinds
import io.github.ravindren_sm.cindercast.profiles.PinResult
import io.github.ravindren_sm.cindercast.profiles.ProfileRepository
import io.github.ravindren_sm.cindercast.profiles.WatchInfo
import io.github.ravindren_sm.cindercast.profiles.db.CindercastDb
import io.github.ravindren_sm.cindercast.profiles.db.SportsReminderEntity
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import io.github.ravindren_sm.cindercast.provider.SealedBoxException
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
class BackupCodecTest {
    private lateinit var context: Context
    private lateinit var db: CindercastDb
    private lateinit var repo: ProfileRepository

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, CindercastDb::class.java)
            .allowMainThreadQueries()
            .build()
        repo = ProfileRepository(db, nowMillis = { 1_700_000_000_000L })
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `full BackupPayload seals and opens losslessly across Room snapshot and prefs`() = runBlocking {
        val dad = repo.create("Dad", 0, isKids = false)
        val kid = repo.create("Kid", 2, isKids = true, maxAgeLevel = 8)
        repo.pins.set("1234")
        repo.allowKidsCategory(kid.id, "12", "Kids Cartoons")
        repo.hideCategory(dad.id, "LIVE", "99", "Noisy Channels")
        repo.pinCategory(dad.id, "MOVIES", "10", "Action")
        val grp = repo.createCustomGroup(dad.id, "Sunday Football")
        repo.addChannelToGroup(grp.id, "7", "7", "Sports HD", "ffmpeg http://stream.invalid/7", null)
        repo.setFavorite(dad.id, Kinds.CHANNEL, "7", "Sports HD", null, true)
        repo.recordProgress(
            dad.id, "m1", Kinds.MOVIE, "m1", "Action Hero", null, null,
            positionMs = 120_000L, durationMs = 5_000_000L, playCmd = "/vod/1.mp4",
            watch = WatchInfo("action hero", "Action Hero", listOf("Action"), setOf("English")),
        )
        repo.recordSearch(dad.id, "comedy")
        repo.upsertReminder(
            SportsReminderEntity(
                profileId = dad.id, reminderId = "7:1700003600", channelId = "7", channelNumber = "7",
                channelName = "Sports HD", channelCmd = null, programmeName = "Derby",
                startSec = 1_700_003_600L, stopSec = 1_700_010_800L,
            ),
        )

        val portal = (PortalSettings.validate("http://portal.example.test/c/", "00:1A:79:00:00:01") as PortalSettings.Result.Valid).settings
        val savedSearch = SavedSearch("ss1", "Family Comedies", setOf("Comedy"), false, setOf("en"), 7.0, 2015)
        val payload = BackupPayload(
            exportedAtMs = 1_700_000_123_000L,
            profileSnapshot = repo.exportSnapshot(),
            portalSettings = portal,
            tmdbKey = "example-tmdb-key-000",
            contentPolicies = mapOf(
                dad.id to ContentPolicy(minRating = 6.0, hideUnrated = true, hiddenCategoryIds = setOf("99")),
                kid.id to ContentPolicy(minRating = 7.0, allowedCategoryIds = setOf("12")),
            ),
            savedSearches = mapOf(dad.id to listOf(savedSearch)),
            playerPrefs = mapOf("ch:sports" to "eng|English|eng|English|false", "p${dad.id}.order_by_stats" to "true"),
            lastProfileId = dad.id,
        )

        // toString must never leak credentials.
        val str = payload.toString()
        assertFalse(str.contains("portal.example.test"))
        assertFalse(str.contains("00:1A:79:00:00:01"))
        assertFalse(str.contains("example-tmdb-key-000"))

        val sealed = BackupCodec.seal(payload, "correct-horse-battery-staple", iterations = 100_000)
        assertEquals("CCBK2", String(sealed.copyOfRange(0, 5), Charsets.US_ASCII))

        val opened = BackupCodec.open(sealed, "correct-horse-battery-staple")
        assertEquals(1, opened.version)
        assertEquals(1_700_000_123_000L, opened.exportedAtMs)
        assertEquals("http://portal.example.test/c/", opened.portalSettings?.portalUrl)
        assertEquals("00:1A:79:00:00:01", opened.portalSettings?.mac)
        assertEquals("example-tmdb-key-000", opened.tmdbKey)
        assertEquals(dad.id, opened.lastProfileId)
        assertEquals(listOf(savedSearch), opened.savedSearches[dad.id])
        assertEquals(setOf("12"), opened.contentPolicies[kid.id]?.allowedCategoryIds)
        assertEquals(6.0, opened.contentPolicies[dad.id]?.minRating)
        assertEquals("eng|English|eng|English|false", opened.playerPrefs["ch:sports"])

        // Restore into wiped DB and verify PIN + all Room entities survive.
        db.clearAllTables()
        val idMap = repo.importSnapshot(opened.profileSnapshot, replaceExisting = true)
        assertEquals(dad.id, idMap[dad.id])
        assertEquals(kid.id, idMap[kid.id])
        assertTrue(repo.pins.verify("1234") is PinResult.Ok)
        assertEquals(setOf("12"), repo.kidsAllowed(kid.id))
        assertEquals(setOf("99"), repo.hiddenCategoryIds(dad.id, "LIVE"))
        assertEquals(1, repo.allCustomGroupMembers(dad.id).size)
        assertEquals(1, repo.favorites(dad.id, Kinds.CHANNEL).size)
        assertEquals(1, repo.continueWatching(dad.id).size)
        assertEquals(listOf("comedy"), repo.recentSearches(dad.id))
        assertEquals(1, repo.activeReminders(dad.id).size)
    }

    @Test
    fun `wrong passphrase or any tampered byte throws SealedBoxException`() = runBlocking {
        repo.create("Alex", 0, isKids = false)
        val payload = BackupPayload(exportedAtMs = 1_000L, profileSnapshot = repo.exportSnapshot())
        val sealed = BackupCodec.seal(payload, "my-secret-pass", iterations = 100_000)

        fun assertRejected(block: () -> Unit) {
            val threw = try { block(); false } catch (_: SealedBoxException) { true }
            assertTrue("Expected SealedBoxException", threw)
        }

        assertRejected { BackupCodec.open(sealed, "wrong-pass") }
        assertRejected { BackupCodec.open(sealed, "") }
        assertRejected { BackupCodec.open(sealed.copyOfRange(0, sealed.size - 1), "my-secret-pass") }
        assertRejected { BackupCodec.open(sealed.copyOfRange(0, 10), "my-secret-pass") }

        // Flip 1 byte in magic, salt, iterations, IV, ciphertext, and GCM tag.
        for (pos in listOf(0, 4, 8, 24, 27, sealed.size / 2, sealed.size - 1)) {
            val mutated = sealed.copyOf()
            mutated[pos] = (mutated[pos].toInt() xor 0x01).toByte()
            assertRejected { BackupCodec.open(mutated, "my-secret-pass") }
        }
    }

    @Test
    fun `BackupStorage writes, lists, and loads backups and handles missing SAF safely`() = runBlocking {
        repo.create("Alex", 0, isKids = false)
        val payload = BackupPayload(exportedAtMs = 1_700_000_000_000L, profileSnapshot = repo.exportSnapshot())
        val bytes = BackupCodec.seal(payload, "pass1234", iterations = 100_000)

        val storage = BackupStorage(context)
        storage.appBackupsDir().deleteRecursively()

        val saved = storage.saveToAppStorage(bytes, "test-roundtrip.cindercast").getOrThrow()
        assertEquals("test-roundtrip.cindercast", saved.displayName)

        val listed = storage.listBackups()
        assertTrue(listed.any { it.displayName == "test-roundtrip.cindercast" })

        val loadedBytes = storage.load(listed.first { it.displayName == "test-roundtrip.cindercast" }).getOrThrow()
        val opened = BackupCodec.open(loadedBytes, "pass1234")
        assertEquals(listOf("Alex"), opened.profileSnapshot.profiles.map { it.name })

        // Stripped Fire TV build without DocumentsUI throws ActivityNotFoundException -> caught safely.
        assertFalse(storage.launchSafSafely { throw ActivityNotFoundException("No DocumentsUI") })
    }

    @Test
    fun `BackupCodec enforces 8-char passphrase, 100k open floor, filename sanitization, and 16 MB read cap`() = runBlocking {
        repo.create("Alex", 0, isKids = false)
        val payload = BackupPayload(exportedAtMs = 1_000L, profileSnapshot = repo.exportSnapshot())
        val shortRejected = try {
            BackupCodec.seal(payload, "short", iterations = 100_000); false
        } catch (_: IllegalArgumentException) { true }
        assertTrue(shortRejected)

        val lowIter = BackupCodec.seal(payload, "valid-pass-123", iterations = 1_000)
        val floorRejected = try {
            BackupCodec.open(lowIter, "valid-pass-123"); false
        } catch (_: SealedBoxException) { true }
        assertTrue(floorRejected)
        assertEquals("Alex", BackupCodec.open(lowIter, "valid-pass-123", minIterations = 1_000).profileSnapshot.profiles.single().name)

        val storage = BackupStorage(context)
        assertEquals("safe.cindercast", storage.ensureExtension("../../evil/safe"))
        val oversizedRejected = try {
            BackupStorage.readBytesBounded(ByteArray(32).inputStream(), maxBytes = 16); false
        } catch (_: java.io.IOException) { true }
        assertTrue(oversizedRejected)
    }
}
