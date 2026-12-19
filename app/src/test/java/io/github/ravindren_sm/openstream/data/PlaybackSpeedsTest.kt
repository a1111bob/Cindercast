package io.github.ravindren_sm.openstream.data

import org.junit.Assert.assertEquals
import org.junit.Test

class PlaybackSpeedsTest {

    @Test fun `options, labels, and cycling match VOD speed contract`() {
        assertEquals(listOf(0.5f, 0.75f, 1.0f, 1.25f, 1.5f, 2.0f), PlaybackSpeeds.OPTIONS)
        assertEquals("0.5x", PlaybackSpeeds.label(0.5f))
        assertEquals("0.75x", PlaybackSpeeds.label(0.75f))
        assertEquals("1.0x", PlaybackSpeeds.label(1.0f))
        assertEquals("1.25x", PlaybackSpeeds.label(1.25f))
        assertEquals("1.5x", PlaybackSpeeds.label(1.5f))
        assertEquals("2.0x", PlaybackSpeeds.label(2.0f))

        assertEquals(1.25f, PlaybackSpeeds.next(1.0f))
        assertEquals(0.5f, PlaybackSpeeds.next(2.0f))
    }
}
