package io.github.ravindren_sm.cindercast.data

import io.github.ravindren_sm.cindercast.provider.HttpProbe
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import io.github.ravindren_sm.cindercast.provider.RequestPacer
import io.github.ravindren_sm.cindercast.provider.SessionManager
import io.github.ravindren_sm.cindercast.provider.StalkerClient
import io.github.ravindren_sm.cindercast.provider.StalkerIdentity
import io.github.ravindren_sm.cindercast.provider.VodItem
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.atomic.AtomicInteger

class SearchSpeedupsTest {

    private val server = MockWebServer()

    @After fun tearDown() {
        server.shutdown()
    }

    private fun startPortal(vodCalls: AtomicInteger): PortalSession {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                return when (url.queryParameter("action")) {
                    "handshake" -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                    "get_profile" -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                    "get_ordered_list" -> {
                        if (url.queryParameter("type") == "vod") {
                            vodCalls.incrementAndGet()
                            MockResponse().setResponseCode(200).setBody(
                                """{"js":{"total_items":1,"max_page_items":14,"data":[{"id":"201","name":"Portal Movie","category_id":"2","rating_imdb":"7.5"}]}}""",
                            )
                        } else {
                            MockResponse().setResponseCode(200).setBody("""{"js":{"total_items":0,"max_page_items":14,"data":[]}}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(200).setBody("""{"js":{"data":[]}}""")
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

    private fun movie(id: String, name: String, categoryId: String) = VodItem(
        id = id, name = name, isSeries = false, isSeason = false, isEpisode = false,
        cmd = "ffmpeg http://127.0.0.1/$id", episodeNumbers = emptyList(), categoryId = categoryId,
    )

    @Test fun `ftsPrefixQuery sanitizes punctuation and formats multi-word prefixes`() {
        assertEquals("spider* man* 2023*", SearchSources.ftsPrefixQuery("spider man: (2023)"))
        assertEquals("residen* evil*", SearchSources.ftsPrefixQuery("residen evil"))
        assertNull(SearchSources.ftsPrefixQuery("! ?"))
        assertNull(SearchSources.ftsPrefixQuery("a"))
    }

    @Test fun `LRU cache serves repeated search with zero extra portal calls`() {
        val vodCalls = AtomicInteger(0)
        val session = startPortal(vodCalls)
        try {
            val catalog = SearchCatalog(session)
            val first = catalog.search("portal", nowMs = 1_000L) as CatalogResult.Ok
            val second = catalog.search("portal", nowMs = 2_000L) as CatalogResult.Ok
            assertEquals(1, first.value.movies.size)
            assertEquals(1, second.value.movies.size)
            assertEquals(1, vodCalls.get())

            catalog.clearCache()
            catalog.search("portal", nowMs = 3_000L)
            assertEquals(2, vodCalls.get())
        } finally {
            session.shutdown()
        }
    }

    @Test fun `localVodLookup skips portal VOD call on hit and falls back on empty`() {
        val vodCalls = AtomicInteger(0)
        val session = startPortal(vodCalls)
        try {
            val catalog = SearchCatalog(session)
            val localHit = catalog.search(
                query = "spider",
                localVodLookup = { _, _, _, _ -> listOf(movie("99", "Spider-Man", "2")) },
                nowMs = 1_000L,
            ) as CatalogResult.Ok
            assertEquals(1, localHit.value.movies.size)
            assertEquals("Spider-Man", localHit.value.movies.first().best.name)
            assertEquals(0, vodCalls.get())

            val fallback = catalog.search(
                query = "portal",
                localVodLookup = { _, _, _, _ -> emptyList() },
                nowMs = 2_000L,
            ) as CatalogResult.Ok
            assertTrue(fallback.value.movies.any { it.best.name == "Portal Movie" })
            assertEquals(1, vodCalls.get())
        } finally {
            session.shutdown()
        }
    }

    @Test fun `fallbackTokens extracts distinctive multi-word tokens longest-first`() {
        assertEquals(emptyList<String>(), SearchCatalog.fallbackTokens("return"))
        assertEquals(listOf("return"), SearchCatalog.fallbackTokens("return of ki"))
        assertEquals(listOf("rings", "lord"), SearchCatalog.fallbackTokens("lord of the rings"))
        assertEquals(listOf("the"), SearchCatalog.fallbackTokens("the of"))
    }

    @Test fun `multi-word portal search falls back to distinctive token and ranks Lord of the Rings above Rudra`() {
        val vodCalls = mutableListOf<String>()
        val items = listOf(
            """{"id":"1","name":"Rudra And Return of King Makoona","category_id":"2","rating_imdb":"5.2"}""",
            """{"id":"2","name":"The Lord of the Rings: The Return of the King","category_id":"2","rating_imdb":"9.0"}""",
            """{"id":"3","name":"Return to Oz","category_id":"2","rating_imdb":"6.7"}""",
            """{"id":"4","name":"Point of No Return","category_id":"2","rating_imdb":"6.1"}""",
        )
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                return when (url.queryParameter("action")) {
                    "handshake" -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"tok"}}""")
                    "get_profile" -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                    "get_ordered_list" -> {
                        if (url.queryParameter("type") == "vod") {
                            val needle = (url.queryParameter("search") ?: "").lowercase()
                            synchronized(vodCalls) { vodCalls += needle }
                            // Simulate a portal that only matches literal substrings (`LIKE '%search%'`).
                            val matched = items.filter { needle.isEmpty() || it.lowercase().contains(needle) }
                            val body = """{"js":{"total_items":${matched.size},"max_page_items":14,"data":[${matched.joinToString(",")}]}}"""
                            MockResponse().setResponseCode(200).setBody(body)
                        } else {
                            MockResponse().setResponseCode(200).setBody("""{"js":{"total_items":0,"max_page_items":14,"data":[]}}""")
                        }
                    }
                    else -> MockResponse().setResponseCode(200).setBody("""{"js":{"data":[]}}""")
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
        try {
            val catalog = SearchCatalog(session)
            val res = catalog.search("return of ki", nowMs = 1_000L) as CatalogResult.Ok
            val names = res.value.movies.map { it.best.name }
            assertEquals(listOf("return of ki", "return"), vodCalls)
            assertTrue("Expected LOTR in results, got $names", names.contains("The Lord of the Rings: The Return of the King"))
            assertTrue("Expected Rudra in results, got $names", names.contains("Rudra And Return of King Makoona"))
            assertEquals(2, names.size) // unrelated "Return to Oz" / "Point of No Return" filtered out
            assertEquals("The Lord of the Rings: The Return of the King", names.first())
        } finally {
            session.shutdown()
        }
    }
}
