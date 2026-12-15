package io.github.ravindren_sm.openstream

import io.github.ravindren_sm.openstream.data.ReserveHold
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReserveHoldTest {
    @Test fun `starts once the cushion is there or the wait is used up`() {
        assertFalse(ReserveHold.ready(20_000, 5_000))
        assertTrue(ReserveHold.ready(40_000, 18_000))
        assertTrue(ReserveHold.ready(16_000, 35_000))
        assertEquals(20, ReserveHold.secondsLeft(20_000, 5_000))
        assertEquals(1, ReserveHold.secondsLeft(39_900, 5_000))
    }
}
