package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.LiveChannel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * When the Sports games list counts as stale (so the screen searches again and shows results as they are found). A run once
 * showed a five-day-old list whose every programme had ended as "no NFL games". No portal call is made here.
 */
class GamesSearchStalenessTest {
    private fun search(nowSec: Long) = GamesSearch(LiveCatalog(PortalSession()), GuideLoader(PortalSession()), nowSec = { nowSec })
    private fun listing(start: Long, stop: Long) =
        SportsLogic.NflListing(LiveChannel("1", "1", "FOX", null), EpgProgramme("Bills at Chiefs", null, null, start, stop), live = false, game = true)

    @Test fun nothingSavedIsStaleAndDue() {
        val s = search(1_000)
        assertTrue(s.stale())
        assertTrue(s.due())
    }

    @Test fun aSavedListWithEveryProgrammeEndedIsStale() {
        val s = search(nowSec = 10_000)
        s.restore(listOf(listing(1_000, 5_000)), savedAt = 9_000_000)
        assertTrue(s.stale())
    }

    @Test fun aSavedListWithAGameStillOnIsNotStale() {
        val s = search(nowSec = 3_000)
        s.restore(listOf(listing(1_000, 5_000)), savedAt = 2_000_000)
        assertFalse(s.stale())
    }

    @Test fun dueAfterAnHour() {
        val s = search(nowSec = 3_000)
        s.restore(listOf(listing(1_000, 5_000)), savedAt = 1_000_000)
        assertFalse(s.due(nowMillis = 1_000_000 + GamesSearch.REFRESH_MILLIS - 1))
        assertTrue(s.due(nowMillis = 1_000_000 + GamesSearch.REFRESH_MILLIS))
    }

    @Test fun initialScanStateIsIdleWithDerivedPropertiesCleared() {
        val s = search(nowSec = 1_000)
        assertEquals(GamesScanState.Idle(extended = false), s.scanState)
        assertFalse(s.running)
        assertFalse(s.progressive)
        assertFalse(s.extended)
        assertEquals(0, s.checked)
        assertEquals(0, s.queued)
        assertEquals("", s.current)
    }

    @Test fun restoreDoesNotLeaveIdleScanState() {
        val s = search(nowSec = 3_000)
        s.restore(listOf(listing(1_000, 5_000)), savedAt = 2_000_000)
        assertEquals(GamesScanState.Idle(extended = false), s.scanState)
        assertFalse(s.running)
        assertFalse(s.progressive)
    }
}

class TeamChannelTest {
    @Test fun teamChannelsAreNflPlusATeam() {
        assertTrue(SportsLogic.isTeamChannel("NFL: CAROLINA PANTHERS 4K"))
        assertTrue(SportsLogic.isTeamChannel("NFL: SAN FRANCISCO 49ERS"))
        assertFalse(SportsLogic.isTeamChannel("NFL: REDZONE 4K"))
        assertFalse(SportsLogic.isTeamChannel("NFL NETWORK"))
        assertFalse(SportsLogic.isTeamChannel("FLORIDA PANTHERS"))   // the NHL team: no NFL in the name
    }
}
