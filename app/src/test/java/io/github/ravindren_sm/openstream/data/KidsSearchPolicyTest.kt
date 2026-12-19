package io.github.ravindren_sm.openstream.data

import android.content.Context
import androidx.room.Room
import io.github.ravindren_sm.openstream.profiles.FavoritesState
import io.github.ravindren_sm.openstream.profiles.ProfileRepository
import io.github.ravindren_sm.openstream.profiles.db.CatalogTitleEntity
import io.github.ravindren_sm.openstream.profiles.db.OpenStreamDb
import io.github.ravindren_sm.openstream.provider.HttpProbe
import io.github.ravindren_sm.openstream.provider.PortalSettings
import io.github.ravindren_sm.openstream.provider.RequestPacer
import io.github.ravindren_sm.openstream.provider.SessionManager
import io.github.ravindren_sm.openstream.provider.StalkerClient
import io.github.ravindren_sm.openstream.provider.StalkerIdentity
import io.github.ravindren_sm.openstream.provider.VodItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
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
import java.util.concurrent.CopyOnWriteArrayList

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
class KidsSearchPolicyTest {
    private lateinit var context: Context
    private lateinit var db: OpenStreamDb
    private lateinit var repo: ProfileRepository
    private lateinit var server: MockWebServer
    private lateinit var session: PortalSession
    private lateinit var catalog: SearchCatalog
    private val searchPaths = CopyOnWriteArrayList<String>()

    @Volatile
    private var includeCategoryIdsInPortalSearch = true

    private val categories = listOf(
        VodCategory("10", "Action"),
        VodCategory("12", "Kids Animation"),
        VodCategory("15", "Family"),
        VodCategory("99", "Adult 18+"),
    )

    @Before
    fun setUp() {
        context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, OpenStreamDb::class.java)
            .allowMainThreadQueries()
            .build()
        repo = ProfileRepository(db)

        server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    val q = request.path.orEmpty()
                    return when {
                        "handshake" in q -> ok("""{"js":{"token":"t0k3n"}}""")
                        "get_profile" in q -> ok("""{"js":{"status":0}}""")
                        "type=itv" in q && "action=get_all_channels" in q -> ok(
                            """{"js":{"data":[{"id":"c1","number":"1","name":"Toy Channel","cmd":"ffmpeg http://stream.invalid/1"}]}}""",
                        )
                        "type=itv" in q && "action=get_ordered_list" in q -> ok(
                            """{"js":{"total_items":"1","max_page_items":14,"data":[{"id":"c1","number":"1","name":"Toy Channel","cmd":"ffmpeg http://stream.invalid/1"}]}}""",
                        )
                        "type=vod" in q && "action=get_ordered_list" in q -> {
                            searchPaths += q
                            val cat = Regex("[?&]category=([^&]+)").find(q)?.groupValues?.get(1) ?: "*"
                            ok(vodSearchResponse(cat))
                        }
                        else -> MockResponse().setResponseCode(404)
                    }
                }
            }
            start()
        }

        session = PortalSession(
            newManager = { s ->
                SessionManager(StalkerClient(s.portalUrl, s.mac, HttpProbe(RequestPacer(0)), StalkerIdentity.HONEST))
            },
            intervalMillis = 60_000,
        )
        catalog = SearchCatalog(session)
        connect()
    }

    @After
    fun tearDown() {
        session.shutdown()
        server.shutdown()
        db.close()
    }

    private fun ok(body: String) = MockResponse().setResponseCode(200).setBody(body)

    private fun connect() {
        val s = (PortalSettings.validate(server.url("/stalker_portal/c/").toString(), "00:1A:79:00:00:01") as PortalSettings.Result.Valid).settings
        session.configure(s)
        session.onForeground()
        val deadline = System.nanoTime() + 5_000_000_000L
        while (session.status !is SessionStatus.Ready) {
            check(System.nanoTime() < deadline) { "Timed out connecting fake portal" }
            Thread.sleep(10)
        }
    }

    private fun vodSearchResponse(cat: String): String {
        val catField12 = if (includeCategoryIdsInPortalSearch) ""","category_id":"12"""" else ""
        val catField10 = if (includeCategoryIdsInPortalSearch) ""","category_id":"10"""" else ""
        val catField15 = if (includeCategoryIdsInPortalSearch) ""","category_id":"15"""" else ""
        val items = when (cat) {
            "*" -> listOf(
                """{"id":"m1","name":"Toy Story","is_series":"0","age":"G","genres":"Animation","rating_imdb":"8.3"$catField12}""",
                """{"id":"m2","name":"Toy Thriller","is_series":"0","age":"PG-13","genres":"Thriller","rating_imdb":"7.5"$catField10}""",
                """{"id":"m3","name":"Toy Family","is_series":"0","age":"PG","genres":"Family","rating_imdb":"7.0"$catField15}""",
            )
            "12" -> listOf(
                """{"id":"m1","name":"Toy Story","is_series":"0","age":"G","genres":"Animation","rating_imdb":"8.3"$catField12}""",
            )
            "15" -> listOf(
                """{"id":"m3","name":"Toy Family","is_series":"0","age":"PG","genres":"Family","rating_imdb":"7.0"$catField15}""",
            )
            "10" -> listOf(
                """{"id":"m2","name":"Toy Thriller","is_series":"0","age":"PG-13","genres":"Thriller","rating_imdb":"7.5"$catField10}""",
            )
            else -> emptyList()
        }
        return """{"js":{"total_items":"${items.size}","max_page_items":14,"data":[${items.joinToString(",")}]}}"""
    }

    @Test
    fun `passesCategory enforces hidden categories and strict allowlist`() {
        val openPolicy = ContentPolicy()
        assertTrue(openPolicy.passesCategory("10"))
        assertTrue(openPolicy.passesCategory(null))

        val hiddenPolicy = ContentPolicy(hiddenCategoryIds = setOf("10"))
        assertFalse(hiddenPolicy.passesCategory("10"))
        assertTrue(hiddenPolicy.passesCategory("12"))
        assertTrue(hiddenPolicy.passesCategory(null))

        val emptyAllowlist = ContentPolicy(allowedCategoryIds = emptySet())
        assertFalse(emptyAllowlist.passesCategory("12"))
        assertFalse(emptyAllowlist.passesCategory(null))

        val allowlist = ContentPolicy(allowedCategoryIds = setOf("12", "15"), hiddenCategoryIds = setOf("15"))
        assertTrue(allowlist.passesCategory("12"))
        assertFalse(allowlist.passesCategory("15"))
        assertFalse(allowlist.passesCategory("10"))
        assertFalse(allowlist.passesCategory(null))
    }

    @Test
    fun `empty allowlist immediately returns 0 results without hitting global search`() {
        searchPaths.clear()
        val policy = ContentPolicy(
            kids = KidsRules(maxAge = 8),
            allowedCategoryIds = emptySet(),
        )
        val res = (catalog.search("toy", categories = categories, policy = policy) as CatalogResult.Ok).value
        assertTrue(res.isEmpty)
        assertTrue(searchPaths.isEmpty())
    }

    @Test
    fun `kids allowlist restricts global search and falls back only to allowlisted categories`() {
        includeCategoryIdsInPortalSearch = true
        searchPaths.clear()
        val policy = ContentPolicy(
            kids = KidsRules(maxAge = 8),
            allowedCategoryIds = setOf("12"),
        )
        val res1 = (catalog.search("toy", categories = categories, policy = policy) as CatalogResult.Ok).value
        assertEquals(listOf("m1"), res1.movies.map { it.best.id })
        assertTrue(res1.channels.isEmpty())

        // Now simulate a portal that omits category_id in global search results.
        includeCategoryIdsInPortalSearch = false
        searchPaths.clear()
        val res2 = (catalog.search("toy", categories = categories, policy = policy) as CatalogResult.Ok).value
        assertEquals(listOf("m1"), res2.movies.map { it.best.id })
        assertTrue(searchPaths.any { "category=12" in it })
        assertTrue(searchPaths.none { "category=10" in it || "category=99" in it })
    }

    @Test
    fun `relaxed search never relaxes kids allowlist, hidden categories, or kids rules`() {
        includeCategoryIdsInPortalSearch = true
        val policy = ContentPolicy(
            kids = KidsRules(maxAge = 8),
            allowedCategoryIds = setOf("12", "15"),
            hiddenCategoryIds = setOf("15"),
        )
        // Filter for Horror (matches nothing), triggering SearchResults.relaxed.
        val res = (catalog.search(
            query = "toy",
            filters = SearchFilters(genres = setOf("Horror")),
            categories = categories,
            policy = policy,
        ) as CatalogResult.Ok).value

        assertTrue(res.relaxed)
        // Only "m1" (category 12, G) survives; "m3" (hidden category 15) and "m2" (non-allowlisted 10, PG-13) never leak.
        assertEquals(listOf("m1"), res.movies.map { it.best.id })
        assertTrue(res.channels.isEmpty())
    }

    @Test
    fun `allowLive is always false for kids profiles even with LIVE scope`() {
        val policy = ContentPolicy(
            kids = KidsRules(maxAge = 8),
            allowedCategoryIds = setOf("12"),
        )
        val res = (catalog.search(
            query = "toy",
            filters = SearchFilters(scope = SearchScope.LIVE),
            categories = categories,
            policy = policy,
        ) as CatalogResult.Ok).value
        assertTrue(res.channels.isEmpty())
        assertTrue(res.programs.isEmpty())
    }

    @Test
    fun `SearchSources and SavedSearchRunner enforce allowlist, hidden categories, and kids rules on local index`() = runBlocking {
        val profile = repo.create("Kiddo", 0, isKids = true, maxAgeLevel = 8)
        db.catalogIndex().putTitles(
            listOf(
                CatalogTitleEntity("MOVIE", "1", "Toy Story", "toy story", "1995", null, "/1.mp4", "G", "12", 8.3, null, "Animation", 0),
                CatalogTitleEntity("MOVIE", "2", "Toy Hidden", "toy hidden", "2020", null, "/2.mp4", "G", "15", 7.1, null, "Family", 1),
                CatalogTitleEntity("MOVIE", "3", "Toy Adult", "toy adult", "2021", null, "/3.mp4", "R", "10", 7.8, null, "Action", 2),
                CatalogTitleEntity("MOVIE", "4", "Toy Unrated", "toy unrated", "2022", null, "/4.mp4", null, "12", 7.0, null, "Family", 3),
            ),
        )

        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.Unconfined)
        try {
            val favs = FavoritesState(repo, { profile.id }, scope)
            val sources = SearchSources(repo, favs, db.catalogIndex()) { listOf("Toy Channel") }

            val emptyRes = sources.suggestions(
                profile.id,
                "toy",
                ContentPolicy(kids = KidsRules(8), allowedCategoryIds = emptySet()),
            )
            assertTrue(emptyRes.none { it.source == SuggestionSource.TITLE || it.source == SuggestionSource.CHANNEL })

            val policy = ContentPolicy(
                kids = KidsRules(8),
                allowedCategoryIds = setOf("12", "15"),
                hiddenCategoryIds = setOf("15"),
            )
            val allowedRes = sources.suggestions(profile.id, "toy", policy)
            assertEquals(listOf("Toy Story"), allowedRes.filter { it.source == SuggestionSource.TITLE }.map { it.text })
            assertTrue(allowedRes.none { it.source == SuggestionSource.CHANNEL })

            val runner = SavedSearchRunner(db.catalogIndex())
            val saved = SavedSearch("s1", "Toys", yearFrom = 1990)
            assertTrue(runner.run(saved, policy = ContentPolicy(kids = KidsRules(8), allowedCategoryIds = emptySet())).items.isEmpty())
            val savedRes = runner.run(saved, policy = policy)
            assertEquals(listOf("1"), savedRes.items.map { it.id })
        } finally {
            scope.cancel()
        }
    }
}
