package io.github.ravindren_sm.cindercast.data

import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import androidx.room.Room
import io.github.ravindren_sm.cindercast.profiles.FavoritesState
import io.github.ravindren_sm.cindercast.profiles.Kinds
import io.github.ravindren_sm.cindercast.profiles.PinResult
import io.github.ravindren_sm.cindercast.profiles.ProfileRepository
import io.github.ravindren_sm.cindercast.profiles.ProfileSnapshot
import io.github.ravindren_sm.cindercast.profiles.WatchInfo
import io.github.ravindren_sm.cindercast.profiles.db.CatalogTitleEntity
import io.github.ravindren_sm.cindercast.profiles.db.HouseholdEntity
import io.github.ravindren_sm.cindercast.profiles.db.CindercastDb
import io.github.ravindren_sm.cindercast.profiles.db.ProfileEntity
import io.github.ravindren_sm.cindercast.profiles.db.SportsReminderEntity
import io.github.ravindren_sm.cindercast.provider.HttpProbe
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import io.github.ravindren_sm.cindercast.provider.RequestPacer
import io.github.ravindren_sm.cindercast.provider.SealedBoxException
import io.github.ravindren_sm.cindercast.provider.SessionManager
import io.github.ravindren_sm.cindercast.provider.StalkerClient
import io.github.ravindren_sm.cindercast.provider.StalkerIdentity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/**
 * Gate 2 adversarial probe & regression suite covering:
 * - R3 Kid-safe Search allowlist bypass vectors & local index / SavedSearchRunner / SearchSources
 * - R3 CompanionServer (:8080) adversarial HTTP, auth, concurrency, encoding & secret-leakage probes
 * - R3 BackupCodec & ProfileRepository.importSnapshot tamper, truncation, FK cascade & remapping probes
 * - R4 UpdateChecker, ApkInstaller, and .github/workflows/release.yml release security & versioning probes
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
class ChallengerR3R4Test {

    private lateinit var context: Context
    private lateinit var db: CindercastDb
    private lateinit var repo: ProfileRepository
    private val activeServers = mutableListOf<CompanionServer>()
    private val tempDirs = mutableListOf<File>()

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
        activeServers.forEach { runCatching { it.stop() } }
        activeServers.clear()
        tempDirs.forEach { it.deleteRecursively() }
        tempDirs.clear()
        db.close()
    }

    private fun newTempDir(prefix: String): File =
        Files.createTempDirectory(prefix).toFile().also { tempDirs += it }

    // =========================================================================
    // 1. Kid-safe Search allowlist bypass vectors
    // =========================================================================

    @Test
    fun `kids search allowlist cannot be bypassed via explicit disallowed or hidden categoryIds, relaxed fallback, or LIVE scope`() {
        val server = MockWebServer()
        val searchPaths = CopyOnWriteArrayList<String>()
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                val q = request.path.orEmpty()
                return when {
                    "handshake" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"t0k3n"}}""")
                    "get_profile" in q -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                    "type=itv" in q -> MockResponse().setResponseCode(200).setBody(
                        """{"js":{"data":[{"id":"c1","number":"1","name":"Toy Channel","cmd":"ffmpeg http://stream.invalid/1"}]}}""",
                    )
                    "type=vod" in q && "action=get_ordered_list" in q -> {
                        searchPaths += q
                        MockResponse().setResponseCode(200).setBody(
                            """{"js":{"total_items":"4","max_page_items":14,"data":[
                                {"id":"m_kids","name":"Toy Story","is_series":"0","age":"G","genres":"Animation","category_id":"12"},
                                {"id":"m_hidden","name":"Toy Hidden","is_series":"0","age":"G","genres":"Family","category_id":"15"},
                                {"id":"m_action","name":"Toy Action","is_series":"0","age":"PG-13","genres":"Action","category_id":"10"},
                                {"id":"m_adult","name":"Toy Adult","is_series":"0","age":"18+","genres":"Adult","category_id":"99"}
                            ]}}""",
                        )
                    }
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }
        server.start()
        val session = PortalSession(
            newManager = { s ->
                SessionManager(StalkerClient(s.portalUrl, s.mac, HttpProbe(RequestPacer(0)), StalkerIdentity.HONEST))
            },
            intervalMillis = 60_000,
        )
        try {
            val s = (PortalSettings.validate(server.url("/stalker_portal/c/").toString(), "00:1A:79:00:00:01") as PortalSettings.Result.Valid).settings
            session.configure(s)
            session.onForeground()
            val deadline = System.nanoTime() + 5_000_000_000L
            while (session.status !is SessionStatus.Ready) {
                check(System.nanoTime() < deadline) { "Timed out connecting fake portal" }
                Thread.sleep(10)
            }

            val catalog = SearchCatalog(session)
            val categories = listOf(
                VodCategory("10", "Action"),
                VodCategory("12", "Kids Animation"),
                VodCategory("15", "Family"),
                VodCategory("99", "Adult 18+"),
            )

            // 1a. Empty allowlist with explicit adult categoryId filter and LIVE scope -> 0 results, 0 portal VOD calls.
            val emptyPolicy = ContentPolicy(kids = KidsRules(maxAge = 8), allowedCategoryIds = emptySet())
            val emptyRes = (catalog.search(
                query = "toy",
                filters = SearchFilters(categoryIds = setOf("99", "10"), scope = SearchScope.LIVE),
                categories = categories,
                policy = emptyPolicy,
            ) as CatalogResult.Ok).value
            assertTrue(emptyRes.isEmpty)
            assertTrue(searchPaths.isEmpty())

            // 1b. Kids allowlist {"12", "15"} with "15" hidden; explicit filter for adult "99" + hidden "15".
            // First search yields 0, relaxed fallback runs unfiltered but MUST still obey allowlist + hidden + kids rules.
            val kidsPolicy = ContentPolicy(
                kids = KidsRules(maxAge = 8),
                allowedCategoryIds = setOf("12", "15"),
                hiddenCategoryIds = setOf("15"),
            )
            val bypassRes = (catalog.search(
                query = "toy",
                filters = SearchFilters(categoryIds = setOf("99", "15")),
                categories = categories,
                policy = kidsPolicy,
                cachedPrograms = { listOf(ProgramHit("Toy Live", "Live now", true, emptyList())) },
            ) as CatalogResult.Ok).value
            assertTrue(bypassRes.relaxed)
            assertEquals(listOf("m_kids"), bypassRes.movies.map { it.best.id })
            assertTrue(bypassRes.channels.isEmpty())
            assertTrue(bypassRes.programs.isEmpty())

            // 1c. Mixed filter {"12", "99"} restricts strictly to intersection {"12"}.
            val mixedRes = (catalog.search(
                query = "toy",
                filters = SearchFilters(categoryIds = setOf("12", "99")),
                categories = categories,
                policy = kidsPolicy,
            ) as CatalogResult.Ok).value
            assertFalse(mixedRes.relaxed)
            assertEquals(listOf("m_kids"), mixedRes.movies.map { it.best.id })

            // 1d. Explicit SearchScope.LIVE on Kids profile still never leaks channels or programs.
            val liveRes = (catalog.search(
                query = "toy",
                filters = SearchFilters(scope = SearchScope.LIVE),
                categories = categories,
                policy = kidsPolicy,
                cachedPrograms = { listOf(ProgramHit("Toy Show", "Live now", true, emptyList())) },
            ) as CatalogResult.Ok).value
            assertTrue(liveRes.channels.isEmpty())
            assertTrue(liveRes.programs.isEmpty())
            assertEquals(listOf("m_kids"), liveRes.movies.map { it.best.id })
        } finally {
            session.shutdown()
            server.shutdown()
        }
    }

    @Test
    fun `SavedSearchRunner does not starve Kids allowlisted titles behind global SQL LIMIT`() = runBlocking {
        // Populate 10 higher-rated Action titles (disallowed category "10") and 1 G-rated Kids title (allowed category "12").
        val titles = (1..10).map { i ->
            CatalogTitleEntity("MOVIE", "a$i", "Action Hit $i", "action hit $i", "2024", null, "/a$i.mp4", "R", "10", 9.0 + i * 0.01, null, "Action", i)
        } + CatalogTitleEntity("MOVIE", "k1", "Kids Gem", "kids gem", "2020", null, "/k1.mp4", "G", "12", 7.0, null, "Animation", 100)
        db.catalogIndex().putTitles(titles)

        val kidsPolicy = ContentPolicy(kids = KidsRules(maxAge = 8), allowedCategoryIds = setOf("12"))
        val runner = SavedSearchRunner(db.catalogIndex())
        val result = runner.run(SavedSearch("s1", "Top", sort = BrowseSort.BEST), limit = 5, policy = kidsPolicy)

        // Probe: with SQL LIMIT applied before category/kids filtering, all 5 SQL rows come from "10" and Kids gets 0 results!
        assertEquals(listOf("k1"), result.items.map { it.id })
    }

    @Test
    fun `SearchSources filters RECENT, FAVORITE, and WATCHED suggestions against KidsRules and avoids global 60-row title starvation`() = runBlocking {
        val kid = repo.create("Kiddo", 0, isKids = true, maxAgeLevel = 8)
        // Simulate pre-existing / leftover recent search & favorite & history containing blocked adult text.
        repo.recordSearch(kid.id, "pornography")
        repo.recordSearch(kid.id, "toy story")
        repo.setFavorite(kid.id, Kinds.MOVIE, "bad1", "Sexy Thriller", null, true)
        repo.recordProgress(kid.id, "bad2", Kinds.MOVIE, "bad2", "Naked Gun", null, null, 60_000L, 120_000L)

        // Also saturate index.match(..., 60) with 60 disallowed titles starting with "st" before 1 allowed title.
        val rows = (1..60).map { i ->
            CatalogTitleEntity("MOVIE", "d$i", "Star Adult $i", "star adult $i", "2024", null, "/d$i.mp4", "R", "10", 8.0, null, "Action", i)
        } + CatalogTitleEntity("MOVIE", "k_star", "Star Kids", "star kids", "2022", null, "/k.mp4", "G", "12", 7.5, null, "Animation", 61)
        db.catalogIndex().putTitles(rows)

        val job = SupervisorJob()
        val scope = CoroutineScope(job + Dispatchers.Unconfined)
        try {
            val favs = FavoritesState(repo, { kid.id }, scope)
            favs.reload()
            val sources = SearchSources(repo, favs, db.catalogIndex()) { listOf(io.github.ravindren_sm.cindercast.provider.LiveChannel("c1", "1", "Star Channel", null)) }
            val policy = ContentPolicy(kids = KidsRules(8), allowedCategoryIds = setOf("12"))

            val recentBlank = sources.suggestions(kid.id, "", policy)
            assertFalse("Kids recent searches must not surface blocked word", recentBlank.any { it.text.contains("porn", ignoreCase = true) })

            val favSugs = sources.suggestions(kid.id, "sex", policy)
            assertFalse("Kids favorites must not surface blocked word", favSugs.any { it.text.contains("Sexy", ignoreCase = true) })

            val watchedSugs = sources.suggestions(kid.id, "nak", policy)
            assertFalse("Kids watched history must not surface blocked word", watchedSugs.any { it.text.contains("Naked", ignoreCase = true) })

            val titleSugs = sources.suggestions(kid.id, "st", policy)
            assertTrue("Kids title suggestions must still find Star Kids despite >60 disallowed matches", titleSugs.any { it.text == "Star Kids" })
        } finally {
            scope.cancel()
        }
    }

    // =========================================================================
    // 2. CompanionServer :8080 adversarial inputs
    // =========================================================================

    @Test
    fun `CompanionServer handles malformed HTTP request lines, mixed CRLF-LF termination, oversized headers and bodies`() {
        val srv = CompanionServer(mode = CompanionMode.TMDB, port = 0, initialPairingCode = "123456").also { activeServers += it }
        srv.start()

        // 2a. Immediate EOF -> 400 Bad Request
        Socket("127.0.0.1", srv.actualPort).use { raw ->
            raw.soTimeout = 3_000
            raw.shutdownOutput()
            val line = raw.getInputStream().bufferedReader().readLine().orEmpty()
            assertTrue("Expected 400 on empty EOF, got: $line", line.contains("400"))
        }

        // 2b. Single-token request line -> 400 Bad Request
        Socket("127.0.0.1", srv.actualPort).use { raw ->
            raw.soTimeout = 3_000
            raw.getOutputStream().write("GARBAGE\r\n\r\n".toByteArray(Charsets.US_ASCII))
            raw.getOutputStream().flush()
            val line = raw.getInputStream().bufferedReader().readLine().orEmpty()
            assertTrue("Expected 400 on single-token line, got: $line", line.contains("400"))
        }

        // 2c. Whitespace-only request line ("   \r\n\r\n") should be 400 Bad Request, not 404
        Socket("127.0.0.1", srv.actualPort).use { raw ->
            raw.soTimeout = 3_000
            raw.getOutputStream().write("   \r\n\r\n".toByteArray(Charsets.US_ASCII))
            raw.getOutputStream().flush()
            val line = raw.getInputStream().bufferedReader().readLine().orEmpty()
            assertTrue("Expected 400 on whitespace-only request line, got: $line", line.contains("400"))
        }

        // 2d. Oversized headers (> 8 KB) -> 431
        Socket("127.0.0.1", srv.actualPort).use { raw ->
            raw.soTimeout = 3_000
            val hdr = "GET / HTTP/1.1\r\nHost: localhost\r\nX-Pad: " + "a".repeat(CompanionServer.MAX_HEADER_BYTES + 1) + "\r\n\r\n"
            raw.getOutputStream().write(hdr.toByteArray(Charsets.US_ASCII))
            raw.getOutputStream().flush()
            val line = raw.getInputStream().bufferedReader().readLine().orEmpty()
            assertTrue("Expected 431, got: $line", line.contains("431"))
        }

        // 2e. Oversized body (> 16 KB) -> 413
        val client = OkHttpClient.Builder().connectTimeout(3, TimeUnit.SECONDS).readTimeout(3, TimeUnit.SECONDS).build()
        val bodyResp = client.newCall(
            Request.Builder()
                .url("http://127.0.0.1:${srv.actualPort}/submit")
                .post("a".repeat(CompanionServer.MAX_BODY_BYTES + 1).toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                .build(),
        ).execute()
        assertEquals(413, bodyResp.code)
        bodyResp.close()
    }

    @Test
    fun `CompanionServer handles mixed CRLF header followed by LF blank line without timing out`() {
        val srv = CompanionServer(mode = CompanionMode.TMDB, port = 0, initialPairingCode = "123456").also { activeServers += it }
        srv.start()
        Socket("127.0.0.1", srv.actualPort).use { raw ->
            raw.soTimeout = 1_500
            raw.getOutputStream().write("GET / HTTP/1.1\r\nHost: localhost\r\n\n".toByteArray(Charsets.US_ASCII))
            raw.getOutputStream().flush()
            val line = raw.getInputStream().bufferedReader().readLine().orEmpty()
            assertTrue("Expected 200 on mixed CRLF+LF header terminator, got: $line", line.contains("200"))
        }
    }

    @Test
    fun `CompanionServer URL-decodes special chars (+, %26, %3D), enforces concurrent 429 lockout, and never echoes secrets`() {
        var acceptedUrl: String? = null
        var acceptedMac: String? = null
        val now = AtomicLong(10_000L)
        val portalSrv = CompanionServer(
            mode = CompanionMode.PORTAL,
            port = 0,
            initialPairingCode = "567890",
            nowMillis = { now.get() },
            verifyPortal = { TestResult.Success("2029-01-01", 10L) },
            onPortalAccepted = { settings, _ ->
                acceptedUrl = settings.portalUrl
                acceptedMac = settings.mac
                Result.success(Unit)
            },
        ).also { activeServers += it }
        portalSrv.start()

        val client = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()
        val submitUrl = "http://127.0.0.1:${portalSrv.actualPort}/submit"

        // Concurrent wrong pairing codes: 8 threads send wrong codes -> at most 4 get 403, remaining get 429, no 500s.
        val pool = Executors.newFixedThreadPool(8)
        try {
            val startLatch = CountDownLatch(1)
            val codes = CopyOnWriteArrayList<Int>()
            val futures = (1..8).map {
                pool.submit {
                    startLatch.await()
                    val r = client.newCall(
                        Request.Builder().url(submitUrl)
                            .header("Accept", "text/html")
                            .post(FormBody.Builder().add("pairingCode", "000000").add("portalUrl", "http://secret-host.test/c/").add("mac", "00:1A:79:AA:BB:CC").build())
                            .build(),
                    ).execute()
                    val body = r.body!!.string()
                    assertFalse(body.contains("secret-host.test"))
                    assertFalse(body.contains("00:1A:79:AA:BB:CC"))
                    assertFalse(body.contains("567890"))
                    codes += r.code
                }
            }
            startLatch.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
            assertEquals(4, codes.count { it == 403 })
            assertEquals(4, codes.count { it == 429 })
        } finally {
            pool.shutdownNow()
        }

        // Advance past 60s cooldown (pairing code rotates after lockout!), then submit URL-encoded +, %26, %3D in portalUrl and %3A in MAC.
        now.addAndGet(61_000L)
        val rawBody = "pairingCode=${portalSrv.pairingCode}&portalUrl=http%3A%2F%2Fsecret-portal.example.test%2Fc%2F%3Fa%3D1%26b%3D2%2B3&mac=00%3A1a%3A79%3Aaa%3Abb%3Acc"
        val okResp = client.newCall(
            Request.Builder().url(submitUrl)
                .header("Accept", "text/html")
                .post(rawBody.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                .build(),
        ).execute()
        // Trigger rotation via one wrong code check if needed: first check uses rotated code.
        if (okResp.code == 403) {
            val retryBody = "pairingCode=${portalSrv.pairingCode}&portalUrl=http%3A%2F%2Fsecret-portal.example.test%2Fc%2F%3Fa%3D1%26b%3D2%2B3&mac=00%3A1a%3A79%3Aaa%3Abb%3Acc"
            val retryResp = client.newCall(
                Request.Builder().url(submitUrl)
                    .header("Accept", "text/html")
                    .post(retryBody.toRequestBody("application/x-www-form-urlencoded".toMediaType()))
                    .build(),
            ).execute()
            val retryText = retryResp.body!!.string()
            assertEquals(200, retryResp.code)
            assertEquals("http://secret-portal.example.test/c/?a=1&b=2+3", acceptedUrl)
            assertEquals("00:1A:79:AA:BB:CC", acceptedMac)
            assertFalse(retryText.contains("secret-portal.example.test"))
            assertFalse(retryText.contains("00:1A:79:AA:BB:CC"))
            assertFalse(retryText.contains("567890"))
        } else {
            val okBody = okResp.body!!.string()
            assertEquals(200, okResp.code)
            assertEquals("http://secret-portal.example.test/c/?a=1&b=2+3", acceptedUrl)
            assertEquals("00:1A:79:AA:BB:CC", acceptedMac)
            assertFalse(okBody.contains("secret-portal.example.test"))
            assertFalse(okBody.contains("00:1A:79:AA:BB:CC"))
            assertFalse(okBody.contains("567890"))
        }
    }

    @Test
    fun `CompanionServer concurrent valid submissions invoke acceptance callback at most once`() {
        val acceptCount = AtomicInteger()
        val verifyGate = CountDownLatch(2)
        val tmdbSrv = CompanionServer(
            mode = CompanionMode.TMDB,
            port = 0,
            initialPairingCode = "999999",
            onTmdbAccepted = {
                acceptCount.incrementAndGet()
                Result.success(Unit)
            },
        ).also { activeServers += it }
        tmdbSrv.start()

        val client = OkHttpClient.Builder().connectTimeout(5, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()
        val pool = Executors.newFixedThreadPool(4)
        try {
            val start = CountDownLatch(1)
            val statuses = CopyOnWriteArrayList<Int>()
            val futures = (1..4).map {
                pool.submit {
                    start.await()
                    val resp = runCatching {
                        client.newCall(
                            Request.Builder()
                                .url("http://127.0.0.1:${tmdbSrv.actualPort}/submit")
                                .post(FormBody.Builder().add("pairingCode", "999999").add("tmdbKey", "example-valid-tmdb-key-0123").build())
                                .build(),
                        ).execute().use { it.code }
                    }.getOrNull()
                    if (resp != null) statuses += resp
                }
            }
            start.countDown()
            futures.forEach { it.get(10, TimeUnit.SECONDS) }
            // Only ONE submission should be accepted and processed!
            assertEquals("Expected onTmdbAccepted to be invoked exactly once, got ${acceptCount.get()} (statuses=$statuses)", 1, acceptCount.get())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun `CompanionServer BindException reports PortBusy cleanly`() {
        ServerSocket(0).use { occupied ->
            val srv = CompanionServer(mode = CompanionMode.PORTAL, port = occupied.localPort).also { activeServers += it }
            val status = srv.start()
            assertTrue(status is CompanionStatus.PortBusy)
            assertEquals(CompanionServer.PORT_BUSY_MESSAGE, (status as CompanionStatus.PortBusy).message)
        }
    }

    // =========================================================================
    // 3. BackupCodec & ProfileRepository.importSnapshot adversarial probes
    // =========================================================================

    @Test
    fun `BackupCodec rejects empty passphrase, wrong passphrase, truncated inputs, out-of-range iterations, and header-payload byte flips`() = runBlocking {
        repo.create("Family", 0, isKids = false)
        val payload = BackupPayload(exportedAtMs = 1_700_000_000_000L, profileSnapshot = repo.exportSnapshot(), tmdbKey = "secret-key-xyz")
        val sealed = BackupCodec.seal(payload, "correct-pass", iterations = 100_000)

        fun assertRejected(block: () -> Unit) {
            val threw = try { block(); false } catch (_: SealedBoxException) { true }
            assertTrue("Expected SealedBoxException", threw)
        }

        // Empty & wrong passphrase
        assertRejected { BackupCodec.open(sealed, "") }
        assertRejected { BackupCodec.open(sealed, "wrong-pass") }

        // Truncated at every boundary (0, magic-1, magic, header-1, header, header+iv, size-1)
        for (len in listOf(0, 4, 5, 24, 25, 37, sealed.size - 1)) {
            assertRejected { BackupCodec.open(sealed.copyOfRange(0, len), "correct-pass") }
        }

        // Tamper iteration count in header: both in-range (1000 -> 1001) and out-of-range (999, 2_000_001)
        val inRangeIterTamper = sealed.copyOf().also { it[24] = (it[24].toInt() xor 0x01).toByte() }
        assertRejected { BackupCodec.open(inRangeIterTamper, "correct-pass") }

        val tooLowIter = sealed.copyOf().also {
            it[21] = 0; it[22] = 0; it[23] = 0x03; it[24] = 0xE7.toByte() // 999
        }
        assertRejected { BackupCodec.open(tooLowIter, "correct-pass") }

        val tooHighIter = sealed.copyOf().also {
            it[21] = 0; it[22] = 0x1E; it[23] = 0x84.toByte(); it[24] = 0x81.toByte() // 2_000_001
        }
        assertRejected { BackupCodec.open(tooHighIter, "correct-pass") }

        // Single-bit flips across magic, salt, AesGcmBox version/ivLen/IV/ciphertext/tag
        for (pos in listOf(0, 2, 5, 12, 20, 25, 26, 28, sealed.size / 2, sealed.size - 16, sealed.size - 1)) {
            val mutated = sealed.copyOf()
            mutated[pos] = (mutated[pos].toInt() xor 0x80).toByte()
            assertRejected { BackupCodec.open(mutated, "correct-pass") }
        }

        // Unsupported payload version inside valid ciphertext -> SealedBoxException
        val badVersionSealed = BackupCodec.seal(payload.copy(version = 99), "correct-pass", iterations = 100_000)
        assertRejected { BackupCodec.open(badVersionSealed, "correct-pass") }
    }

    @Test
    fun `ProfileRepository importSnapshot preserves IDs & cascades on replace and remaps child entities & SharedPreferences on merge`() = runBlocking {
        // Seed initial device state that must be wiped on replaceExisting=true.
        val oldP = repo.create("OldUser", 0, isKids = false)
        repo.setFavorite(oldP.id, Kinds.MOVIE, "old_m", "Old Movie", null, true)
        repo.recordProgress(oldP.id, "old_m", Kinds.MOVIE, "old_m", "Old Movie", null, null, 30_000L, 100_000L, watch = WatchInfo("old", "Old Movie", listOf("Drama"), setOf("English")))
        repo.hideCategory(oldP.id, "LIVE", "old_cat", "Old Cat")
        repo.pinCategory(oldP.id, "MOVIES", "old_pin", "Old Pin")
        repo.recordSearch(oldP.id, "old query")
        val oldGrp = repo.createCustomGroup(oldP.id, "Old Group")
        repo.addChannelToGroup(oldGrp.id, "old_ch", "1", "Old Ch", null, null)
        repo.upsertReminder(SportsReminderEntity(oldP.id, "old_ch:100", "old_ch", "1", "Old Ch", null, "Match", 100L, 200L))

        // Build snapshot with explicit IDs 10 and 20 (including a Kids profile).
        val snap = ProfileSnapshot(
            profiles = listOf(
                ProfileEntity(10L, "Dad", 0, isKids = false, maxAgeLevel = 8, showAdultCategories = true, createdAt = 100L),
                ProfileEntity(20L, "Kid", 2, isKids = true, maxAgeLevel = 8, showAdultCategories = false, createdAt = 200L),
            ),
            household = HouseholdEntity(1, "PBKDF2WithHmacSHA256", 120_000, byteArrayOf(1, 2, 3, 4), byteArrayOf(5, 6, 7, 8), 0, 0L),
            kidsAllowed = listOf(
                io.github.ravindren_sm.cindercast.profiles.db.KidsAllowedCategoryEntity(20L, "12", "Kids"),
                // Adult category in snapshot must be rejected even on import!
                io.github.ravindren_sm.cindercast.profiles.db.KidsAllowedCategoryEntity(20L, "99", "Adult XXX"),
            ),
            hiddenCategories = listOf(io.github.ravindren_sm.cindercast.profiles.db.HiddenCategoryEntity(10L, "LIVE", "55", "Noisy")),
            pinnedCategories = listOf(io.github.ravindren_sm.cindercast.profiles.db.PinnedCategoryEntity(10L, "MOVIES", "10", "Action", 0)),
            customGroups = listOf(io.github.ravindren_sm.cindercast.profiles.db.CustomChannelGroupEntity(77L, 10L, "Sports", 0)),
            customGroupMembers = listOf(io.github.ravindren_sm.cindercast.profiles.db.CustomChannelGroupMemberEntity(77L, "ch1", "1", "ESPN", null, null, 0)),
            favorites = listOf(io.github.ravindren_sm.cindercast.profiles.db.FavoriteEntity(10L, Kinds.MOVIE, "m1", "Hero", null, 100L)),
            history = listOf(io.github.ravindren_sm.cindercast.profiles.db.HistoryEntity(10L, "m1", Kinds.MOVIE, "m1", "Hero", null, null, 20_000L, 100_000L, false, 100L)),
            recentSearches = listOf(io.github.ravindren_sm.cindercast.profiles.db.RecentSearchEntity(10L, "hero", 100L)),
            viewingStats = listOf(io.github.ravindren_sm.cindercast.profiles.db.ViewingStatEntity(10L, "GENRE", "Action", "Action", 1, 100L)),
            sportsReminders = listOf(SportsReminderEntity(10L, "ch1:500", "ch1", "1", "ESPN", null, "Game", 500L, 900L)),
        )

        // Replace restore: wipes OldUser (cascading across all child tables) and preserves IDs 10, 20.
        val replaceMap = repo.importSnapshot(snap, replaceExisting = true)
        assertEquals(10L, replaceMap[10L])
        assertEquals(20L, replaceMap[20L])
        assertNull(repo.profile(oldP.id))
        assertTrue(repo.allFavorites(oldP.id).isEmpty())
        assertTrue(repo.allCustomGroupMembers(oldP.id).isEmpty())
        assertEquals(setOf("12"), repo.kidsAllowed(20L)) // "99" ("Adult XXX") dropped

        // Merge restore: assigns new IDs, preserves existing household PIN and profiles 10/20, remaps prefs p<id>.*.
        val mergeMap = repo.importSnapshot(snap, replaceExisting = false)
        val newDadId = mergeMap[10L]!!
        val newKidId = mergeMap[20L]!!
        assertNotEquals(10L, newDadId)
        assertNotEquals(20L, newKidId)
        assertEquals(4, repo.profiles().size)
        assertEquals(1, repo.allCustomGroupMembers(newDadId).size)
        assertEquals(setOf("12"), repo.kidsAllowed(newKidId))

        val prefs = context.getSharedPreferences("challenger_remap", Context.MODE_PRIVATE).apply { edit().clear().commit() }
        val policyStore = ContentPolicyStore(prefs)
        val savedStore = SavedSearchStore(prefs)
        val oldPolicies = mapOf(10L to ContentPolicy(minRating = 7.0, hideUnrated = true))
        val oldSaved = mapOf(10L to listOf(SavedSearch("s1", "Good Movies", minRating = 7.0)))
        oldPolicies.forEach { (oldId, pol) -> mergeMap[oldId]?.let { policyStore.save(it, pol) } }
        oldSaved.forEach { (oldId, list) -> mergeMap[oldId]?.let { nid -> list.forEach { savedStore.save(nid, it) } } }

        assertEquals(7.0, policyStore.load(newDadId).minRating)
        assertTrue(policyStore.load(newDadId).hideUnrated)
        assertEquals(listOf("s1"), savedStore.list(newDadId).map { it.id })
        assertNull(policyStore.load(10L).minRating)

        // Deleting merged profile cascades cleanly without touching original 10L.
        repo.delete(newDadId)
        assertEquals(1, repo.allCustomGroupMembers(10L).size)
        assertTrue(repo.allCustomGroupMembers(newDadId).isEmpty())
    }

    // =========================================================================
    // 4. UpdateChecker, ApkInstaller, and .github/workflows/release.yml probes
    // =========================================================================

    @Test
    fun `UpdateChecker rejects http downgrade-and-bounce redirects when requireHttps is true`() {
        val apkBytes = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 1, 2, 3, 4)
        val sha = MessageDigest.getInstance("SHA-256").digest(apkBytes).joinToString("") { "%02x".format(it) }
        val httpHopRequest = Request.Builder().url("http://insecure-hop.example.test/Cindercast-v0.2.0.apk").build()
        val initialHttpsRequest = Request.Builder().url("https://objects.example.test/Cindercast-v0.2.0.apk").build()

        // Simulate an https -> http -> https redirect chain via priorResponse (priorResponse must have null body in OkHttp).
        val interceptClient = OkHttpClient.Builder()
            .addInterceptor { _ ->
                val hop1 = Response.Builder()
                    .request(initialHttpsRequest)
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", httpHopRequest.url.toString())
                    .build()
                val hop2 = Response.Builder()
                    .request(httpHopRequest)
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", "https://attacker.example.test/Cindercast-v0.2.0.apk")
                    .priorResponse(hop1)
                    .build()
                Response.Builder()
                    .request(Request.Builder().url("https://attacker.example.test/Cindercast-v0.2.0.apk").build())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .priorResponse(hop2)
                    .body(apkBytes.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                    .build()
            }
            .build()

        val destDir = newTempDir("upd-downgrade")
        val checker = UpdateChecker(
            prefs = InMemoryPrefs(),
            currentVersion = "0.1.3",
            httpClient = interceptClient,
            requireHttps = true,
        )
        val result = checker.downloadApk(
            UpdateInfo(
                version = "v0.2.0",
                releaseUrl = UpdateChecker.RELEASES_URL,
                apkUrl = initialHttpsRequest.url.toString(),
                apkSha256 = sha,
            ),
            destDir,
        )

        assertTrue("Expected https->http->https downgrade redirect to be rejected, got: $result", result is DownloadResult.Failed)
    }

    @Test
    fun `UpdateChecker rejects corrupted ZIP, truncated file, wrong SHA-256, and unreachable sidecar`() {
        val server = MockWebServer()
        server.start()
        try {
            val checker = UpdateChecker(prefs = InMemoryPrefs(), currentVersion = "0.1.3", requireHttps = false)
            val dest = newTempDir("upd-corrupt")

            // 1. <4 bytes (cannot be ZIP)
            server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(byteArrayOf(0x50, 0x4B, 0x03))))
            assertTrue(
                checker.downloadApk(UpdateInfo("v0.2.0", UpdateChecker.RELEASES_URL, apkUrl = server.url("/tiny.apk").toString()), dest) is DownloadResult.Failed,
            )
            assertTrue(dest.listFiles().orEmpty().isEmpty())

            // 2. Corrupted/non-ZIP bytes even when SHA-256 matches the corrupted bytes
            val nonZip = "not a zip archive".toByteArray()
            val nonZipSha = MessageDigest.getInstance("SHA-256").digest(nonZip).joinToString("") { "%02x".format(it) }
            server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(nonZip)))
            assertTrue(
                checker.downloadApk(UpdateInfo("v0.2.0", UpdateChecker.RELEASES_URL, apkUrl = server.url("/bad.apk").toString(), apkSha256 = nonZipSha), dest) is DownloadResult.Failed,
            )
            assertTrue(dest.listFiles().orEmpty().isEmpty())

            // 3. Valid ZIP magic, wrong SHA-256
            val zip = byteArrayOf(0x50, 0x4B, 0x03, 0x04, 9, 8, 7, 6)
            server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(zip)))
            assertTrue(
                checker.downloadApk(UpdateInfo("v0.2.0", UpdateChecker.RELEASES_URL, apkUrl = server.url("/wrongsha.apk").toString(), apkSha256 = "0".repeat(64)), dest) is DownloadResult.Failed,
            )
            assertTrue(dest.listFiles().orEmpty().isEmpty())

            // 4. Sidecar 404 -> fails verification and removes .part file
            server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(zip)))
            server.enqueue(MockResponse().setResponseCode(404))
            assertTrue(
                checker.downloadApk(
                    UpdateInfo("v0.2.0", UpdateChecker.RELEASES_URL, apkUrl = server.url("/ok.apk").toString(), sha256Url = server.url("/ok.apk.sha256").toString()),
                    dest,
                ) is DownloadResult.Failed,
            )
            assertTrue(dest.listFiles().orEmpty().isEmpty())
        } finally {
            server.shutdown()
        }
    }

    @Test
    fun `ApkInstaller handles missing file and unconfigured FileProvider path safely`() {
        val app = RuntimeEnvironment.getApplication() as Application
        Shadows.shadowOf(app.packageManager).setCanRequestPackageInstalls(true)

        val missing = File(app.cacheDir, "updates/missing.apk").apply { delete() }
        assertTrue(ApkInstaller.launchInstall(app, missing) is InstallLaunchResult.Failed)

        val outsidePath = File(app.cacheDir, "outside.apk").apply { writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04)) }
        try {
            assertTrue(ApkInstaller.launchInstall(app, outsidePath) is InstallLaunchResult.Failed)
        } finally {
            outsidePath.delete()
        }
    }

    @Test
    fun `release workflow enforces v0_x_y versionCode math and always cleans signing secrets`() {
        val root = generateSequence(File(System.getProperty("user.dir"))) { it.parentFile }
            .firstOrNull { File(it, ".github/workflows/release.yml").isFile }
            ?: error("Could not locate .github/workflows/release.yml")
        val yml = File(root, ".github/workflows/release.yml").readText()

        // Tag pattern & semver regex
        assertTrue(yml.contains("'v0.*.*'"))
        assertTrue(yml.contains("""^v(0)\.([0-9]+)\.([0-9]+)$"""))
        assertTrue(yml.contains("VERSION_CODE=\$((10#\$MAJOR * 10000 + 10#\$MINOR * 100 + 10#\$PATCH))"))
        assertTrue(yml.contains("if [ \"\$VERSION_CODE\" -le 0 ]"))
        // Signing material stays in \$RUNNER_TEMP/release with 700/600 perms and always() cleanup
        assertTrue(yml.contains("RELEASE_DIR=\"\$RUNNER_TEMP/release\""))
        assertTrue(yml.contains("chmod 700"))
        assertTrue(yml.contains("chmod 600"))
        assertTrue(yml.contains("if: always()"))
        assertTrue(yml.contains("rm -rf \"\$RUNNER_TEMP/release\""))
        assertTrue(yml.contains("--no-daemon"))
    }

    private class InMemoryPrefs : SharedPreferences {
        private val values = HashMap<String, Any?>()
        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String?, defValue: String?): String? = (values[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = (values[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (values[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (values[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (values[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private var cleared = false
            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { cleared = true; pending.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (cleared) values.clear()
                for ((k, v) in pending) {
                    if (v == null) values.remove(k) else values[k] = v
                }
            }
        }
    }
}
