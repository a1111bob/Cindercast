package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamFallbackTest {

    private fun ch(id: String, num: String, name: String) =
        LiveChannel(id, num, name, "ffmpeg http://127.0.0.1/$id")

    @Test fun `ranks candidates 4K to FHD to HD to SD and skips broken feeds`() {
        val sd = ch("sd", "10", "Sports SD")
        val hd = ch("hd", "11", "Sports HD")
        val fhd = ch("fhd", "12", "Sports FHD")
        val k4 = ch("4k", "13", "Sports 4K")

        val health = StreamHealthRegistry()
        health.markFailed("4k")

        val controller = StreamFallbackController(listOf(sd, hd, fhd, k4), health)
        // 4K is already broken in registry, so current() starts on FHD.
        assertEquals("fhd", controller.current()?.id)
        assertTrue(controller.hasAlternate())

        // FHD fails -> marks broken, advances to HD.
        val next = controller.advanceOnFailure("fhd")
        assertEquals("hd", next?.id)
        assertTrue(health.isBroken("fhd"))
        assertTrue(controller.hasAlternate())

        // HD fails -> advances to SD (no remaining alternates).
        val last = controller.advanceOnFailure("hd")
        assertEquals("sd", last?.id)
        assertFalse(controller.hasAlternate())

        // SD fails -> exhausted.
        assertNull(controller.advanceOnFailure("sd"))
        assertNull(controller.current())
        assertTrue(health.isBroken("sd"))
    }

    @Test fun `stall constant, qualityRank tiers, and terminal HTTP check match spec`() {
        assertEquals(12_000L, StreamFallbackController.STALL_TIMEOUT_MS)
        assertEquals(4, StreamFallbackController.qualityRank("ESPN 4K"))
        assertEquals(4, StreamFallbackController.qualityRank("ESPN UHD"))
        assertEquals(4, StreamFallbackController.qualityRank("ESPN 2160p"))
        assertEquals(3, StreamFallbackController.qualityRank("ESPN FHD"))
        assertEquals(3, StreamFallbackController.qualityRank("ESPN 1080p"))
        assertEquals(2, StreamFallbackController.qualityRank("ESPN HD"))
        assertEquals(2, StreamFallbackController.qualityRank("ESPN 720p"))
        assertEquals(1, StreamFallbackController.qualityRank("ESPN SD"))
        assertEquals(1, StreamFallbackController.qualityRank("ESPN 480p"))
        assertEquals(0, StreamFallbackController.qualityRank("ESPN"))
        assertEquals(0, StreamFallbackController.qualityRank(""))
        assertTrue(StreamFallbackController.isTerminalHttpStatus(403))
        assertTrue(StreamFallbackController.isTerminalHttpStatus(404))
        assertTrue(StreamFallbackController.isTerminalHttpStatus(500))
        assertFalse(StreamFallbackController.isTerminalHttpStatus(200))
        assertFalse(StreamFallbackController.isTerminalHttpStatus(null))
    }
}
