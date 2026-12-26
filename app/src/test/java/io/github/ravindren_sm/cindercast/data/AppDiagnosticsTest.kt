package io.github.ravindren_sm.cindercast.data

import io.github.ravindren_sm.cindercast.provider.LiveChannel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.nio.file.Files

class AppDiagnosticsTest {

    @Before fun setUp() {
        AppDiagnostics.clear()
    }

    @After fun tearDown() {
        AppDiagnostics.clear()
    }

    @Test fun `ring buffer bounds to MAX_ENTRIES and keeps newest first`() {
        val total = AppDiagnostics.MAX_ENTRIES + 25
        for (i in 1..total) {
            AppDiagnostics.log(DiagCategory.NAV, "event-$i", nowMs = i.toLong() * 1000L)
        }
        assertEquals(AppDiagnostics.MAX_ENTRIES, AppDiagnostics.count())
        val snapshot = AppDiagnostics.entries()
        assertEquals("event-$total", snapshot.first().message)
        assertEquals("event-26", snapshot.last().message)
    }

    @Test fun `redact strips urls, macs, ips, bearer tokens, and secret params`() {
        val raw = "GET http://example.invalid/stalker?token=abc123&api_key=xyz987 mac=00:1A:79:AA:BB:CC ip=10.20.30.40 Authorization: Bearer secret.jwt.token password=pw!"
        val clean = AppDiagnostics.redact(raw)

        assertFalse(clean.contains("example.invalid"))
        assertFalse(clean.contains("abc123"))
        assertFalse(clean.contains("xyz987"))
        assertFalse(clean.contains("00:1A:79:AA:BB:CC"))
        assertFalse(clean.contains("10.20.30.40"))
        assertFalse(clean.contains("secret.jwt.token"))
        assertFalse(clean.contains("pw!"))
        assertTrue(clean.contains("<url>"))
        assertTrue(clean.contains("<mac>"))
        assertTrue(clean.contains("<ip>"))
        assertTrue(clean.contains("Bearer <redacted>"))
    }

    @Test fun `writeCrash readLastCrash and clearLastCrash round-trip with redaction`() {
        val dir = Files.createTempDirectory("cindercast-diag-test").toFile()
        try {
            AppDiagnostics.log(DiagCategory.PLAYBACK, "error on https://example.invalid/stream?token=topsecret")
            val ex = IllegalStateException("Boom at 10.0.0.5 mac 00:1A:79:11:22:33 token=hide_me")
            AppDiagnostics.writeCrash(dir, ex)

            val saved = AppDiagnostics.readLastCrash(dir)
            assertNotNull(saved)
            assertTrue(saved!!.contains("IllegalStateException"))
            assertFalse(saved.contains("10.0.0.5"))
            assertFalse(saved.contains("00:1A:79:11:22:33"))
            assertFalse(saved.contains("hide_me"))
            assertFalse(saved.contains("topsecret"))
            assertTrue(saved.contains("Recent events:"))

            AppDiagnostics.clearLastCrash(dir)
            assertNull(AppDiagnostics.readLastCrash(dir))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test fun `StreamFallbackController logs FALLBACK event on advanceOnFailure`() {
        val c1 = LiveChannel("1", "1", "Sports 4K", "ffmpeg http://127.0.0.1/1")
        val c2 = LiveChannel("2", "2", "Sports FHD", "ffmpeg http://127.0.0.1/2")
        val controller = StreamFallbackController(listOf(c1, c2))

        val next = controller.advanceOnFailure("1")
        assertEquals("2", next?.id)

        val entries = AppDiagnostics.entries()
        assertTrue(entries.any { it.category == DiagCategory.FALLBACK && it.message.contains("id=1") && it.message.contains("next=2") })
    }

    @Test fun `redact masks rtmp, ipv6, dash and encoded macs, cookies, json secrets, and registered host`() {
        AppDiagnostics.registerSensitiveHost("secret-portal.example.test")
        AppDiagnostics.registerSensitiveMac("00:1A:79:12:34:56")
        val raw = "UnknownHostException: secret-portal.example.test rtmp://stream.test/live " +
            "addr=2001:db8:85a3::8a2e:370:7334 dash=00-1A-79-AA-BB-CC enc=00%3A1A%3A79%3ADD%3AEE%3AFF " +
            "compact=001A79123456 sn=SN999 device_id=DEV111 signature=SIG222\n" +
            "Cookie: session=abc999\n" +
            """{"token":"tok_xyz","cmd":"ffmpeg http://x/y"}"""
        val clean = AppDiagnostics.redact(raw)

        for (secret in listOf(
            "secret-portal.example.test",
            "rtmp://stream.test/live",
            "2001:db8:85a3::8a2e:370:7334",
            "00-1A-79-AA-BB-CC",
            "00%3A1A%3A79%3ADD%3AEE%3AFF",
            "001A79123456",
            "SN999",
            "DEV111",
            "SIG222",
            "session=abc999",
            "tok_xyz",
        )) {
            assertFalse("Expected '$secret' to be redacted in: $clean", clean.contains(secret))
        }
    }
}
