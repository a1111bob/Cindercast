package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.nav.Route
import io.github.ravindren_sm.openstream.provider.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveMiniPlayerTest {

    private class FakeHandle : MiniPlayerHandle {
        var playCalls = 0
        var pauseCalls = 0
        var releaseCalls = 0
        var lastMuted: Boolean? = null

        override fun play() { playCalls++ }
        override fun pause() { pauseCalls++ }
        override fun setMuted(muted: Boolean) { lastMuted = muted }
        override fun release() { releaseCalls++ }
    }

    private fun ch(id: String, name: String = "Channel $id") =
        LiveChannel(id = id, number = id, name = name, cmd = "ffmpeg http://127.0.0.1/live/$id")

    @Test fun `startOrUpdate sets state and claimForFullScreen transfers without releasing`() {
        val controller = LiveMiniPlayerController()
        val handle = FakeHandle()
        val list = listOf(ch("1"), ch("2"))

        assertFalse(controller.isActive)
        controller.startOrUpdate(
            channel = list[1],
            channels = list,
            index = 1,
            streamUrl = "http://127.0.0.1/stream/SECRET_TOKEN.m3u8",
            handle = handle,
            paused = false,
        )

        assertTrue(controller.isActive)
        assertEquals("2", controller.activeChannel?.id)
        assertEquals(2, controller.sourceChannels.size)
        assertEquals(1, controller.sourceIndex)
        assertFalse(controller.isPaused)
        assertEquals(1, handle.playCalls)
        assertEquals(false, handle.lastMuted)
        // Stream URL never leaks into toString().
        assertFalse(controller.toString().contains("SECRET_TOKEN"))

        // Null channelId must not act as a wildcard match.
        assertNull(controller.claimForFullScreen(null))
        assertTrue(controller.isActive)

        // Mismatched channel does not claim ownership.
        assertNull(controller.claimForFullScreen("1"))
        assertTrue(controller.isActive)

        // Matching channel claims ownership and clears mini-player without releasing.
        val claimed = controller.claimForFullScreen("2")
        assertNotNull(claimed)
        assertEquals("2", claimed!!.channel.id)
        assertEquals("http://127.0.0.1/stream/SECRET_TOKEN.m3u8", claimed.streamUrl)
        assertFalse(controller.isActive)
        assertEquals(0, handle.releaseCalls)

        // Fallback channel active at sourceIndex=0 can be claimed via originating source channel ID.
        val fallbackHandle = FakeHandle()
        val orig = ch("10", "ESPN 4K")
        val fallback = ch("11", "ESPN HD")
        controller.startOrUpdate(fallback, listOf(orig), 0, "http://127.0.0.1/11.m3u8", handle = fallbackHandle)
        val claimedFallback = controller.claimForFullScreen("10")
        assertNotNull(claimedFallback)
        assertEquals("11", claimedFallback!!.channel.id)
        assertFalse(controller.isActive)
        assertEquals(0, fallbackHandle.releaseCalls)
    }

    @Test fun `togglePause and stop control handle lifecycle`() {
        val controller = LiveMiniPlayerController()
        val handle = FakeHandle()
        controller.startOrUpdate(ch("1"), listOf(ch("1")), 0, "http://127.0.0.1/1.m3u8", handle = handle)

        controller.togglePause()
        assertTrue(controller.isPaused)
        assertEquals(1, handle.pauseCalls)

        controller.togglePause()
        assertFalse(controller.isPaused)
        assertEquals(2, handle.playCalls)

        controller.stop()
        assertFalse(controller.isActive)
        assertNull(controller.streamUrl)
        assertEquals(1, handle.releaseCalls)
    }

    @Test fun `releases immediately on VOD_PLAYER, MULTI_VIEW, ON_STOP, and portalEpoch change`() {
        val controller = LiveMiniPlayerController()

        // Guide & Live TV browsing keep the mini-player active.
        val h1 = FakeHandle()
        controller.startOrUpdate(ch("1"), listOf(ch("1")), 0, null, handle = h1)
        controller.onRouteChanged(Route.TV_GUIDE)
        controller.onRouteChanged(Route.LIVE_TV)
        assertTrue(controller.isActive)
        assertEquals(0, h1.releaseCalls)

        // Entering VOD_PLAYER releases immediately.
        controller.onRouteChanged(Route.VOD_PLAYER)
        assertFalse(controller.isActive)
        assertEquals(1, h1.releaseCalls)

        // Entering MULTI_VIEW releases immediately.
        val h2 = FakeHandle()
        controller.startOrUpdate(ch("2"), listOf(ch("2")), 0, null, handle = h2)
        controller.onRouteChanged(Route.MULTI_VIEW)
        assertFalse(controller.isActive)
        assertEquals(1, h2.releaseCalls)

        // Lifecycle ON_STOP releases immediately.
        val h3 = FakeHandle()
        controller.startOrUpdate(ch("3"), listOf(ch("3")), 0, null, handle = h3)
        controller.onLifecycleStop()
        assertFalse(controller.isActive)
        assertEquals(1, h3.releaseCalls)

        // portalEpoch change releases immediately.
        val h4 = FakeHandle()
        controller.startOrUpdate(ch("4"), listOf(ch("4")), 0, null, handle = h4)
        controller.onPortalEpochChanged(0) // unchanged
        assertTrue(controller.isActive)
        controller.onPortalEpochChanged(1)
        assertFalse(controller.isActive)
        assertEquals(1, h4.releaseCalls)
    }
}
