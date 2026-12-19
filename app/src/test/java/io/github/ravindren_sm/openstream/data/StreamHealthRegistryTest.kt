package io.github.ravindren_sm.openstream.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamHealthRegistryTest {

    @Test fun `marked channel is broken until healthy or TTL expires`() {
        var now = 1_000_000L
        val registry = StreamHealthRegistry(nowMs = { now })

        assertFalse(registry.isBroken("ch-1"))
        assertTrue(registry.brokenIds().isEmpty())

        registry.markFailed("ch-1")
        assertTrue(registry.isBroken("ch-1"))
        assertEquals(setOf("ch-1"), registry.brokenIds())

        now += StreamHealthRegistry.DEFAULT_TTL_MS - 1L
        assertTrue(registry.isBroken("ch-1"))

        now += 1L
        assertFalse(registry.isBroken("ch-1"))
        assertTrue(registry.brokenIds().isEmpty())
    }

    @Test fun `markHealthy and clear remove failed entries immediately`() {
        var now = 5_000L
        val registry = StreamHealthRegistry(ttlMs = 60_000L, nowMs = { now })

        registry.markFailed("ch-a")
        registry.markFailed("ch-b")
        assertEquals(setOf("ch-a", "ch-b"), registry.brokenIds())

        registry.markHealthy("ch-a")
        assertFalse(registry.isBroken("ch-a"))
        assertTrue(registry.isBroken("ch-b"))
        assertEquals(setOf("ch-b"), registry.brokenIds())

        registry.clear()
        assertFalse(registry.isBroken("ch-b"))
        assertTrue(registry.brokenIds().isEmpty())
    }

    @Test fun `re-marking a failed channel refreshes its TTL`() {
        var now = 0L
        val registry = StreamHealthRegistry(ttlMs = 10_000L, nowMs = { now })

        registry.markFailed("ch-1")
        now = 7_000L
        registry.markFailed("ch-1")

        now = 12_000L
        assertTrue(registry.isBroken("ch-1"))

        now = 17_000L
        assertFalse(registry.isBroken("ch-1"))
    }
}
