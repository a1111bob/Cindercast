package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.HttpProbe
import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.PortalSettings
import io.github.ravindren_sm.openstream.provider.RequestPacer
import io.github.ravindren_sm.openstream.provider.SessionManager
import io.github.ravindren_sm.openstream.provider.StalkerClient
import io.github.ravindren_sm.openstream.provider.StalkerIdentity
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CopyOnWriteArrayList

class CatchUpPlaybackTest {

    private val server = MockWebServer()

    @After fun tearDown() {
        server.shutdown()
    }

    private fun connectedSession(requests: MutableList<String>, archiveUrl: String? = "http://127.0.0.1:9999/archive/stream.m3u8"): PortalSession {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                requests += "${url.queryParameter("type")}:${url.queryParameter("action")}"
                return when (url.queryParameter("action")) {
                    "handshake" -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok123"}}""")
                    "get_profile" -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                    "create_link" -> {
                        val body = if (archiveUrl != null) {
                            """{"js":{"cmd":"ffmpeg $archiveUrl","error":""}}"""
                        } else {
                            """{"js":{"cmd":"","error":"nothing_to_play"}}"""
                        }
                        MockResponse().setResponseCode(200).setBody(body)
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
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
        val valid = PortalSettings.validate(portalUrl, "00:1A:79:00:00:01") as PortalSettings.Result.Valid
        session.configure(valid.settings)
        session.onForeground()
        // Wait briefly for single-thread executor to complete handshake + profile.
        val deadline = System.currentTimeMillis() + 3_000L
        while (session.status !is SessionStatus.Ready && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        return session
    }

    @Test fun `archiveCmd prioritizes archiveCmd then id then channel cmd and rejects non-archive`() {
        val archiveCh = LiveChannel("10", "10", "News", "ffmpeg http://127.0.0.1/live/10", tvArchive = true, tvArchiveDurationHours = 48)
        val plainCh = LiveChannel("11", "11", "Plain", "ffmpeg http://127.0.0.1/live/11", tvArchive = false)

        val pWithCmd = EpgProgramme("Show", null, null, 1_700_000_000, 1_700_003_600, id = "pid", markArchive = true, archiveCmd = "arc_cmd")
        val pWithId = EpgProgramme("Show", null, null, 1_700_000_000, 1_700_003_600, id = "pid", markArchive = true, archiveCmd = null)
        val pFallback = EpgProgramme("Show", null, null, 1_700_000_000, 1_700_003_600, id = null, markArchive = false, archiveCmd = null)

        assertEquals("arc_cmd", CatchUpPlayback.archiveCmd(archiveCh, pWithCmd))
        assertEquals("pid", CatchUpPlayback.archiveCmd(archiveCh, pWithId))
        assertEquals("ffmpeg http://127.0.0.1/live/10", CatchUpPlayback.archiveCmd(archiveCh, pFallback))
        assertNull(CatchUpPlayback.archiveCmd(plainCh, pFallback))
    }

    @Test fun `resolves tv_archive link through PortalSession with forced_storage 0`() {
        val requests = CopyOnWriteArrayList<String>()
        val session = connectedSession(requests)
        try {
            val catchUp = CatchUpPlayback(session)
            val ch = LiveChannel("42", "42", "Sports", "ffmpeg http://127.0.0.1/live/42", tvArchive = true, tvArchiveDurationHours = 24)
            val prog = EpgProgramme("Match", null, null, 1_700_000_000, 1_700_003_600, id = "501", markArchive = true, archiveCmd = "arc_501")

            val link = catchUp.resolve(ch, prog)
            assertTrue(link is StreamLink.Ok)
            assertTrue(requests.contains("tv_archive:create_link"))

            val target = CatchUpPlayback.playTarget(ch, prog)!!
            assertEquals(CatchUpPlayback.KIND_CATCHUP, target.kind)
            assertTrue(catchUp.resolve(target) is StreamLink.Ok)
        } finally {
            session.shutdown()
        }
    }

    @Test fun `returns fixed unavailable message when archive missing or portal returns no link`() {
        val requests = CopyOnWriteArrayList<String>()
        val session = connectedSession(requests, archiveUrl = null)
        try {
            val catchUp = CatchUpPlayback(session)
            val ch = LiveChannel("42", "42", "Sports", "ffmpeg http://127.0.0.1/live/42", tvArchive = true, tvArchiveDurationHours = 24)
            val prog = EpgProgramme("Match", null, null, 1_700_000_000, 1_700_003_600, id = "501", markArchive = true)

            val failed = catchUp.resolve(ch, prog)
            assertTrue(failed is StreamLink.Failed)
            assertEquals(CatchUpPlayback.UNAVAILABLE, (failed as StreamLink.Failed).message)

            val noArchiveCh = LiveChannel("99", "99", "NoArchive", null, tvArchive = false)
            val noArchiveProg = EpgProgramme("Old", null, null, 1_700_000_000, 1_700_003_600, markArchive = false)
            val rejected = catchUp.resolve(noArchiveCh, noArchiveProg)
            assertTrue(rejected is StreamLink.Failed)
            assertEquals(CatchUpPlayback.UNAVAILABLE, (rejected as StreamLink.Failed).message)
        } finally {
            session.shutdown()
        }
    }
}
