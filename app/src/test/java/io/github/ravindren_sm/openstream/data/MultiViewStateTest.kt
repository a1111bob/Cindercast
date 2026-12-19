package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiViewStateTest {

    private fun ch(id: String) = LiveChannel(id, id, "Channel $id", "ffmpeg http://127.0.0.1/$id")

    @Test fun `strictly 2-up panes with LEFT audio by default`() {
        assertEquals(listOf(MultiViewPane.LEFT, MultiViewPane.RIGHT), MultiViewPane.entries)
        val state = MultiViewState(ch("1"), ch("2"))
        assertEquals(MultiViewPane.LEFT, state.activeAudio)
        assertEquals(1f, state.volumeFor(MultiViewPane.LEFT), 0f)
        assertEquals(0f, state.volumeFor(MultiViewPane.RIGHT), 0f)
    }

    @Test fun `switchAudio and toggleAudio route audio exclusively to one pane`() {
        val state = MultiViewState(ch("1"), ch("2"))
        state.switchAudio(MultiViewPane.RIGHT)
        assertEquals(MultiViewPane.RIGHT, state.activeAudio)
        assertEquals(0f, state.volumeFor(MultiViewPane.LEFT), 0f)
        assertEquals(1f, state.volumeFor(MultiViewPane.RIGHT), 0f)

        assertEquals(MultiViewPane.LEFT, state.toggleAudio())
        assertEquals(1f, state.volumeFor(MultiViewPane.LEFT), 0f)
        assertEquals(0f, state.volumeFor(MultiViewPane.RIGHT), 0f)
    }

    @Test fun `swapPanes and zapActive update channels cleanly`() {
        val c1 = ch("1")
        val c2 = ch("2")
        val c3 = ch("3")
        val list = listOf(c1, c2, c3)

        val single = MultiViewState(c1)
        assertFalse(single.swapPanes())
        single.setChannel(MultiViewPane.RIGHT, c2)
        assertTrue(single.swapPanes())
        assertEquals("2", single.leftChannel.id)
        assertEquals("1", single.rightChannel?.id)

        // Zap active LEFT pane forward (c2 -> c3) and past end (null).
        assertEquals("3", single.zapActive(list, forward = true)?.id)
        assertNull(single.zapActive(list, forward = true))

        // Switch audio to RIGHT pane (c1) and zap forward (c1 -> c2).
        single.switchAudio(MultiViewPane.RIGHT)
        assertEquals("2", single.zapActive(list, forward = true)?.id)
        assertEquals("3", single.leftChannel.id)
        assertEquals("2", single.rightChannel?.id)
    }
}
