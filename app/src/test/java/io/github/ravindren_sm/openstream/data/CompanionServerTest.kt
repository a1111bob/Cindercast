package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.AesGcmBox
import io.github.ravindren_sm.openstream.provider.PortalSettings
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.KeyGenerator

class CompanionServerTest {
    @get:Rule
    val tmp = TemporaryFolder()

    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .build()

    private var server: CompanionServer? = null

    @After
    fun tearDown() {
        server?.stop()
    }

    private fun testBox(): AesGcmBox {
        val kg = KeyGenerator.getInstance("AES").apply { init(256) }
        return AesGcmBox(kg.generateKey())
    }

    @Test
    fun `GET root renders HTML form in PORTAL and TMDB modes`() {
        val portalServer = CompanionServer(
            mode = CompanionMode.PORTAL,
            port = 0,
            pairingCode = "4821",
        ).also { server = it }
        val status = portalServer.start() as CompanionStatus.Running
        assertEquals("4821", status.pairingCode)

        val portalHtml = client.newCall(
            Request.Builder().url("http://127.0.0.1:${portalServer.actualPort}/").get().build(),
        ).execute().use { resp ->
            assertEquals(200, resp.code)
            resp.body!!.string()
        }
        assertTrue(portalHtml.contains("name=\"portalUrl\""))
        assertTrue(portalHtml.contains("name=\"mac\""))
        assertTrue(portalHtml.contains("name=\"pairingCode\""))
        portalServer.stop()

        val tmdbServer = CompanionServer(
            mode = CompanionMode.TMDB,
            port = 0,
            pairingCode = "9137",
        ).also { server = it }
        tmdbServer.start()
        val tmdbHtml = client.newCall(
            Request.Builder().url("http://127.0.0.1:${tmdbServer.actualPort}/").get().build(),
        ).execute().use { resp ->
            assertEquals(200, resp.code)
            resp.body!!.string()
        }
        assertTrue(tmdbHtml.contains("name=\"tmdbKey\""))
        assertTrue(tmdbHtml.contains("name=\"pairingCode\""))
    }

    @Test
    fun `PORTAL submit verifies connection before saving via SettingsStore and never echoes secrets`() {
        val store = SettingsStore(File(tmp.root, "settings.bin"), testBox())
        val verifierCalls = AtomicInteger()
        var allowVerify = false

        val s = CompanionServer(
            mode = CompanionMode.PORTAL,
            port = 0,
            pairingCode = "2468",
            verifyPortal = {
                verifierCalls.incrementAndGet()
                if (allowVerify) TestResult.Success("2028-01-01", 42L)
                else TestResult.Failure("The portal refused the connection (HTTP 403).")
            },
            onPortalAccepted = { settings, _ ->
                store.save(settings)
                Result.success(Unit)
            },
        ).also { server = it }
        s.start()
        val baseUrl = "http://127.0.0.1:${s.actualPort}"

        // 1. Invalid URL/MAC -> 422, verifier not called, nothing saved.
        val badInputResp = client.newCall(
            Request.Builder().url("$baseUrl/submit").post(
                FormBody.Builder()
                    .add("pairingCode", "2468")
                    .add("portalUrl", "ftp://bad.example.test")
                    .add("mac", "bad")
                    .build(),
            ).build(),
        ).execute()
        assertEquals(422, badInputResp.code)
        assertEquals(0, verifierCalls.get())
        assertTrue(store.load() is SettingsStore.Loaded.None)

        // 2. Valid input but ConnectionTester fails -> 422, nothing saved.
        val failVerifyResp = client.newCall(
            Request.Builder().url("$baseUrl/submit").post(
                FormBody.Builder()
                    .add("pairingCode", "2468")
                    .add("portalUrl", "http://portal.example.test/c/")
                    .add("mac", "00:1A:79:00:00:01")
                    .build(),
            ).build(),
        ).execute()
        val failBody = failVerifyResp.body!!.string()
        assertEquals(422, failVerifyResp.code)
        assertEquals(1, verifierCalls.get())
        assertFalse(failBody.contains("portal.example.test"))
        assertFalse(failBody.contains("00:1A:79:00:00:01"))
        assertTrue(store.load() is SettingsStore.Loaded.None)

        // 3. Valid input + verified -> 200, sealed in SettingsStore, secrets never echoed.
        allowVerify = true
        val okResp = client.newCall(
            Request.Builder().url("$baseUrl/submit").post(
                FormBody.Builder()
                    .add("pairingCode", "2468")
                    .add("portalUrl", "http://portal.example.test/c/")
                    .add("mac", "00:1a:79:00:00:01")
                    .build(),
            ).build(),
        ).execute()
        val okBody = okResp.body!!.string()
        assertEquals(200, okResp.code)
        assertEquals(2, verifierCalls.get())
        assertFalse(okBody.contains("portal.example.test"))
        assertFalse(okBody.contains("00:1A:79:00:00:01"))
        val loaded = store.load() as SettingsStore.Loaded.Found
        assertEquals("http://portal.example.test/c/", loaded.settings.portalUrl)
        assertEquals("00:1A:79:00:00:01", loaded.settings.mac)
    }

    @Test
    fun `TMDB submit validates non-blank key and invokes callback without echoing`() {
        var accepted: String? = null
        val s = CompanionServer(
            mode = CompanionMode.TMDB,
            port = 0,
            pairingCode = "1357",
            onTmdbAccepted = { key ->
                accepted = key
                Result.success(Unit)
            },
        ).also { server = it }
        s.start()
        val baseUrl = "http://127.0.0.1:${s.actualPort}"

        val blankResp = client.newCall(
            Request.Builder().url("$baseUrl/submit").post(
                FormBody.Builder().add("pairingCode", "1357").add("tmdbKey", "   ").build(),
            ).build(),
        ).execute()
        assertEquals(422, blankResp.code)
        assertEquals(null, accepted)

        val okResp = client.newCall(
            Request.Builder().url("$baseUrl/submit").post(
                FormBody.Builder().add("pairingCode", "1357").add("tmdbKey", "example-tmdb-key-123").build(),
            ).build(),
        ).execute()
        val okBody = okResp.body!!.string()
        assertEquals(200, okResp.code)
        assertEquals("example-tmdb-key-123", accepted)
        assertFalse(okBody.contains("example-tmdb-key-123"))
    }

    @Test
    fun `pairing code locks out for 60s with HTTP 429 after 5 wrong attempts`() {
        val now = AtomicLong(1_000_000L)
        val s = CompanionServer(
            mode = CompanionMode.TMDB,
            port = 0,
            pairingCode = "7777",
            nowMillis = { now.get() },
        ).also { server = it }
        s.start()
        val submitUrl = "http://127.0.0.1:${s.actualPort}/submit"

        repeat(4) {
            val r = client.newCall(
                Request.Builder().url(submitUrl).post(
                    FormBody.Builder().add("pairingCode", "0000").add("tmdbKey", "k").build(),
                ).build(),
            ).execute()
            assertEquals(403, r.code)
        }
        // 5th wrong attempt triggers 60s lockout (429).
        val fifth = client.newCall(
            Request.Builder().url(submitUrl).post(
                FormBody.Builder().add("pairingCode", "0000").add("tmdbKey", "k").build(),
            ).build(),
        ).execute()
        assertEquals(429, fifth.code)

        // Even the right code is blocked during the 60s cooldown.
        now.addAndGet(30_000L)
        val locked = client.newCall(
            Request.Builder().url(submitUrl).post(
                FormBody.Builder().add("pairingCode", "7777").add("tmdbKey", "k").build(),
            ).build(),
        ).execute()
        assertEquals(429, locked.code)

        // After 60s cooldown expires, right code succeeds.
        now.addAndGet(31_000L)
        val unlocked = client.newCall(
            Request.Builder().url(submitUrl).post(
                FormBody.Builder().add("pairingCode", "7777").add("tmdbKey", "k").build(),
            ).build(),
        ).execute()
        assertEquals(200, unlocked.code)
    }

    @Test
    fun `oversized headers and bodies are rejected cleanly`() {
        val s = CompanionServer(mode = CompanionMode.TMDB, port = 0, pairingCode = "1111").also { server = it }
        s.start()

        // Oversized body (> 16 KB) -> 413.
        val bigBody = "x".repeat(CompanionServer.MAX_BODY_BYTES + 128)
        val bodyResp = client.newCall(
            Request.Builder()
                .url("http://127.0.0.1:${s.actualPort}/submit")
                .post(bigBody.toRequestBody("text/plain".toMediaType()))
                .build(),
        ).execute()
        assertEquals(413, bodyResp.code)

        // Oversized header block (> 8 KB) -> 431.
        Socket("127.0.0.1", s.actualPort).use { raw ->
            raw.soTimeout = 3_000
            val out = raw.getOutputStream()
            val header = "GET / HTTP/1.1\r\nHost: localhost\r\nX-Pad: " + "a".repeat(CompanionServer.MAX_HEADER_BYTES + 64) + "\r\n\r\n"
            out.write(header.toByteArray(Charsets.US_ASCII))
            out.flush()
            val reply = raw.getInputStream().bufferedReader().readLine().orEmpty()
            assertTrue("Expected 431, got: $reply", reply.contains("431"))
        }
    }

    @Test
    fun `BindException produces PortBusy status without crashing`() {
        ServerSocket(0).use { occupied ->
            val busy = CompanionServer(mode = CompanionMode.PORTAL, port = occupied.localPort).also { server = it }
            val status = busy.start()
            assertTrue(status is CompanionStatus.PortBusy)
            assertEquals(CompanionServer.PORT_BUSY_MESSAGE, (status as CompanionStatus.PortBusy).message)
        }
    }

    @Test
    fun `discoverLanIpv4 never returns loopback`() {
        val ip = CompanionServer.discoverLanIpv4()
        if (ip != null) {
            assertNotEquals("127.0.0.1", ip)
            assertFalse(ip.startsWith("127."))
        }
    }
}
