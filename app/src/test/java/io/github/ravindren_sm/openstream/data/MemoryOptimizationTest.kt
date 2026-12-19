package io.github.ravindren_sm.openstream.data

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
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.concurrent.atomic.AtomicLong

class MemoryOptimizationTest {

    private val server = MockWebServer()

    @After fun tearDown() {
        server.shutdown()
    }

    private fun connectedSession(): PortalSession {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                return when (url.queryParameter("action")) {
                    "handshake" -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok123"}}""")
                    "get_profile" -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                    "get_short_epg" -> {
                        val chId = url.queryParameter("ch_id") ?: "0"
                        MockResponse().setResponseCode(200).setBody(
                            """{"js":{"data":[{"id":"e$chId","name":"Show $chId","start_timestamp":1700000000,"stop_timestamp":1700003600}]}}""",
                        )
                    }
                    "get_simple_data_table" -> {
                        val page = url.queryParameter("p") ?: "1"
                        val body = if (page == "1") {
                            """{"js":{"data":[{"id":"a1","name":"Archive Show","start_timestamp":1700000000,"stop_timestamp":1700003600,"mark_archive":1}]}}"""
                        } else {
                            """{"js":{"data":[]}}"""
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
        val deadline = System.currentTimeMillis() + 3_000L
        while (session.status !is SessionStatus.Ready && System.currentTimeMillis() < deadline) {
            Thread.sleep(20)
        }
        return session
    }

    private fun channel(id: String) = LiveChannel(id, id, "Ch $id", "ffmpeg http://127.0.0.1/live/$id", tvArchive = true, tvArchiveDurationHours = 24)

    @Test fun `guide cache evicts oldest entries beyond maxGuideEntries`() {
        val session = connectedSession()
        val clock = AtomicLong(1_000L)
        try {
            val loader = GuideLoader(
                session = session,
                ttlMillis = 60_000L,
                nowMillis = clock::get,
                maxGuideEntries = 2,
                maxArchiveEntries = 2,
            )
            assertNotNull(loader.load(channel("1")))
            clock.set(2_000L)
            assertNotNull(loader.load(channel("2")))
            clock.set(3_000L)
            assertNotNull(loader.load(channel("3")))

            assertEquals(2, loader.cachedGuides().size)
            assertNull(loader.peek("1"))
            assertNotNull(loader.peek("2"))
            assertNotNull(loader.peek("3"))
        } finally {
            session.shutdown()
        }
    }

    @Test fun `archive cache evicts oldest entries beyond maxArchiveEntries`() {
        val session = connectedSession()
        val clock = AtomicLong(1_000L)
        try {
            val loader = GuideLoader(
                session = session,
                ttlMillis = 60_000L,
                nowMillis = clock::get,
                maxGuideEntries = 10,
                maxArchiveEntries = 2,
            )
            val ch = channel("10")
            assertNotNull(loader.loadArchiveDate(ch, "2026-12-01"))
            clock.set(2_000L)
            assertNotNull(loader.loadArchiveDate(ch, "2026-12-02"))
            clock.set(3_000L)
            assertNotNull(loader.loadArchiveDate(ch, "2026-12-03"))

            assertNull(loader.peekWithArchive("10", listOf("2026-12-01")))
            assertNotNull(loader.peekWithArchive("10", listOf("2026-12-02")))
            assertNotNull(loader.peekWithArchive("10", listOf("2026-12-03")))
        } finally {
            session.shutdown()
        }
    }

    @Test fun `trimStale drops expired entries while keeping fresh ones`() {
        val session = connectedSession()
        val clock = AtomicLong(1_000L)
        try {
            val loader = GuideLoader(
                session = session,
                ttlMillis = 10_000L,
                nowMillis = clock::get,
                maxGuideEntries = 10,
                maxArchiveEntries = 10,
            )
            assertNotNull(loader.load(channel("1")))
            assertNotNull(loader.loadArchiveDate(channel("1"), "2026-12-01"))
            clock.set(8_000L)
            assertNotNull(loader.load(channel("2")))
            assertNotNull(loader.loadArchiveDate(channel("2"), "2026-12-02"))

            clock.set(12_000L) // ch 1 expired (11s old), ch 2 fresh (4s old)
            loader.trimStale()

            assertEquals(1, loader.cachedGuides().size)
            assertNull(loader.peek("1"))
            assertNotNull(loader.peek("2"))
            assertNull(loader.peekWithArchive("1", listOf("2026-12-01")))
            assertNotNull(loader.peekWithArchive("2", listOf("2026-12-02")))
        } finally {
            session.shutdown()
        }
    }
}
