package io.github.ravindren_sm.openstream.profiles

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import androidx.room.Room
import io.github.ravindren_sm.openstream.data.PlayTarget
import io.github.ravindren_sm.openstream.profiles.db.OpenStreamDb
import io.github.ravindren_sm.openstream.profiles.db.SportsReminderEntity
import io.github.ravindren_sm.openstream.provider.VodItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
class ProfileRepositoryV9Test {

    private lateinit var context: Context
    private lateinit var db: OpenStreamDb
    private lateinit var repo: ProfileRepository
    private var now = 1_700_000_000_000L

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, OpenStreamDb::class.java)
            .allowMainThreadQueries()
            .build()
        repo = ProfileRepository(db, nowMillis = { now })
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `RoomHistoryRecorder ignores CATCHUP playback`() = runBlocking {
        val profile = repo.create("Alex", 0, isKids = false)
        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.Unconfined)
        try {
            val recorder = RoomHistoryRecorder(repo, { profile.id }, scope)
            val catchupItem = VodItem("p1", "Past Show", false, false, false, "auto /arc/1.ts", emptyList())
            recorder.record(
                PlayTarget(catchupItem, "Past Show", "catchup:1", kind = "CATCHUP", titleId = "p1"),
                positionMs = 120_000L,
                durationMs = 3_600_000L,
            )
            job.children.toList().forEach { it.join() }
            assertTrue(repo.recentlyWatched(profile.id).isEmpty())

            val movieItem = VodItem("m1", "Movie One", false, false, false, "/media/m1.mp4", emptyList())
            recorder.record(
                PlayTarget(movieItem, "Movie One", "m1", kind = "MOVIE", titleId = "m1"),
                positionMs = 120_000L,
                durationMs = 7_200_000L,
            )
            job.children.toList().forEach { it.join() }
            assertEquals(listOf("m1"), repo.recentlyWatched(profile.id).map { it.resumeKey })
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `markEpisodeWatched, markSeasonWatched and historyForTitle track completion`() = runBlocking {
        val profile = repo.create("Sam", 1, isKids = false)
        val show = VodItem("sh1", "Show One", isSeries = true, isSeason = false, isEpisode = false, cmd = null, episodeNumbers = emptyList())
        val season = VodItem("sh1:1", "Season 1", isSeries = false, isSeason = true, isEpisode = false, cmd = null, episodeNumbers = emptyList())
        val ep1 = VodItem("e1", "Episode 1", isSeries = false, isSeason = false, isEpisode = true, cmd = "/m/1.mkv", episodeNumbers = emptyList())
        val ep2 = VodItem("e2", "Episode 2", isSeries = false, isSeason = false, isEpisode = true, cmd = "/m/2.mkv", episodeNumbers = emptyList())

        repo.markSeasonWatched(profile.id, show, season, listOf(ep1, ep2), watched = true)
        val rows = repo.historyForTitle(profile.id, "sh1")
        assertEquals(2, rows.size)
        assertTrue(rows.all { it.completed })

        repo.markEpisodeWatched(profile.id, show, season, ep2, watched = false)
        val after = repo.historyForTitle(profile.id, "sh1").associateBy { it.resumeKey }
        assertTrue(after["sh1/sh1:1/e1"]!!.completed)
        assertFalse(after["sh1/sh1:1/e2"]!!.completed)
    }

    @Test
    fun `reminders, hidden categories and custom channel groups persist per profile`() = runBlocking {
        val p1 = repo.create("User1", 0, isKids = false)
        val p2 = repo.create("User2", 1, isKids = false)

        repo.upsertReminder(
            SportsReminderEntity(
                profileId = p1.id, reminderId = "10:1700003600", channelId = "10", channelNumber = "10",
                channelName = "Sports HD", channelCmd = "ffmpeg http://localhost/ch/10_",
                programmeName = "Kickoff", startSec = 1_700_003_600L, stopSec = 1_700_010_800L,
            ),
        )
        assertEquals(1, repo.activeReminders(p1.id).size)
        repo.markReminderTriggered(p1.id, "10:1700003600")
        assertTrue(repo.activeReminders(p1.id).single().triggered)
        repo.markReminderDismissed(p1.id, "10:1700003600")
        assertTrue(repo.activeReminders(p1.id).isEmpty())

        repo.hideCategory(p1.id, "LIVE", "99", "Noisy Genre")
        assertEquals(setOf("99"), repo.hiddenCategoryIds(p1.id, "LIVE"))
        assertTrue(repo.hiddenCategoryIds(p2.id, "LIVE").isEmpty())
        repo.unhideCategory(p1.id, "LIVE", "99")
        assertTrue(repo.hiddenCategoryIds(p1.id, "LIVE").isEmpty())

        val group = repo.createCustomGroup(p1.id, "Sunday Football")
        repo.addChannelToGroup(group.id, "10", "10", "Sports HD", "ffmpeg http://localhost/ch/10_", null)
        assertEquals(1, repo.customGroups(p1.id).size)
        assertEquals(1, repo.customGroupMembers(group.id).size)
        assertEquals(1, repo.allCustomGroupMembers(p1.id).size)

        repo.deleteCustomGroup(group.id)
        assertTrue(repo.customGroups(p1.id).isEmpty())
        assertTrue(repo.allCustomGroupMembers(p1.id).isEmpty())
    }

    @Test
    fun `exportSnapshot and importSnapshot preserve IDs on replace and remap on merge`() = runBlocking {
        val p1 = repo.create("Dad", 0, isKids = false)
        val p2 = repo.create("Kid", 2, isKids = true, maxAgeLevel = 8)
        repo.pins.set("1234")
        repo.allowKidsCategory(p2.id, "12", "Kids Movies")
        repo.hideCategory(p1.id, "MOVIES", "55", "Cam")
        repo.pinCategory(p1.id, "MOVIES", "10", "Action")
        val grp = repo.createCustomGroup(p1.id, "News")
        repo.addChannelToGroup(grp.id, "7", "7", "News HD", "ffmpeg http://localhost/ch/7_", null)
        repo.setFavorite(p1.id, Kinds.CHANNEL, "7", "News HD", null, true)
        repo.recordSearch(p1.id, "comedy")
        repo.upsertReminder(
            SportsReminderEntity(
                profileId = p1.id, reminderId = "7:1700001000", channelId = "7", channelNumber = "7",
                channelName = "News HD", channelCmd = null, programmeName = "Match",
                startSec = 1_700_001_000L, stopSec = 1_700_004_600L,
            ),
        )

        val snapshot = repo.exportSnapshot()
        assertEquals(2, snapshot.profiles.size)
        assertEquals(1, snapshot.customGroups.size)
        assertEquals(1, snapshot.customGroupMembers.size)

        // Full-replace restore preserves ProfileEntity.id values verbatim.
        repo.delete(p1.id)
        repo.delete(p2.id)
        val replaceMap = repo.importSnapshot(snapshot, replaceExisting = true)
        assertEquals(p1.id, replaceMap[p1.id])
        assertEquals(p2.id, replaceMap[p2.id])
        assertEquals(listOf(p1.id, p2.id), repo.profiles().map { it.id })
        assertEquals(setOf("55"), repo.hiddenCategoryIds(p1.id, "MOVIES"))
        assertEquals(setOf("12"), repo.kidsAllowed(p2.id))
        assertEquals(1, repo.allCustomGroupMembers(p1.id).size)
        assertEquals(1, repo.activeReminders(p1.id).size)
        assertTrue(repo.pins.isSet())

        // Merge restore assigns new IDs and remaps child rows deterministically.
        val mergeMap = repo.importSnapshot(snapshot, replaceExisting = false)
        val mergedP1 = mergeMap[p1.id]!!
        val mergedP2 = mergeMap[p2.id]!!
        assertTrue(mergedP1 != p1.id && mergedP2 != p2.id)
        assertEquals(4, repo.profiles().size)
        assertEquals(setOf("55"), repo.hiddenCategoryIds(mergedP1, "MOVIES"))
        assertEquals(setOf("12"), repo.kidsAllowed(mergedP2))
        assertEquals(1, repo.allCustomGroupMembers(mergedP1).size)
        assertEquals(1, repo.activeReminders(mergedP1).size)
    }

    @Test
    fun `MIGRATION_8_9 upgrades v8 schema cleanly with Room validation`() = runBlocking {
        val dbFile = File(context.cacheDir, "migration_test_v8_to_v9.db").apply { delete() }
        val helper = object : SQLiteOpenHelper(context, dbFile.absolutePath, null, 8) {
            override fun onCreate(s: SQLiteDatabase) {
                s.execSQL("CREATE TABLE IF NOT EXISTS `profiles` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `colorIndex` INTEGER NOT NULL, `isKids` INTEGER NOT NULL, `maxAgeLevel` INTEGER NOT NULL, `showAdultCategories` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL)")
                s.execSQL("CREATE TABLE IF NOT EXISTS `household` (`id` INTEGER NOT NULL, `pinAlgorithm` TEXT, `pinIterations` INTEGER NOT NULL, `pinSalt` BLOB, `pinHash` BLOB, `failedAttempts` INTEGER NOT NULL, `lockedUntil` INTEGER NOT NULL, PRIMARY KEY(`id`))")
                s.execSQL("CREATE TABLE IF NOT EXISTS `favorites` (`profileId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `refId` TEXT NOT NULL, `name` TEXT NOT NULL, `posterUri` TEXT, `addedAt` INTEGER NOT NULL, `playCmd` TEXT, `number` TEXT, `year` TEXT, `description` TEXT, `actors` TEXT, `director` TEXT, `genres` TEXT, `age` TEXT, `imdbRating` REAL, `kinopoiskRating` REAL, PRIMARY KEY(`profileId`, `kind`, `refId`), FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                s.execSQL("CREATE INDEX IF NOT EXISTS `index_favorites_profileId` ON `favorites` (`profileId`)")
                s.execSQL("CREATE TABLE IF NOT EXISTS `history` (`profileId` INTEGER NOT NULL, `resumeKey` TEXT NOT NULL, `kind` TEXT NOT NULL, `titleId` TEXT NOT NULL, `title` TEXT NOT NULL, `subtitle` TEXT, `posterUri` TEXT, `positionMs` INTEGER NOT NULL, `durationMs` INTEGER NOT NULL, `completed` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `playCmd` TEXT, PRIMARY KEY(`profileId`, `resumeKey`), FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                s.execSQL("CREATE INDEX IF NOT EXISTS `index_history_profileId_updatedAt` ON `history` (`profileId`, `updatedAt`)")
                s.execSQL("CREATE TABLE IF NOT EXISTS `pinned_categories` (`profileId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `categoryId` TEXT NOT NULL, `title` TEXT NOT NULL, `position` INTEGER NOT NULL, PRIMARY KEY(`profileId`, `kind`, `categoryId`), FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                s.execSQL("CREATE INDEX IF NOT EXISTS `index_pinned_categories_profileId` ON `pinned_categories` (`profileId`)")
                s.execSQL("CREATE TABLE IF NOT EXISTS `kids_allowed_categories` (`profileId` INTEGER NOT NULL, `categoryId` TEXT NOT NULL, `title` TEXT NOT NULL, PRIMARY KEY(`profileId`, `categoryId`), FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                s.execSQL("CREATE INDEX IF NOT EXISTS `index_kids_allowed_categories_profileId` ON `kids_allowed_categories` (`profileId`)")
                s.execSQL("CREATE TABLE IF NOT EXISTS `recent_searches` (`profileId` INTEGER NOT NULL, `text` TEXT NOT NULL, `lastUsedAt` INTEGER NOT NULL, PRIMARY KEY(`profileId`, `text`), FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                s.execSQL("CREATE INDEX IF NOT EXISTS `index_recent_searches_profileId_lastUsedAt` ON `recent_searches` (`profileId`, `lastUsedAt`)")
                s.execSQL("CREATE TABLE IF NOT EXISTS `catalog_titles` (`kind` TEXT NOT NULL, `id` TEXT NOT NULL, `name` TEXT NOT NULL, `nameKey` TEXT NOT NULL, `year` TEXT, `posterUri` TEXT, `cmd` TEXT, `age` TEXT, `categoryId` TEXT NOT NULL, `imdbRating` REAL, `kinopoiskRating` REAL, `genres` TEXT, `ord` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`kind`, `id`))")
                s.execSQL("CREATE INDEX IF NOT EXISTS `index_catalog_titles_categoryId` ON `catalog_titles` (`categoryId`)")
                s.execSQL("CREATE TABLE IF NOT EXISTS `index_progress` (`categoryId` TEXT NOT NULL, `nextPage` INTEGER NOT NULL, `totalItems` INTEGER NOT NULL, `done` INTEGER NOT NULL, PRIMARY KEY(`categoryId`))")
                s.execSQL("CREATE TABLE IF NOT EXISTS `viewing_stats` (`profileId` INTEGER NOT NULL, `kind` TEXT NOT NULL, `key` TEXT NOT NULL, `label` TEXT NOT NULL, `count` INTEGER NOT NULL, `lastAt` INTEGER NOT NULL, PRIMARY KEY(`profileId`, `kind`, `key`), FOREIGN KEY(`profileId`) REFERENCES `profiles`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE )")
                s.execSQL("CREATE INDEX IF NOT EXISTS `index_viewing_stats_profileId_kind` ON `viewing_stats` (`profileId`, `kind`)")
                s.execSQL("CREATE TABLE IF NOT EXISTS `title_tags` (`kind` TEXT NOT NULL, `id` TEXT NOT NULL, `tmdbId` INTEGER NOT NULL, `certLabel` TEXT, `certAge` INTEGER, `genres` TEXT, `language` TEXT, `rating` REAL, `keywords` TEXT, `flagged` INTEGER NOT NULL, `taggedAt` INTEGER NOT NULL, `imdbId` TEXT, `imdbScore` REAL, `rtScore` INTEGER, `omdbAt` INTEGER, PRIMARY KEY(`kind`, `id`))")
                s.execSQL("CREATE INDEX IF NOT EXISTS `index_title_tags_imdbId` ON `title_tags` (`imdbId`)")
                s.execSQL("INSERT INTO profiles (id, name, colorIndex, isKids, maxAgeLevel, showAdultCategories, createdAt) VALUES (1, 'Family', 0, 0, 8, 0, 1000)")
            }
            override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        helper.writableDatabase.close()
        helper.close()

        val migrated = Room.databaseBuilder(context, OpenStreamDb::class.java, dbFile.absolutePath)
            .addMigrations(OpenStreamDb.MIGRATION_8_9)
            .allowMainThreadQueries()
            .build()
        try {
            val migratedRepo = ProfileRepository(migrated)
            val profiles = migratedRepo.profiles()
            assertEquals(listOf("Family"), profiles.map { it.name })
            migratedRepo.hideCategory(1L, "LIVE", "12", "Sports")
            assertEquals(setOf("12"), migratedRepo.hiddenCategoryIds(1L, "LIVE"))
        } finally {
            migrated.close()
            dbFile.delete()
        }
    }
}
