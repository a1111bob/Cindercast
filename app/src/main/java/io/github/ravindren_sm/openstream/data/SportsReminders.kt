package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.profiles.db.SportsReminderEntity
import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.PortalText

/**
 * Pure domain helpers for Live Sports / programme reminders: deterministic IDs, due-window filtering,
 * entity creation, and user-facing toast text. Tested without Android.
 */
object SportsReminderLogic {
    const val DEFAULT_LEAD_MINUTES = 5

    fun reminderId(channelId: String, startSec: Long): String = "$channelId:$startSec"

    fun createEntity(
        profileId: Long,
        channel: LiveChannel,
        programme: EpgProgramme,
        leadMinutes: Int = DEFAULT_LEAD_MINUTES,
    ): SportsReminderEntity = SportsReminderEntity(
        profileId = profileId,
        reminderId = reminderId(channel.id, programme.startSec),
        channelId = channel.id,
        channelNumber = channel.number,
        channelName = channel.name,
        channelCmd = channel.cmd,
        programmeName = programme.name,
        startSec = programme.startSec,
        stopSec = programme.stopSec,
        leadMinutes = leadMinutes,
        triggered = false,
        dismissed = false,
    )

    /**
     * Returns reminders due to fire at [nowSec] in chronological start order:
     * `nowSec >= startSec - leadMinutes * 60L && nowSec < stopSec && !triggered && !dismissed`.
     */
    fun dueReminders(reminders: List<SportsReminderEntity>, nowSec: Long): List<SportsReminderEntity> =
        reminders
            .filter { r ->
                nowSec >= r.startSec - r.leadMinutes * 60L &&
                    nowSec < r.stopSec &&
                    !r.triggered &&
                    !r.dismissed
            }
            .sortedBy { it.startSec }

    fun toastMessage(reminder: SportsReminderEntity): String =
        "Game starting on ${PortalText.decodeEntities(reminder.channelName)} — Press Select to switch"

    fun subtitleMessage(reminder: SportsReminderEntity): String =
        PortalText.decodeEntities(reminder.programmeName)

    fun toLiveChannel(reminder: SportsReminderEntity): LiveChannel =
        LiveChannel(
            id = reminder.channelId,
            number = reminder.channelNumber,
            name = reminder.channelName,
            cmd = reminder.channelCmd,
        )
}
