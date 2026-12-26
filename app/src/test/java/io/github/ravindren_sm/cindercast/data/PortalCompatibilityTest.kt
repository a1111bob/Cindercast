package io.github.ravindren_sm.cindercast.data

import io.github.ravindren_sm.cindercast.profiles.ProfileSnapshot
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.OutputStreamWriter
import java.net.Socket
import java.net.URLEncoder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertTrue

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class PortalCompatibilityTest {

    private val mac = "00:1A:79:00:00:01"
    private val jsonType = "application/json".toMediaType()

    private fun validSettings(
        url: String = "http://portal.example.test/stalker_portal/c/",
        serial: String = "",
        deviceId: String = "",
        deviceId2: String = "",
        stbType: String = "",
        signature: String = "",
    ): PortalSettings =
        (PortalSettings.validate(url, mac, serial, deviceId, deviceId2, stbType, signature) as PortalSettings.Result.Valid).settings

    private fun response(chain: Interceptor.Chain, code: Int, body: String, location: String? = null): Response =
        Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(if (code == 200) "OK" else "Status $code")
            .apply { if (location != null) header("Location", location) }
            .body(body.toResponseBody(jsonType))
            .build()

    @Test fun `friendly maps all new failure categories`() {
        assertTrue("device_id mismatch" in ConnectionTester.friendly("device_id mismatch (status 1)"))
        assertTrue("expired" in ConnectionTester.friendly("account expired (status 1)"))
        assertTrue("blocked" in ConnectionTester.friendly("account blocked (status 2)"))
        assertTrue("already using this MAC" in ConnectionTester.friendly("session limit (status 1)"))
        assertTrue("redirects" in ConnectionTester.friendly("handshake failed (301)"))
        assertTrue("404" in ConnectionTester.friendly("handshake failed (404)"))
    }

    @Test fun `redirect and alternate url helpers normalize standard paths`() {
        assertEquals(
            "http://edge.example.test/stalker_portal/c/",
            ConnectionTester.resolveRedirectPortalUrl(
                "http://front.example.test/c/",
                "http://edge.example.test/stalker_portal/server/load.php?foo=bar",
            ),
        )
        assertEquals(
            "http://portal.example.test/c/",
            ConnectionTester.alternatePortalUrl("http://portal.example.test/stalker_portal/c/"),
        )
        assertEquals(
            "http://portal.example.test/stalker_portal/c/",
            ConnectionTester.alternatePortalUrl("http://portal.example.test/c/"),
        )
    }

    @Test fun `connection tester surfaces 301 redirect target without following it`() {
        val interceptor = Interceptor { chain ->
            response(chain, 301, "", location = "http://real.example.test/stalker_portal/server/load.php")
        }
        val result = ConnectionTester.run(validSettings("http://front.example.test/c/"), listOf(interceptor))
        assertIs<TestResult.Failure>(result)
        assertEquals("http://real.example.test/stalker_portal/c/", result.suggestedUrl)
        assertEquals("Use redirected address", result.suggestedLabel)
    }

    @Test fun `connection tester discovers alternate standard path on 404`() {
        val interceptor = Interceptor { chain ->
            val u = chain.request().url.toString()
            when {
                "/stalker_portal/server/load.php" in u && "action=handshake" in u ->
                    response(chain, 200, """{"js":{"token":"abc"}}""")
                "/stalker_portal/server/load.php" in u && "action=get_profile" in u ->
                    response(chain, 200, """{"js":{"status":0,"expire_billing_date":"2028-01-01"}}""")
                else -> response(chain, 404, "Not Found")
            }
        }
        val result = ConnectionTester.run(validSettings("http://portal.example.test/c/"), listOf(interceptor))
        assertIs<TestResult.Failure>(result)
        assertEquals("http://portal.example.test/stalker_portal/c/", result.suggestedUrl)
        assertEquals("Use discovered address", result.suggestedLabel)
    }

    @Test fun `companion server exposes and accepts all identity fields`() {
        var verified: PortalSettings? = null
        var accepted: PortalSettings? = null
        val server = CompanionServer(
            mode = CompanionMode.PORTAL,
            port = 0,
            initialPairingCode = "123456",
            verifyPortal = { s -> verified = s; TestResult.Success("2028-01-01", 10L) },
            onPortalAccepted = { s, _ -> accepted = s; Result.success(Unit) },
        )
        server.start()
        try {
            val port = server.actualPort
            val html = httpGet(port, "/")
            for (name in listOf("name=\"serial\"", "name=\"deviceId\"", "name=\"deviceId2\"", "name=\"stbType\"", "name=\"signature\"")) {
                assertTrue(name in html, "Expected $name in companion form HTML")
            }
            val body = mapOf(
                "pairingCode" to "123456",
                "portalUrl" to "http://portal.example.test/stalker_portal/c/",
                "mac" to mac,
                "serial" to "SN123",
                "deviceId" to "DEV1",
                "deviceId2" to "DEV2",
                "stbType" to "MAG254",
                "signature" to "SIG999",
            ).entries.joinToString("&") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }
            val reply = httpPost(port, "/submit", body)
            assertTrue("200 OK" in reply)
            assertEquals("SN123", verified?.serial)
            assertEquals("DEV1", verified?.deviceId)
            assertEquals("DEV2", verified?.deviceId2)
            assertEquals("MAG254", verified?.stbType)
            assertEquals("SIG999", verified?.signature)
            assertEquals("SIG999", accepted?.signature)
        } finally {
            server.stop()
        }
    }

    @Test fun `backup codec round trip preserves advanced identity fields`() {
        val ps = validSettings(
            serial = "SN123",
            deviceId = "DEV1",
            deviceId2 = "DEV2",
            stbType = "MAG254",
            signature = "SIG999",
        )
        val payload = BackupPayload(
            exportedAtMs = 1_700_000_000_000L,
            profileSnapshot = ProfileSnapshot(
                profiles = emptyList(),
                household = null,
                kidsAllowed = emptyList(),
                hiddenCategories = emptyList(),
                pinnedCategories = emptyList(),
                customGroups = emptyList(),
                customGroupMembers = emptyList(),
                favorites = emptyList(),
                history = emptyList(),
                recentSearches = emptyList(),
                viewingStats = emptyList(),
                sportsReminders = emptyList(),
            ),
            portalSettings = ps,
        )
        val decoded = BackupCodec.decodeJson(BackupCodec.encodeJson(payload))!!
        val out = decoded.portalSettings!!
        assertEquals("SN123", out.serial)
        assertEquals("DEV1", out.deviceId)
        assertEquals("DEV2", out.deviceId2)
        assertEquals("MAG254", out.stbType)
        assertEquals("SIG999", out.signature)
    }

    @Test fun `playback recovery rejoins on 401 after playback started`() {
        val recovery = PlaybackRecovery()
        assertTrue(recovery.shouldRejoin(401, hadPlayed = true))
        assertTrue(!recovery.shouldRejoin(401, hadPlayed = false))
    }

    private fun httpGet(port: Int, path: String): String = Socket("127.0.0.1", port).use { s ->
        val w = OutputStreamWriter(s.getOutputStream(), Charsets.US_ASCII)
        w.write("GET $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nConnection: close\r\n\r\n")
        w.flush()
        s.getInputStream().readBytes().toString(Charsets.UTF_8)
    }

    private fun httpPost(port: Int, path: String, body: String): String = Socket("127.0.0.1", port).use { s ->
        val bytes = body.toByteArray(Charsets.UTF_8)
        val w = OutputStreamWriter(s.getOutputStream(), Charsets.US_ASCII)
        w.write("POST $path HTTP/1.1\r\nHost: 127.0.0.1:$port\r\nContent-Type: application/x-www-form-urlencoded\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n")
        w.flush()
        s.getOutputStream().write(bytes)
        s.getOutputStream().flush()
        s.getInputStream().readBytes().toString(Charsets.UTF_8)
    }
}
