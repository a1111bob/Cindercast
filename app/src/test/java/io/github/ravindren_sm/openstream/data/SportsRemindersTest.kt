package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.profiles.db.SportsReminderEntity
import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsRemindersTest {
    private fun reminder(
        channelId: String = "10",
        channelName: String = "ESPN HD",
        startSec: Long = 10_000L,
        stopSec: Long = 17_200L,
        leadMinutes: Int = 5,
        triggered: Boolean = false,
        dismissed: Boolean = false,
    ) = SportsReminderEntity(
        profileId = 1L,
        reminderId = SportsReminderLogic.reminderId(channelId, startSec),
        channelId = channelId,
        channelNumber = "206",
        channelName = channelName,
        channelCmd = "ffmpeg http://localhost/ch/$channelId",
        programmeName = "Bills at Chiefs",
        startSec = startSec,
        stopSec = stopSec,
        leadMinutes = leadMinutes,
        triggered = triggered,
        dismissed = dismissed,
    )

    @Test
    fun `reminderId formats channelId colon startSec deterministically`() {
        assertEquals("42:1700003600", SportsReminderLogic.reminderId("42", 1_700_003_600L))
    }

    @Test
    fun `dueReminders filters lead window, stop time, triggered and dismissed flags`() {
        val early = reminder(channelId = "1", startSec = 10_000L, stopSec = 15_000L, leadMinutes = 5)
        val exactLead = reminder(channelId = "2", startSec = 10_000L, stopSec = 15_000L, leadMinutes = 5)
        val alreadyTriggered = reminder(channelId = "3", startSec = 10_000L, stopSec = 15_000L, triggered = true)
        val alreadyDismissed = reminder(channelId = "4", startSec = 10_000L, stopSec = 15_000L, dismissed = true)
        val alreadyEnded = reminder(channelId = "5", startSec = 5_000L, stopSec = 9_700L)

        // At 9_699s (301s before 10_000s), 5m (300s) lead has NOT opened yet
        assertTrue(SportsReminderLogic.dueReminders(listOf(early), 9_699L).isEmpty())

        // At 9_700s (exactly 300s before 10_000s), exactLead is due, while triggered/dismissed/ended are skipped
        val due = SportsReminderLogic.dueReminders(
            listOf(exactLead, alreadyTriggered, alreadyDismissed, alreadyEnded),
            9_700L,
        )
        assertEquals(listOf("2:10000"), due.map { it.reminderId })

        // At stopSec (15_000L), reminder is expired and no longer due
        assertTrue(SportsReminderLogic.dueReminders(listOf(exactLead), 15_000L).isEmpty())
    }

    @Test
    fun `formatting helpers decode HTML entities and match expected toast wording`() {
        val ch = LiveChannel("10", "206", "ESPN &amp; Deportes", "ffmpeg http://localhost/ch/10")
        val prog = EpgProgramme("Sunday Night Football &amp; Show", null, null, 20_000L, 27_200L)
        val entity = SportsReminderLogic.createEntity(1L, ch, prog)
        assertEquals("10:20000", entity.reminderId)
        assertEquals("Game starting on ESPN & Deportes — Press Select to switch", SportsReminderLogic.toastMessage(entity))
        assertEquals("Sunday Night Football & Show", SportsReminderLogic.subtitleMessage(entity))
        val targetCh = SportsReminderLogic.toLiveChannel(entity)
        assertEquals("10", targetCh.id)
        assertEquals("206", targetCh.number)
    }
}
