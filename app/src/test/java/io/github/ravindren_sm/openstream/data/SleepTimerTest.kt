package io.github.ravindren_sm.openstream.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepTimerTest {

    @Test fun `cycle advances OFF to 30m to 60m to 90m to OFF`() {
        val controller = SleepTimerController()
        assertEquals(SleepTimerPreset.OFF, controller.preset)
        assertNull(controller.remainingMs)

        assertEquals(SleepTimerPreset.M30, controller.cycle())
        assertEquals(30 * 60_000L, controller.remainingMs)

        assertEquals(SleepTimerPreset.M60, controller.cycle())
        assertEquals(60 * 60_000L, controller.remainingMs)

        assertEquals(SleepTimerPreset.M90, controller.cycle())
        assertEquals(90 * 60_000L, controller.remainingMs)

        assertEquals(SleepTimerPreset.OFF, controller.cycle())
        assertNull(controller.remainingMs)
    }

    @Test fun `tick counts down and expires once resetting to OFF`() {
        val controller = SleepTimerController()
        assertFalse(controller.tick(1_000L))

        controller.select(SleepTimerPreset.M30)
        assertFalse(controller.tick(29 * 60_000L))
        assertEquals(60_000L, controller.remainingMs)
        assertEquals("01:00", controller.formatRemaining())

        assertTrue(controller.tick(60_000L))
        assertEquals(SleepTimerPreset.OFF, controller.preset)
        assertNull(controller.remainingMs)
        // Subsequent ticks do not re-fire expiration.
        assertFalse(controller.tick(1_000L))
        assertEquals("Sleep timer stopped playback", SleepTimerController.STOPPED_MESSAGE)
    }
}
