package io.github.ravindren_sm.openstream.ui.components

import androidx.compose.runtime.Composable
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.PortalText
import io.github.ravindren_sm.openstream.ui.focus.FocusMemory

private const val AUTO = "auto"
private const val STABLE = "stable"

/**
 * The live player's "Quality and stalls" list: the "Fewer stalls" switch (see ReserveHold), the stream's own resolutions when it carries more than one, then the other
 * versions of the channel the portal lists (null while they are being read).
 */
@Composable
fun QualityPicker(
    player: Player, tracks: Tracks, current: LiveChannel, versions: List<LiveChannel>?, versionsFailed: Boolean,
    memory: FocusMemory, fewerStalls: Boolean, onFewerStalls: (Boolean) -> Unit, onChannel: (LiveChannel) -> Unit, onClose: () -> Unit,
) {
    // One entry per picture height the stream offers (the first track of that height).
    val variants = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { g ->
        (0 until g.length).filter { g.isTrackSupported(it) && g.getTrackFormat(it).height > 0 }.map { Triple(g, it, g.getTrackFormat(it).height) }
    }.distinctBy { it.third }.sortedByDescending { it.third }
    val overridden = player.trackSelectionParameters.overrides.values.firstOrNull { it.type == C.TRACK_TYPE_VIDEO }
    val selected = mutableSetOf("c" + current.id)
    val options = mutableListOf<Choice>()
    if (variants.size > 1) {
        options += Choice(AUTO, "Automatic")
        variants.forEach { options += Choice("v" + it.third, "${it.third}p") }
        val chosen = variants.firstOrNull { v -> overridden != null && overridden.mediaTrackGroup == v.first.mediaTrackGroup && v.second in overridden.trackIndices }
        selected += if (chosen == null) AUTO else "v" + chosen.third
    }
    val others = versions.orEmpty()
    if (others.size > 1) others.forEach { options += Choice("c" + it.id, "${it.number}  ${PortalText.decodeEntities(it.name)}") }

    val size = player.videoSize
    val now = if (size.height > 0) "Now playing ${size.width}x${size.height}." else ""
    val note = now + when {
        versionsFailed -> " Could not look for other versions of this channel."
        versions == null -> " Looking for other versions of this channel…"
        options.isEmpty() -> " This channel comes in one quality only."
        else -> ""
    }
    options.add(0, Choice(STABLE, "Fewer stalls (starts about 20 s later)"))
    if (fewerStalls) selected += STABLE
    ChoicePicker(
        title = "Quality and stalls", options = options, selected = selected, multi = false, note = note, memory = memory,
        returnFocusId = null, onClose = onClose,
        onToggle = { id ->
            val params = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
            val variant = variants.firstOrNull { "v" + it.third == id }
            when {
                id == STABLE -> onFewerStalls(!fewerStalls)
                variant != null -> player.trackSelectionParameters = params.addOverride(TrackSelectionOverride(variant.first.mediaTrackGroup, variant.second)).build()
                id == AUTO -> player.trackSelectionParameters = params.build()
                else -> others.firstOrNull { "c" + it.id == id && it.id != current.id }?.let(onChannel)
            }
        },
    )
}
