package io.github.ravindren_sm.cindercast.ui

import android.content.Context
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.github.ravindren_sm.cindercast.data.PortalSession
import io.github.ravindren_sm.cindercast.data.SessionStatus
import io.github.ravindren_sm.cindercast.data.SettingsStore
import io.github.ravindren_sm.cindercast.data.UpdateChecker
import io.github.ravindren_sm.cindercast.nav.Route
import io.github.ravindren_sm.cindercast.nav.tabFocusId
import io.github.ravindren_sm.cindercast.profiles.Kinds
import io.github.ravindren_sm.cindercast.profiles.ProfileRepository
import io.github.ravindren_sm.cindercast.profiles.db.CatalogTitleEntity
import io.github.ravindren_sm.cindercast.profiles.db.CindercastDb
import io.github.ravindren_sm.cindercast.provider.AesGcmBox
import io.github.ravindren_sm.cindercast.provider.HttpProbe
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import io.github.ravindren_sm.cindercast.provider.RequestPacer
import io.github.ravindren_sm.cindercast.provider.SessionManager
import io.github.ravindren_sm.cindercast.provider.StalkerClient
import io.github.ravindren_sm.cindercast.provider.StalkerIdentity
import io.github.ravindren_sm.cindercast.ui.screens.SEARCH_INPUT_ID
import io.github.ravindren_sm.cindercast.ui.theme.CindercastTheme
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import javax.crypto.KeyGenerator

/**
 * Walks every main screen of the whole app with the remote's four direction keys, against a stand-in portal with invented
 * data. From every element on the screen each key is pressed once. A screen fails when a key loses the focus, when Up or
 * Down jumps over an element lying directly in its way, or when an element on the screen cannot be reached at all.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
@OptIn(ExperimentalTestApi::class)
class ScreenFocusCrawlTest {
    @get:Rule val rule = createComposeRule()
    private lateinit var context: Context
    private lateinit var db: CindercastDb
    private lateinit var server: MockWebServer
    private lateinit var session: PortalSession
    private lateinit var back: OnBackPressedDispatcher

    // ---- the walk

    private fun nodes(): List<SemanticsNode> =
        rule.onAllNodes(SemanticsMatcher("focusable with an id") { it.config.contains(SemanticsProperties.Focused) && it.config.contains(SemanticsProperties.TestTag) })
            .fetchSemanticsNodes().filter { it.boundsInRoot.width > 1f && it.boundsInRoot.height > 1f }
    private val SemanticsNode.tag: String get() = config[SemanticsProperties.TestTag]
    private fun focused(): String? = nodes().firstOrNull { it.config[SemanticsProperties.Focused] }?.tag

    private fun skipped(from: Rect, to: Rect, others: Map<String, Rect>, down: Boolean): List<String> = others.filter { (_, m) ->
        val beside = m.left >= from.right || m.right <= from.left
        val between = if (down) m.top >= from.bottom - 4 && m.bottom <= to.top + 4 else m.bottom <= from.top + 4 && m.top >= to.bottom - 4
        !beside && between
    }.keys.toList()

    /** Crawls the elements [inScope] and returns what is wrong, one line each. */
    private fun crawl(inScope: (String) -> Boolean = { !it.startsWith("nav-") }): List<String> {
        val start = focused() ?: return listOf("nothing is focused at the start")
        val shown = nodes().map { it.tag }.filter(inScope).toSet()
        val problems = mutableListOf<String>()
        val edges = HashMap<String, MutableSet<String>>()
        val queue = ArrayDeque(listOf(start) + shown)
        val done = HashSet<String>()
        while (queue.isNotEmpty() && done.size < MAX_ELEMENTS) {
            val id = queue.removeFirst()
            if (!done.add(id)) continue
            for ((name, key) in KEYS) {
                if (rule.onAllNodesWithTag(id).fetchSemanticsNodes().size != 1) break      // scrolled away or replaced
                rule.onNodeWithTag(id).requestFocus()
                rule.waitForIdle()
                val before = nodes().associate { it.tag to it.boundsInRoot }
                val from = before[id] ?: break
                rule.onRoot().performKeyInput { pressKey(key) }
                rule.waitForIdle()
                val to = focused()
                if (to == null) { problems += "$name from $id: focus lost"; continue }
                if (to == id) continue
                edges.getOrPut(id) { mutableSetOf() } += to
                if (inScope(to)) queue += to
                val target = before[to]
                if (target != null && inScope(id) && (key == Key.DirectionDown || key == Key.DirectionUp)) {
                    skipped(from, target, before.filterKeys { inScope(it) && it != id && it != to }, key == Key.DirectionDown).forEach { problems += "$name from $id to $to skips $it" }
                }
            }
        }
        val reached = HashSet<String>()
        val walk = ArrayDeque(listOf(start))
        while (walk.isNotEmpty()) { val n = walk.removeFirst(); if (reached.add(n)) walk += edges[n].orEmpty() }
        problems += (shown - reached).map { "$it cannot be reached" }
        println("crawled ${done.size} elements, ${edges.values.sumOf { it.size }} moves")
        return problems.distinct()
    }

    private fun assertClean(inScope: (String) -> Boolean = { !it.startsWith("nav-") }) = assertEquals("", crawl(inScope).joinToString("\n"))

    // ---- the app, on one screen

    @Before fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        listOf("browse", "profiles", "updates", "search", "saved_searches", "player_prefs", "player").forEach { context.getSharedPreferences(it, Context.MODE_PRIVATE).edit().clear().commit() }
        db = Room.inMemoryDatabaseBuilder(context, CindercastDb::class.java).allowMainThreadQueries().build()
        server = MockWebServer().apply { dispatcher = Portal; start() }
    }

    @After fun tearDown() { session.shutdown(); server.shutdown(); db.close() }

    private fun open(route: Route, waitFor: String? = null, watched: Int = 0, defaults: String? = null, updates: UpdateChecker? = null) {
        val repo = ProfileRepository(db)
        runBlocking {
            val p = repo.create("Tester", 0, isKids = false)
            repo.setFavorite(p.id, Kinds.CHANNEL, "7", "Channel 7", null, true)
            repo.setFavorite(p.id, Kinds.MOVIE, "10-1", "Movie 1", null, true)
            repo.recordSearch(p.id, "movie")
            defaults?.let { context.getSharedPreferences("search", Context.MODE_PRIVATE).edit().putString("default_filters", it).putBoolean("p${p.id}.apply_defaults", true).commit() }
            repo.recordProgress(p.id, "10-2", Kinds.MOVIE, "10-2", "Movie 2", null, null, 600_000, 6_000_000, playCmd = "/m")
            repeat(watched) { repo.recordProgress(p.id, "11-$it", Kinds.MOVIE, "11-$it", "Watched $it", null, null, 5_990_000, 6_000_000, playCmd = "/m") }
            db.catalogIndex().putTitles(List(9) { CatalogTitleEntity("MOVIE", "10-$it", "Movie $it", "movie $it", "2020", null, "/m$it", "PG", "10", 7.0, null, "Comedy", it) })
        }
        val box = AesGcmBox(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())
        val store = SettingsStore(File(context.cacheDir, "crawl_${System.nanoTime()}.bin"), box)
        val settings = (PortalSettings.validate(server.url("/stalker_portal/c/").toString(), "00:1A:79:00:00:01") as PortalSettings.Result.Valid).settings
        store.save(settings)
        session = PortalSession(newManager = { s -> SessionManager(StalkerClient(s.portalUrl, s.mac, HttpProbe(RequestPacer(0)), StalkerIdentity.HONEST)) }, intervalMillis = 60_000)
        session.configure(settings); session.onForeground()
        val deadline = System.nanoTime() + 5_000_000_000L
        while (session.status !is SessionStatus.Ready && System.nanoTime() < deadline) Thread.sleep(10)
        rule.setContent {
            back = LocalOnBackPressedDispatcherOwner.current!!.onBackPressedDispatcher
            CindercastTheme { AppShell(store = store, session = session, onExit = {}, db = db, tagKeyBox = box, initialRouteOverride = Route.HOME, skipInitialUpdateCheck = true, updateChecker = updates) }
        }
        await(tabFocusId(route))
        rule.onNodeWithTag(tabFocusId(route)).performClick()
        waitFor?.let(::await)
        settle()
    }

    private fun await(id: String) = rule.waitUntil(10_000) { rule.onAllNodesWithTag(id).fetchSemanticsNodes().isNotEmpty() }
    private fun settle() { repeat(5) { Thread.sleep(60); rule.mainClock.advanceTimeBy(400); rule.waitForIdle() } }
    private fun select(id: String) { await(id); rule.onNodeWithTag(id).performClick(); settle() }

    /** Rows scrolled partly under the tab bar: walking back up must stop at each row before the tab bar. */
    @Test fun homeWithManyRowsWalksUpTheWayItCameDown() {
        open(Route.HOME, "home-door-0", watched = 6)
        await("home-rw-0")
        rule.onNodeWithTag("home-cw-0").requestFocus(); settle()
        fun walk(key: Key): List<String> {
            val seen = mutableListOf(focused().orEmpty())
            while (seen.size < 12) {
                rule.onRoot().performKeyInput { pressKey(key) }; settle()
                val now = focused().orEmpty()
                if (now == seen.last() || now.startsWith("nav-")) break
                seen += now
            }
            return seen
        }
        val down = walk(Key.DirectionDown)
        assertEquals(down.reversed(), walk(Key.DirectionUp))
        assert(down.size >= 4) { "too few rows to scroll: $down" }
    }

    @Test fun home() { open(Route.HOME, "home-door-0"); assertClean() }
    /** Moves the highlight to [id] and presses Select, as a remote does. */
    private fun press(id: String) { rule.onNodeWithTag(id).requestFocus(); settle(); rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }; settle() }

    /** Closing the saved-search editor used to throw the highlight to the tab bar. */
    @Test fun closingTheSavedSearchEditorReturnsToItsButton() {
        open(Route.SAVED, "saved-new")
        for (leave in listOf<() -> Unit>({ rule.runOnUiThread { back.onBackPressed() } }, { press("ss-cancel") })) {
            press("saved-new"); await("ss-name"); settle()
            leave(); settle()
            assertEquals("saved-new", focused())
        }
    }

    /** Every dialog hands the highlight back to the row that opened it (the PIN pad and the backup dialogs did not). */
    @Test fun closingASettingsDialogReturnsToItsRow() {
        open(Route.SETTINGS, "setting-rail-0")
        for ((page, row) in listOf("setting-rail-7" to "setting-0", "setting-rail-7" to "setting-1", "setting-rail-0" to "setting-1")) {
            press(page)
            press(row)
            assertTrue("$page $row opened nothing", focused() != row)
            rule.runOnUiThread { back.onBackPressed() }; settle()
            assertEquals("$page $row", row, focused())
        }
    }

    @Test fun searchEmpty() { open(Route.SEARCH, "search-sug-0"); assertClean() }

    @Test fun searchWithResultsAndSuggestions() {
        open(Route.SEARCH, SEARCH_INPUT_ID)
        rule.onNodeWithTag(SEARCH_INPUT_ID).performClick(); settle()
        rule.onNode(hasSetTextAction()).performTextInput("movi")
        rule.onNode(hasSetTextAction()).performImeAction()
        await("search-mv-0"); settle()
        assertClean()
    }

    /** Choosing a suggested title used to put its name in the box and search again, so its page took several more steps. */
    @Test fun choosingASuggestedTitleOpensItsPageAndBackReturnsToIt() {
        open(Route.SEARCH, SEARCH_INPUT_ID)
        rule.onNodeWithTag(SEARCH_INPUT_ID).performClick(); settle()
        rule.onNode(hasSetTextAction()).performTextInput("movi")
        await("search-mv-0"); settle()
        val row = nodes().map { it.tag }.first { id -> id.startsWith("search-sug-") && rule.onAllNodes(hasTestTag(id) and hasText("Movie", substring = false)).fetchSemanticsNodes().isNotEmpty() }
        repeat(8) { if (focused() != row) { rule.onRoot().performKeyInput { pressKey(Key.DirectionDown) }; settle() } }
        assertEquals(row, focused())
        rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        await("detail-play"); settle()
        rule.runOnUiThread { back.onBackPressed() }
        await(row); settle()
        assertEquals(row, focused())
        rule.onNodeWithTag(SEARCH_INPUT_ID).assert(hasText("movi"))
    }

    @Test fun searchWithAFilterOn() {
        open(Route.SEARCH, SEARCH_INPUT_ID)
        select("search-filter-subs")
        await("search-filter-save")
        rule.onNodeWithTag(SEARCH_INPUT_ID).requestFocus(); settle()
        assertClean()
    }

    @Test fun everyFilterList() {
        open(Route.SEARCH, SEARCH_INPUT_ID)
        for (f in listOf("type", "quality", "year", "age", "language", "genre", "category", "rating")) {
            val behind = nodes().map { it.tag }.toSet()
            select("search-filter-$f")
            assertEquals("list of $f", "", crawl { it !in behind && !it.startsWith("nav-") }.joinToString("\n"))
            nodes().map { it.tag }.first { it !in behind }.let { select(it) }      // the first row is Done
        }
    }

    @Test fun movies() { open(Route.MOVIES, "title-0"); assertClean() }
    /** Saved defaults narrow the category list: the screen has to say so, and one press has to bring everything back. */
    @Test fun moviesNarrowedBySavedDefaultsSaySoAndCanShowEverything() {
        open(Route.MOVIES, "defaults-notice", defaults = "lang=English;rating=9.0")
        rule.waitUntil(10_000) { rule.onAllNodesWithText("saved filters", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("only the English category", 0, rule.onAllNodesWithText("HINDI MOVIES").fetchSemanticsNodes().size)
        rule.onNodeWithTag("vodcat-0").requestFocus()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionUp) }; settle()
        assertEquals("defaults-notice", focused())
        select("defaults-notice")
        await("title-0")
        assertEquals(1, rule.onAllNodesWithText("HINDI MOVIES").fetchSemanticsNodes().size)
        assertEquals("focus stays on the switch", "defaults-notice", focused())
        assertClean()
        select("defaults-notice")
        assertEquals("back to the saved filters", 0, rule.onAllNodesWithText("HINDI MOVIES").fetchSemanticsNodes().size)
    }
    @Test fun liveTvWithSavedDefaults() { open(Route.LIVE_TV, "channel-0", defaults = "lang=English"); await("defaults-notice"); assertClean() }
    @Test fun shows() { open(Route.SHOWS, "title-0"); assertClean() }
    @Test fun movieDetail() { open(Route.MOVIES, "title-0"); select("title-1"); await("detail-play"); assertClean() }
    @Test fun showDetail() { open(Route.SHOWS, "title-0"); select("title-1"); await("episode-0"); assertClean() }
    @Test fun saved() { open(Route.SAVED, "saved-new"); assertClean() }

    @Test fun savedEditor() {
        open(Route.SAVED, "saved-new")
        select("saved-new"); await("ss-name")
        assertClean { it.startsWith("ss-") }
    }

    @Test fun favorites() { open(Route.FAVORITES, "fav-ch-0"); assertClean() }
    @Test fun liveTv() { open(Route.LIVE_TV, "channel-0"); assertClean() }
    @Test fun guide() { open(Route.TV_GUIDE, "guide-group"); assertClean() }
    @Test fun sports() { open(Route.SPORTS, "sports-rail-0"); assertClean() }

    /** Opens a dialog or form with [open] and crawls only what it added to the screen. */
    private fun crawlLayer(name: String, open: () -> Unit) {
        val behind = nodes().map { it.tag }.toSet()
        open(); settle()
        assertEquals(name, "", crawl { it !in behind && !it.startsWith("nav-") }.joinToString("\n"))
    }
    private fun selectText(text: String) { rule.onAllNodesWithText(text)[0].performClick(); settle() }

    @Test fun browsePickers() {
        open(Route.MOVIES, "title-0")
        for (id in listOf("browse-sort", "browse-rating", "browse-genre", "browse-year", "browse-language")) {
            if (rule.onAllNodesWithTag(id).fetchSemanticsNodes().isEmpty()) { println("not shown: $id"); continue }
            crawlLayer(id) { select(id) }
            rule.runOnUiThread { back.onBackPressed() }; settle()
        }
    }

    @Test fun liveSortPicker() { open(Route.LIVE_TV, "channel-0"); crawlLayer("live sort") { select("live-sort") } }
    @Test fun guideSearch() { open(Route.TV_GUIDE, "guide-search"); crawlLayer("guide search") { select("guide-search") } }
    @Test fun guideGroups() { open(Route.TV_GUIDE, "guide-group"); crawlLayer("guide groups") { select("guide-group") } }

    @Test fun profilesListEditFormAndPin() {
        open(Route.SETTINGS, "setting-rail-0"); select("setting-rail-0")
        crawlLayer("profiles") { selectText("Manage") }
        crawlLayer("new profile") { select("profile-add") }
        rule.runOnUiThread { back.onBackPressed() }; settle()
        crawlLayer("edit profile") { select("profile-0") }
        rule.runOnUiThread { back.onBackPressed() }; settle()
        crawlLayer("pin") { select("profile-pin") }
    }

    @Test fun backupDialogs() {
        open(Route.SETTINGS, "setting-rail-0"); selectText("Backup & Restore")
        crawlLayer("export") { selectText("Export…") }
    }

    @Test fun setup() {
        val box = AesGcmBox(KeyGenerator.getInstance("AES").apply { init(256) }.generateKey())
        session = PortalSession(newManager = { error("no portal yet") }, intervalMillis = 60_000)
        rule.setContent { CindercastTheme { AppShell(store = SettingsStore(File(context.cacheDir, "none_${System.nanoTime()}.bin"), box), session = session, onExit = {}, db = db, tagKeyBox = box, companionPort = 0, skipInitialUpdateCheck = true) } }
        settle()
        assertClean()
        rule.onAllNodes(hasText("Configure", substring = true))[0].performClick(); await("setup-url"); settle()
        assertClean()
    }

    /** The row stays under the highlight while it works; it once turned into plain text and the highlight fell to the tab bar. */
    @Test fun checkingForAnUpdateKeepsTheHighlight() {
        val answer = CountDownLatch(1)
        val http = OkHttpClient.Builder().addInterceptor { chain ->
            answer.await(10, TimeUnit.SECONDS)
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(404).message("Not Found").body("".toResponseBody(null)).build()
        }.build()
        open(Route.SETTINGS, "setting-rail-0", updates = UpdateChecker(context.getSharedPreferences("updates", Context.MODE_PRIVATE), "0.1.3", httpClient = http))
        select("setting-rail-9")
        rule.onNodeWithTag("setting-0").requestFocus()
        rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }; settle()
        rule.onNodeWithText("Checking GitHub…").assertExists()
        assertEquals("setting-0", focused())
        answer.countDown()
        rule.waitUntil(10_000) { rule.onAllNodesWithText("No release has been published", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals("setting-0", focused())
    }
    @Test fun everySettingsPage() {
        open(Route.SETTINGS, "setting-rail-0")
        val pages = nodes().map { it.tag }.filter { it.startsWith("setting-rail-") }
        for (p in pages) { select(p); assertEquals(p, "", crawl().joinToString("\n")) }
    }

    private companion object {
        const val MAX_ELEMENTS = 70
        val KEYS = listOf("Down" to Key.DirectionDown, "Up" to Key.DirectionUp, "Left" to Key.DirectionLeft, "Right" to Key.DirectionRight)

        /** Invented answers in the shape a Stalker portal sends. */
        object Portal : Dispatcher() {
            private fun ok(js: String) = MockResponse().setResponseCode(200).setBody("""{"js":$js}""")
            private fun list(rows: List<String>) = ok("""{"total_items":"${rows.size}","max_page_items":14,"data":[${rows.joinToString(",")}]}""")
            private fun title(cat: String, n: Int) =
                """{"id":"$cat-$n","name":"${if (cat == "20") "Show" else "Movie"} $n","year":"2020","rating_imdb":"7.1","genres_str":"Comedy","description":"Invented.","category_id":"$cat","cmd":"/m/$n","is_series":"${if (cat == "20") 1 else 0}","is_movie":"1"}"""

            override fun dispatch(request: RecordedRequest): MockResponse {
                val url = request.requestUrl!!
                fun q(name: String) = url.queryParameter(name).orEmpty()
                val now = System.currentTimeMillis() / 1000
                return when (q("type") to q("action")) {
                    "stb" to "handshake" -> ok("""{"token":"tok"}""")
                    "stb" to "get_profile" -> ok("""{"status":0}""")
                    "itv" to "get_genres" -> ok("""[{"id":"1","title":"News"},{"id":"2","title":"SPORTS | NFL"},{"id":"3","title":"Kids"}]""")
                    "itv" to "get_all_channels" -> ok("""{"data":[${List(9) { channel(it + 1) }.joinToString(",")}]}""")
                    "itv" to "get_ordered_list" -> list(if (q("p").ifEmpty { "1" } == "1") List(9) { channel(it + 1) } else emptyList())
                    "itv" to "get_short_epg" -> ok(List(3) { """{"id":"${q("ch_id")}-$it","ch_id":"${q("ch_id")}","name":"Programme $it","descr":"","category":"Sports","start_timestamp":"${now - 600 + it * 1800}","stop_timestamp":"${now + 1200 + it * 1800}"}""" }.toString())
                    "vod" to "get_categories" -> ok("""[{"id":"10","title":"ENGLISH MOVIES"},{"id":"11","title":"HINDI MOVIES"},{"id":"20","title":"ENGLISH SERIES"}]""")
                    "vod" to "get_ordered_list" -> when {
                        q("movie_id").ifEmpty { "0" } == "0" -> list(if (q("p").ifEmpty { "1" } == "1") List(9) { title(q("category").takeIf { c -> c.isNotEmpty() && c != "*" } ?: "10", it + 1) } else emptyList())
                        q("season_id").ifEmpty { "0" } == "0" -> list(List(3) { """{"id":"s$it","name":"Season ${it + 1}","is_season":"1","season_number":"${it + 1}"}""" })
                        q("episode_id").ifEmpty { "0" } == "0" -> list(List(6) { """{"id":"${q("season_id")}-e$it","name":"Episode ${it + 1}","is_episode":"1","series_files":[]}""" })
                        else -> list(listOf("""{"id":"f1","name":"English","is_file":"1","cmd":"/f1"}"""))
                    }
                    else -> ok("[]")
                }
            }
            private fun channel(n: Int) = """{"id":"$n","number":"$n","name":"Channel $n","cmd":"ffmpeg http://stream.invalid/$n"}"""
        }
    }
}
