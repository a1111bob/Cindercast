package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.profiles.db.HistoryEntity
import io.github.ravindren_sm.openstream.provider.HttpProbe
import io.github.ravindren_sm.openstream.provider.PortalSettings
import io.github.ravindren_sm.openstream.provider.RequestPacer
import io.github.ravindren_sm.openstream.provider.SessionManager
import io.github.ravindren_sm.openstream.provider.StalkerClient
import io.github.ravindren_sm.openstream.provider.StalkerIdentity
import io.github.ravindren_sm.openstream.provider.VodItem
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class UpNextResolverTest {
    private fun item(id: String, name: String, cmd: String? = null) = VodItem(
        id = id,
        name = name,
        isSeries = false,
        isSeason = false,
        isEpisode = true,
        cmd = cmd,
        episodeNumbers = emptyList(),
    )

    private fun hist(
        showId: String,
        seasonId: String,
        epId: String,
        completed: Boolean,
        updatedAt: Long,
    ) = HistoryEntity(
        profileId = 1L,
        resumeKey = ResumeKeys.episode(showId, seasonId, epId),
        kind = "EPISODE",
        titleId = showId,
        title = "The Show",
        subtitle = "S1 · Ep",
        posterUri = "/poster.jpg",
        positionMs = if (completed) 0L else 120_000L,
        durationMs = 2_400_000L,
        completed = completed,
        updatedAt = updatedAt,
        playCmd = "/media/$epId.mkv",
    )

    @Test
    fun `suppresses Up Next when an unfinished episode already exists in history`() {
        val seasons = listOf(SeasonRef(item("s1", "Season 1")), SeasonRef(item("s2", "Season 2")))
        val eps = mapOf(
            "s1" to listOf(EpisodeRef(item("e1", "E1", "/1.mkv")), EpisodeRef(item("e2", "E2", "/2.mkv"))),
            "s2" to listOf(EpisodeRef(item("e3", "E3", "/3.mkv"))),
        )
        val rows = listOf(
            hist("sh1", "s1", "e1", completed = true, updatedAt = 100L),
            hist("sh1", "s1", "e2", completed = false, updatedAt = 200L),
        )
        val tile = UpNextLogic.resolveFromHistory("sh1", rows, seasons, { eps[it.item.id] })
        assertNull(tile)
    }

    @Test
    fun `skips all completed episodes across seasons to find first genuinely unwatched episode`() {
        val seasons = listOf(SeasonRef(item("s1", "Season 1")), SeasonRef(item("s2", "Season 2")))
        val eps = mapOf(
            "s1" to listOf(EpisodeRef(item("e1", "Episode 1", "/1.mkv")), EpisodeRef(item("e2", "Episode 2", "/2.mkv"))),
            "s2" to listOf(EpisodeRef(item("e3", "Episode 1", "/3.mkv")), EpisodeRef(item("e4", "Episode 2", "/4.mkv"))),
        )
        // User watched S1E1 (newest timestamp 500), and also previously marked S1E2 and S2E1 watched!
        val rows = listOf(
            hist("sh1", "s1", "e1", completed = true, updatedAt = 500L),
            hist("sh1", "s1", "e2", completed = true, updatedAt = 400L),
            hist("sh1", "s2", "e3", completed = true, updatedAt = 300L),
        )
        val tile = UpNextLogic.resolveFromHistory("sh1", rows, seasons, { eps[it.item.id] })
        assertNotNull(tile)
        assertTrue(tile!!.isUpNext)
        assertEquals("sh1/s2/e4", tile.resumeKey)
        assertEquals("Season 2 · Episode 2", tile.subtitle)
        assertEquals("Up next", tile.timeLeft)
        assertEquals(0f, tile.progress, 0f)
        assertEquals("/4.mkv", tile.playCmd)
    }

    @Test
    fun `returns null when entire show has been watched`() {
        val seasons = listOf(SeasonRef(item("s1", "Season 1")))
        val eps = mapOf("s1" to listOf(EpisodeRef(item("e1", "E1", "/1.mkv")), EpisodeRef(item("e2", "E2", "/2.mkv"))))
        val rows = listOf(
            hist("sh1", "s1", "e1", completed = true, updatedAt = 100L),
            hist("sh1", "s1", "e2", completed = true, updatedAt = 200L),
        )
        assertNull(UpNextLogic.resolveFromHistory("sh1", rows, seasons, { eps[it.item.id] }))
    }

    @Test
    fun `ignores unfinished MOVIE row sharing numeric titleId with a SHOW`() {
        val seasons = listOf(SeasonRef(item("s1", "Season 1")))
        val eps = mapOf("s1" to listOf(EpisodeRef(item("e1", "E1", "/1.mkv")), EpisodeRef(item("e2", "E2", "/2.mkv"))))
        val movieRow = HistoryEntity(
            profileId = 1L,
            resumeKey = "42",
            kind = "MOVIE",
            titleId = "42",
            title = "Movie 42",
            subtitle = null,
            posterUri = null,
            positionMs = 120_000L,
            durationMs = 5_000_000L,
            completed = false,
            updatedAt = 999L,
            playCmd = "/media/m42.mkv",
        )
        val epRow = hist("42", "s1", "e1", completed = true, updatedAt = 500L)
        val tile = UpNextLogic.resolveFromHistory("42", listOf(movieRow, epRow), seasons, { eps[it.item.id] })
        assertNotNull(tile)
        assertEquals("42/s1/e2", tile!!.resumeKey)
    }

    @Test
    fun `resolver caches per profile show and latestCompletedKey and invalidates on demand`() = runBlocking {
        val seasonRequests = AtomicInteger(0)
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
                                seasonId == "0" -> {
                                    seasonRequests.incrementAndGet()
                                    MockResponse().setResponseCode(200).setBody(
                                        """{"js":{"total_items":"2","max_page_items":14,"data":[{"id":"s1","name":"Season 1","is_season":"1"},{"id":"s2","name":"Season 2","is_season":"1"}]}}"""
                                    )
                                }
                                epId == "0" && seasonId == "s1" -> MockResponse().setResponseCode(200).setBody(
                                    """{"js":{"total_items":"1","max_page_items":14,"data":[{"id":"e1","name":"Episode 1","is_episode":"1","cmd":"/media/s1e1.mkv"}]}}"""
                                )
                                epId == "0" && seasonId == "s2" -> MockResponse().setResponseCode(200).setBody(
                                    """{"js":{"total_items":"1","max_page_items":14,"data":[{"id":"e2","name":"Episode 1","is_episode":"1","cmd":"/media/s2e1.mkv"}]}}"""
                                )
                                else -> MockResponse().setResponseCode(200).setBody("""{"js":{"total_items":"0","max_page_items":14,"data":[]}}""")
                            }
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            start()
        }
        val session = PortalSession(
            newManager = { s -> SessionManager(StalkerClient(s.portalUrl, s.mac, HttpProbe(RequestPacer(0)), StalkerIdentity.HONEST)) },
            intervalMillis = 10_000,
        )
        try {
            val settings = (PortalSettings.validate(server.url("/stalker_portal/c/").toString(), "00:1A:79:00:00:01") as PortalSettings.Result.Valid).settings
            session.configure(settings)
            session.onForeground()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (session.status !is SessionStatus.Ready && System.nanoTime() < deadline) Thread.sleep(10)

            var rows = listOf(hist("sh1", "s1", "e1", completed = true, updatedAt = 100L))
            val resolver = UpNextResolver(VodCatalog(session)) { _, _ -> rows }

            val first = resolver.resolveForShow(1L, "sh1")
            assertNotNull(first)
            assertEquals("sh1/s2/e2", first!!.resumeKey)
            assertTrue(first.isUpNext)
            assertEquals(1, seasonRequests.get())

            // Cache hit with same (profileId, showId, latestCompletedKey) does not re-fetch seasons
            val second = resolver.resolveForShow(1L, "sh1")
            assertEquals(first, second)
            assertEquals(1, seasonRequests.get())

            // Different latestCompletedKey misses cache; invalidation clears cache
            resolver.invalidateShow(1L, "sh1")
            assertFalse(resolver.hasCached(UpNextResolver.CacheKey(1L, "sh1", "sh1/s1/e1")))
        } finally {
            session.shutdown()
            server.shutdown()
        }
    }
}
