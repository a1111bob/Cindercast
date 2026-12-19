package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.StalkerResult
import io.github.ravindren_sm.openstream.provider.VodItem

/** Result from a catch-up `tv_archive` link resolution attempt. */
sealed interface ArchiveLinkLookup {
    data object NotConnected : ArchiveLinkLookup
    class Answered(val ok: Boolean, val url: String?) : ArchiveLinkLookup
}

/**
 * Resolves past `tv_archive` programmes via Stalker `type=tv_archive&action=create_link`
 * (`forced_storage="0"`). All URLs and cmds remain strictly in memory and failures return fixed
 * user-facing text ([UNAVAILABLE]).
 */
class CatchUpPlayback(
    private val lookup: (cmd: String, forcedStorage: String) -> ArchiveLinkLookup,
) {
    constructor(session: PortalSession) : this({ cmd, forcedStorage ->
        var url: String? = null
        val result: StalkerResult? = session.withSession { m ->
            m.call { c ->
                val (r, u) = c.tvArchiveCreateLink(cmd = cmd, forcedStorage = forcedStorage)
                url = u
                r
            }
        }
        if (result == null) ArchiveLinkLookup.NotConnected
        else ArchiveLinkLookup.Answered(result.ok, url)
    })

    /** Blocking: resolves a catch-up stream URL for [channel] + [programme]. Call off the main thread. */
    fun resolve(channel: LiveChannel, programme: EpgProgramme): StreamLink {
        val cmd = archiveCmd(channel, programme) ?: return StreamLink.Failed(UNAVAILABLE)
        return resolveCmd(cmd)
    }

    /** Blocking: resolves a catch-up [PlayTarget] (`kind == "CATCHUP"`). Call off the main thread. */
    fun resolve(target: PlayTarget): StreamLink {
        if (target.kind != KIND_CATCHUP) return StreamLink.Failed(UNAVAILABLE)
        val cmd = target.file.playableCmd?.takeIf { it.isNotBlank() }
            ?: target.file.id.takeIf { it.isNotBlank() }
            ?: return StreamLink.Failed(UNAVAILABLE)
        return resolveCmd(cmd)
    }

    private fun resolveCmd(cmd: String): StreamLink = when (val res = lookup(cmd, FORCED_STORAGE_DEFAULT)) {
        ArchiveLinkLookup.NotConnected -> StreamLink.Failed(LiveCatalog.NOT_CONNECTED)
        is ArchiveLinkLookup.Answered -> {
            val url = res.url?.takeIf { it.isNotBlank() }
            if (res.ok && url != null) StreamLink.Ok(url) else StreamLink.Failed(UNAVAILABLE)
        }
    }

    companion object {
        const val KIND_CATCHUP = "CATCHUP"
        const val FORCED_STORAGE_DEFAULT = "0"
        const val UNAVAILABLE = "Catch-up playback is not available for this programme."

        /** Selects the command string to pass to `tv_archive create_link`, or null when unavailable. */
        fun archiveCmd(channel: LiveChannel, programme: EpgProgramme): String? {
            if (!channel.tvArchive && !programme.markArchive) return null
            return programme.archiveCmd?.takeIf { it.isNotBlank() }
                ?: programme.id?.takeIf { it.isNotBlank() }
                ?: channel.cmd?.takeIf { it.isNotBlank() }
        }

        /** Builds a [PlayTarget] for [VodPlayerScreen] when launching catch-up from the TV Guide. */
        fun playTarget(channel: LiveChannel, programme: EpgProgramme): PlayTarget? {
            val cmd = archiveCmd(channel, programme) ?: return null
            val itemId = programme.id?.takeIf { it.isNotBlank() } ?: "${channel.id}:${programme.startSec}"
            val file = VodItem(
                id = itemId,
                name = programme.name,
                isSeries = false,
                isSeason = false,
                isEpisode = false,
                cmd = cmd,
                episodeNumbers = emptyList(),
                posterUri = channel.logo,
            )
            return PlayTarget(
                file = file,
                title = programme.name,
                resumeKey = "catchup:${channel.id}:${programme.startSec}",
                kind = KIND_CATCHUP,
                titleId = channel.id,
                subtitle = channel.name,
                posterUri = channel.logo,
                historyTitle = programme.name,
            )
        }
    }
}
