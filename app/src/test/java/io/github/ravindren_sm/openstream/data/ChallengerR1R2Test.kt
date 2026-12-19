package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.profiles.ContinueItems
import io.github.ravindren_sm.openstream.profiles.db.HistoryEntity
import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.HttpProbe
import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.PortalSettings
import io.github.ravindren_sm.openstream.provider.RequestPacer
import io.github.ravindren_sm.openstream.provider.SessionManager
import io.github.ravindren_sm.openstream.provider.StalkerClient
import io.github.ravindren_sm.openstream.provider.StalkerIdentity
import io.github.ravindren_sm.openstream.provider.VodItem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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

/**
 * Gate 2 adversarial boundary, concurrency, and regression probes for R1 (Playback) & R2 (Discovery).
 */
class ChallengerR1R2Test {

    private class FakeHandle : MiniPlayerHandle {
        var playCalls = 0
        var pauseCalls = 0
        var releaseCalls = 0
        override fun play() { playCalls++ }
        override fun pause() { pauseCalls++ }
        override fun setMuted(muted: Boolean) {}
        override fun release() { releaseCalls++ }
    }

    private fun ch(id: String, num: String, name: String, cmd: String? = "ffmpeg http://127.0.0.1/$id") =
        LiveChannel(id, num, name, cmd)

    private fun vodItem(id: String, name: String, cmd: String? = null) = VodItem(
        id = id,
        name = name,
        isSeries = false,
        isSeason = false,
        isEpisode = true,
        cmd = cmd,
        episodeNumbers = emptyList(),
    )

    private fun hist(
        resumeKey: String,
        kind: String,
        titleId: String,
        completed: Boolean,
        updatedAt: Long,
    ) = HistoryEntity(
        profileId = 1L,
        resumeKey = resumeKey,
        kind = kind,
        titleId = titleId,
        title = "Title $titleId",
        subtitle = "Sub",
        posterUri = null,
        positionMs = if (completed) 0L else 60_000L,
        durationMs = 1_800_000L,
        completed = completed,
        updatedAt = updatedAt,
        playCmd = "/media/$resumeKey.mkv",
    )

    // ---- Probe 1: LiveMiniPlayerController handle replacement & release ----

    @Test
    fun `LiveMiniPlayerController releases prior distinct handle when startOrUpdate switches channel`() {
        val controller = LiveMiniPlayerController()
        val h1 = FakeHandle()
        val h2 = FakeHandle()
        val c1 = ch("1", "1", "One")
        val c2 = ch("2", "2", "Two")

        controller.startOrUpdate(c1, listOf(c1, c2), 0, "http://127.0.0.1/1.m3u8", handle = h1)
        assertEquals(0, h1.releaseCalls)

        controller.startOrUpdate(c2, listOf(c1, c2), 1, "http://127.0.0.1/2.m3u8", handle = h2)
        assertEquals(1, h1.releaseCalls)
        assertEquals(0, h2.releaseCalls)

        controller.stop()
        assertEquals(1, h2.releaseCalls)
    }

    // ---- Probe 2: StreamFallbackController & StreamHealthRegistry ----

    @Test
    fun `StreamFallbackController ranks mixed tags 4K-UHD then 1080p then 720p then SD then untagged and handles blank names`() {
        val untagged = ch("raw", "1", "ESPN")
        val sd = ch("sd", "2", "ESPN SD")
        val p720 = ch("720", "3", "ESPN 720p")
        val p1080 = ch("1080", "4", "ESPN 1080p")
        val uhd = ch("uhd", "5", "ESPN UHD")
        val k4 = ch("4k", "6", "ESPN 4K")

        val ctrl = StreamFallbackController(listOf(untagged, sd, p720, p1080, uhd, k4))
        val order = buildList {
            var cur = ctrl.current()
            while (cur != null) {
                add(cur.id)
                cur = ctrl.advanceOnFailure(cur.id)
            }
        }
        // Matches ChannelGrouping order: 4K/UHD -> FHD(1080p) -> HD(720p) -> SD -> untagged.
        assertEquals(listOf("4k", "uhd", "1080", "720", "sd", "raw"), order)

        // Blank names never crash and still fall back cleanly.
        val b1 = ch("b1", "10", "")
        val b2 = ch("b2", "20", "   ")
        val blankCtrl = StreamFallbackController(listOf(b2, b1))
        assertEquals("b1", blankCtrl.current()?.id)
        assertEquals("b2", blankCtrl.advanceOnFailure("b1")?.id)
        assertNull(blankCtrl.advanceOnFailure("b2"))
    }

    @Test
    fun `StreamFallbackController handles TTL expiry mid-session for pre-broken vs in-session-failed feeds`() {
        var nowMs = 1_000L
        val health = StreamHealthRegistry(ttlMs = 10_000L, nowMs = { nowMs })
        val k4 = ch("4k", "1", "Sports 4K")
        val fhd = ch("fhd", "2", "Sports FHD")
        val hd = ch("hd", "3", "Sports HD")

        // 4K was broken before this session opened.
        health.markFailed("4k")
        val ctrl = StreamFallbackController(listOf(hd, fhd, k4), health)
        assertEquals("fhd", ctrl.current()?.id)

        // Mid-session: 4K's TTL expires while watching FHD.
        nowMs += 10_000L
        assertFalse(health.isBroken("4k"))
        assertTrue(ctrl.hasAlternate())

        // If FHD now fails, 4K has recovered and can be tried; HD remains untried too.
        val next = ctrl.advanceOnFailure("fhd")
        assertEquals("4k", next?.id)

        // If 4K now fails in THIS session, advancing TTL does NOT re-try 4K inside the same session.
        val after4k = ctrl.advanceOnFailure("4k")
        assertEquals("hd", after4k?.id)
        nowMs += 20_000L
        assertNull(ctrl.advanceOnFailure("hd"))
        assertFalse(ctrl.hasAlternate())
    }

    // ---- Probe 3: tv_archive Catch-Up edge cases ----

    @Test
    fun `CatchUpPlayback handles archiveCmd null and id null with or without channel cmd and rejects non-archive`() {
        val nowSec = 1_700_100_000L
        val baseSec = GuideGrid.floorToSlot(nowSec)

        // Non-archive channels cannot scroll back even with large tvArchiveDurationHours or loaded past EPG.
        val earliestNonArchive = GuideGrid.earliestSec(nowSec, tvArchive = false, tvArchiveDurationHours = 96, minLoadedStartSec = nowSec - 7200)
        assertEquals(baseSec, earliestNonArchive)
        assertEquals(0, GuideGrid.minSlotOffset(baseSec, earliestNonArchive))
        assertEquals(0, GuideGrid.clampSlotOffset(-12, baseSec, earliestNonArchive))

        // archiveCmd == null && id == null && channel.cmd == null -> unavailable (returns null Target & Failed link).
        val archiveNoCmdCh = LiveChannel("1", "1", "Archive", cmd = null, tvArchive = true, tvArchiveDurationHours = 24)
        val progNoIds = EpgProgramme("Old Show", null, null, nowSec - 3600, nowSec - 1800, id = null, markArchive = true, archiveCmd = null)
        assertNull(CatchUpPlayback.archiveCmd(archiveNoCmdCh, progNoIds))
        assertNull(CatchUpPlayback.playTarget(archiveNoCmdCh, progNoIds))
        val catchUp = CatchUpPlayback { _, _ -> ArchiveLinkLookup.Answered(true, "http://127.0.0.1/arc.m3u8") }
        val res = catchUp.resolve(archiveNoCmdCh, progNoIds)
        assertTrue(res is StreamLink.Failed)
        assertEquals(CatchUpPlayback.UNAVAILABLE, (res as StreamLink.Failed).message)

        // archiveCmd == null && id == null && channel.cmd != null -> falls back to channel.cmd with KIND_CATCHUP.
        val archiveWithChCmd = LiveChannel("2", "2", "Archive", cmd = "ffmpeg http://127.0.0.1/2", tvArchive = true, tvArchiveDurationHours = 24)
        val target = CatchUpPlayback.playTarget(archiveWithChCmd, progNoIds)
        assertNotNull(target)
        assertEquals(CatchUpPlayback.KIND_CATCHUP, target!!.kind)
        assertEquals("catchup:2:${progNoIds.startSec}", target.resumeKey)
        assertTrue(catchUp.resolve(target) is StreamLink.Ok)
    }

    // ---- Probe 4: UpNextResolver & UpNextLogic edge cases ----

    @Test
    fun `UpNextLogic wraps across seasons after full season watched and skips middle completed episodes`() {
        val seasons = listOf(
            SeasonRef(vodItem("s1", "Season 1")),
            SeasonRef(vodItem("s2", "Season 2")),
            SeasonRef(vodItem("s3", "Season 3")),
        )
        val eps = mapOf(
            "s1" to listOf(EpisodeRef(vodItem("e1", "Episode 1", "/1")), EpisodeRef(vodItem("e2", "Episode 2", "/2"))),
            "s2" to listOf(EpisodeRef(vodItem("e3", "Episode 1", "/3")), EpisodeRef(vodItem("e4", "Episode 2", "/4")), EpisodeRef(vodItem("e5", "Episode 3", "/5"))),
            "s3" to listOf(EpisodeRef(vodItem("e6", "Episode 1", "/6"))),
        )

        // All episodes of Season 1 marked watched with identical updatedAt (like markSeasonWatched) -> wraps to S2E1.
        val s1Done = listOf(
            hist("sh1/s1/e1", "EPISODE", "sh1", completed = true, updatedAt = 1000L),
            hist("sh1/s1/e2", "EPISODE", "sh1", completed = true, updatedAt = 1000L),
        )
        val s2e1 = UpNextLogic.resolveFromHistory("sh1", s1Done, seasons, { eps[it.item.id] })
        assertEquals("sh1/s2/e3", s2e1?.resumeKey)

        // Middle of Season 2 watched earlier (S2E2 completed at 500L), S2E1 watched newest (2000L) -> skips S2E2, picks S2E3.
        val midSkipped = s1Done + listOf(
            hist("sh1/s2/e4", "EPISODE", "sh1", completed = true, updatedAt = 500L),
            hist("sh1/s2/e3", "EPISODE", "sh1", completed = true, updatedAt = 2000L),
        )
        val s2e3 = UpNextLogic.resolveFromHistory("sh1", midSkipped, seasons, { eps[it.item.id] })
        assertEquals("sh1/s2/e5", s2e3?.resumeKey)

        // Unfinished episode in Season 2 suppresses Up Next even if Season 1 was watched later.
        val unfinished = s1Done + listOf(
            hist("sh1/s2/e3", "EPISODE", "sh1", completed = false, updatedAt = 100L),
        )
        assertNull(UpNextLogic.resolveFromHistory("sh1", unfinished, seasons, { eps[it.item.id] }))
    }

    @Test
    fun `UpNextLogic ignores unfinished MOVIE rows that happen to share numeric titleId with a SHOW`() {
        val seasons = listOf(SeasonRef(vodItem("s1", "Season 1")))
        val eps = mapOf("s1" to listOf(EpisodeRef(vodItem("e1", "Episode 1", "/1")), EpisodeRef(vodItem("e2", "Episode 2", "/2"))))
        val rows = listOf(
            hist("m:42", "MOVIE", "42", completed = false, updatedAt = 900L),
            hist("42/s1/e1", "EPISODE", "42", completed = true, updatedAt = 800L),
        )
        val next = UpNextLogic.resolveFromHistory("42", rows, seasons, { eps[it.item.id] })
        assertNotNull("An unfinished MOVIE with the same numeric id must not suppress a SHOW's Up Next", next)
        assertEquals("42/s1/e2", next!!.resumeKey)
    }

    @Test
    fun `UpNextResolver handles concurrent resolveAll and invalidateShow calls safely`() = runBlocking {
        val server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val q = request.path.orEmpty()
                    return when {
                        "handshake" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                        "get_profile" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                        "get_ordered_list" in q -> {
                            val seasonId = Regex("[?&]season_id=([^&]*)").find(q)?.groupValues?.get(1) ?: "0"
                            when (seasonId) {
                                "0" -> MockResponse().setResponseCode(200).setBody(
                                    """{"js":{"total_items":"2","max_page_items":14,"data":[{"id":"s1","name":"Season 1","is_season":"1"},{"id":"s2","name":"Season 2","is_season":"1"}]}}"""
                                )
                                "s1" -> MockResponse().setResponseCode(200).setBody(
                                    """{"js":{"total_items":"1","max_page_items":14,"data":[{"id":"e1","name":"Episode 1","is_episode":"1","cmd":"/1.mkv"}]}}"""
                                )
                                "s2" -> MockResponse().setResponseCode(200).setBody(
                                    """{"js":{"total_items":"1","max_page_items":14,"data":[{"id":"e2","name":"Episode 1","is_episode":"1","cmd":"/2.mkv"}]}}"""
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

            val finished = listOf(hist("sh1/s1/e1", "EPISODE", "sh1", completed = true, updatedAt = 100L))
            val resolver = UpNextResolver(VodCatalog(session)) { _, _ -> finished }
            val results = (1..8).map { idx ->
                async(Dispatchers.Default) {
                    if (idx % 3 == 0) resolver.invalidateShow(1L, "sh1")
                    resolver.resolveAll(1L, finished, emptyList(), max = ContinueItems.MAX_TILES)
                }
            }.awaitAll()

            results.forEach { list ->
                assertEquals(1, list.size)
                assertEquals("sh1/s2/e2", list.single().resumeKey)
            }
        } finally {
            session.shutdown()
            server.shutdown()
        }
    }

    // ---- Probe 5: ChannelGrouping.collapseIncremental duplicate IDs vs duplicate names ----

    @Test
    fun `collapseIncremental deduplicates repeated IDs across pages and collapses duplicate names without shifting rows`() {
        val p1 = listOf(
            ch("10", "1", "Alpha HD"),
            ch("20", "2", "Beta HD"),
        )
        val step1 = ChannelGrouping.collapseIncremental(emptyList(), p1)
        assertEquals(listOf("alpha", "beta"), step1.map { it.key })

        // Page 2 repeats id "10" (pagination overlap), adds higher-quality "21" ("Beta 4K"), and adds "30" ("Gamma").
        val p2 = listOf(
            ch("10", "1", "Alpha HD"),
            ch("21", "99", "Beta 4K"),
            ch("30", "3", "Gamma"),
        )
        val step2 = ChannelGrouping.collapseIncremental(step1, p2)
        assertEquals(listOf("alpha", "beta", "gamma"), step2.map { it.key })
        assertEquals(listOf("10"), step2[0].feeds.map { it.id })
        assertEquals("21", step2[1].best.id)
        assertEquals(listOf("21", "20"), step2[1].feeds.map { it.id })
    }
}
