package io.github.ravindren_sm.openstream

import io.github.ravindren_sm.openstream.data.GameGroups
import io.github.ravindren_sm.openstream.data.SportsLogic
import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Test

class GameGroupsTest {
    private var n = 0
    private fun listing(title: String, start: Long, description: String? = null, game: Boolean = true): SportsLogic.NflListing {
        val id = (++n).toString()
        val p = EpgProgramme(name = title, description = description, category = null, startSec = start, stopSec = start + 3 * 3600)
        return SportsLogic.NflListing(LiveChannel(id = id, number = id, name = "Channel $id", cmd = null), p, live = true, game = game)
    }

    @Test fun `one game on many channels is one group`() {
        val groups = GameGroups.group(listOf(
            listing("Steelers at Jaguars", 100_000), listing("NFL: Pittsburgh Steelers vs Jacksonville Jaguars", 100_000),
            listing("Monday Night Football", 98_200), listing("NFL Football", 100_000, description = "The Steelers visit the Jaguars."),
            listing("Jaguars Talk", 100_000, game = false),
        ))
        assertEquals(1, groups.size)
        assertEquals(4, groups[0].feeds.size)
        assertEquals(setOf("STEELERS", "JAGUARS"), groups[0].teams)
    }

    @Test fun `a listing that could be either of two games stays on its own`() {
        val groups = GameGroups.group(listOf(listing("Bills at Chiefs", 100_000), listing("Bears at Packers", 100_000), listing("NFL Football", 100_000)))
        assertEquals(listOf(1, 1, 1), groups.map { it.feeds.size })
    }
}
