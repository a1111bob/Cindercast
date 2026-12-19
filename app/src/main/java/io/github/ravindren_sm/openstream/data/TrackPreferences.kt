package io.github.ravindren_sm.openstream.data

import android.content.SharedPreferences
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import io.github.ravindren_sm.openstream.provider.LiveChannel
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Stable preference keys per live channel, series, or movie. */
object TrackPrefKey {
    fun channelKey(channel: LiveChannel): String =
        "ch:" + ChannelVersions.key(channel.name).ifEmpty { channel.id }

    fun seriesKey(showId: String): String = "series:$showId"

    fun movieKey(movieId: String): String = "movie:$movieId"

    fun forTarget(target: PlayTarget): String = when (target.kind) {
        "EPISODE" -> seriesKey(NextEpisodeLogic.parseKey(target.resumeKey)?.first ?: target.titleId)
        CatchUpPlayback.KIND_CATCHUP -> "ch:${target.titleId}"
        else -> movieKey(target.titleId)
    }
}

/** Remembered audio and subtitle preferences for a channel, series, or movie. */
data class TrackPreference(
    val audioLang: String? = null,
    val audioLabel: String? = null,
    val subLang: String? = null,
    val subLabel: String? = null,
    val subDisabled: Boolean = false,
)

/**
 * Persists per-channel and per-series/movie audio and subtitle selections in [SharedPreferences],
 * with [exportAll] / [importAll] support for encrypted local backups.
 */
class TrackPreferencesStore(private val prefs: SharedPreferences) {

    fun get(key: String): TrackPreference? {
        val raw = prefs.getString(PREFIX + key, null) ?: return null
        return decode(raw)
    }

    fun saveAudio(key: String, lang: String?, label: String?) {
        val current = get(key) ?: TrackPreference()
        val updated = current.copy(
            audioLang = lang?.trim()?.takeIf { it.isNotEmpty() },
            audioLabel = label?.trim()?.takeIf { it.isNotEmpty() },
        )
        prefs.edit().putString(PREFIX + key, encode(updated)).apply()
    }

    fun saveSubtitle(key: String, lang: String?, label: String?, disabled: Boolean) {
        val current = get(key) ?: TrackPreference()
        val updated = current.copy(
            subLang = if (disabled) null else lang?.trim()?.takeIf { it.isNotEmpty() },
            subLabel = if (disabled) null else label?.trim()?.takeIf { it.isNotEmpty() },
            subDisabled = disabled,
        )
        prefs.edit().putString(PREFIX + key, encode(updated)).apply()
    }

    fun clear(key: String) {
        prefs.edit().remove(PREFIX + key).apply()
    }

    fun exportAll(): Map<String, TrackPreference> {
        val out = linkedMapOf<String, TrackPreference>()
        for ((k, v) in prefs.all) {
            if (!k.startsWith(PREFIX) || v !is String) continue
            val decoded = decode(v) ?: continue
            out[k.removePrefix(PREFIX)] = decoded
        }
        return out
    }

    fun importAll(entries: Map<String, TrackPreference>, replaceExisting: Boolean = true) {
        val editor = prefs.edit()
        if (replaceExisting) {
            for (k in prefs.all.keys) {
                if (k.startsWith(PREFIX)) editor.remove(k)
            }
        }
        for ((key, pref) in entries) {
            editor.putString(PREFIX + key, encode(pref))
        }
        editor.apply()
    }

    companion object {
        private const val PREFIX = "tp:"
        private val JSON = Json { ignoreUnknownKeys = true; isLenient = true }

        fun encode(pref: TrackPreference): String = buildJsonObject {
            pref.audioLang?.let { put("al", it) }
            pref.audioLabel?.let { put("an", it) }
            pref.subLang?.let { put("sl", it) }
            pref.subLabel?.let { put("sn", it) }
            put("sd", pref.subDisabled)
        }.toString()

        fun decode(raw: String): TrackPreference? = try {
            val o = JSON.parseToJsonElement(raw) as? JsonObject ?: return null
            TrackPreference(
                audioLang = (o["al"] as? JsonPrimitive)?.contentOrNull,
                audioLabel = (o["an"] as? JsonPrimitive)?.contentOrNull,
                subLang = (o["sl"] as? JsonPrimitive)?.contentOrNull,
                subLabel = (o["sn"] as? JsonPrimitive)?.contentOrNull,
                subDisabled = (o["sd"] as? JsonPrimitive)?.booleanOrNull ?: false,
            )
        } catch (_: Exception) {
            null
        }
    }
}

/** Plain-Kotlin representation of an available Media3 track in a [Tracks.Group]. */
data class TrackCandidate(
    val groupIndex: Int,
    val trackIndex: Int,
    val language: String?,
    val label: String?,
)

/**
 * Pure Kotlin track matching + Media3 application logic so saved language/label preferences
 * match across 2-letter ("en"), 3-letter ("eng"), and regional ("en-US") track metadata.
 */
object TrackMatcher {

    private fun normLang(lang: String?): String? {
        val trimmed = lang?.trim()?.lowercase()?.takeIf { it.isNotEmpty() && it != "und" && it != "zxx" } ?: return null
        return TrackLabels.languageName(trimmed)?.lowercase() ?: trimmed.substringBefore('-').substringBefore('_')
    }

    private fun normLabel(label: String?): String? =
        label?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }

    /**
     * Returns the best matching candidate for [savedLang] and [savedLabel], or null if none match:
     * 1. Both normalized language and normalized label match.
     * 2. Normalized language matches (handling ISO 639-1/639-2 equivalence via [TrackLabels.languageName]).
     * 3. Normalized label matches.
     */
    fun matchTrack(
        candidates: List<TrackCandidate>,
        savedLang: String?,
        savedLabel: String?,
    ): TrackCandidate? {
        val wantLang = normLang(savedLang)
        val wantLabel = normLabel(savedLabel)
        if (wantLang == null && wantLabel == null) return null

        if (wantLang != null && wantLabel != null) {
            candidates.firstOrNull { normLang(it.language) == wantLang && normLabel(it.label) == wantLabel }
                ?.let { return it }
        }
        if (wantLang != null) {
            candidates.firstOrNull { normLang(it.language) == wantLang }
                ?.let { return it }
        }
        if (wantLabel != null) {
            candidates.firstOrNull { normLabel(it.label) == wantLabel }
                ?.let { return it }
        }
        return null
    }

    /** Applies [pref] once to [player] for the delivered [tracks]. Returns true if parameters changed. */
    @androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
    fun apply(player: Player, tracks: Tracks, pref: TrackPreference): Boolean {
        val audioCandidates = mutableListOf<TrackCandidate>()
        val textCandidates = mutableListOf<TrackCandidate>()
        tracks.groups.forEachIndexed { gi, group ->
            for (ti in 0 until group.length) {
                if (!group.isTrackSupported(ti)) continue
                val fmt = group.getTrackFormat(ti)
                val candidate = TrackCandidate(gi, ti, fmt.language, fmt.label)
                when (group.type) {
                    C.TRACK_TYPE_AUDIO -> audioCandidates += candidate
                    C.TRACK_TYPE_TEXT -> textCandidates += candidate
                }
            }
        }

        val builder = player.trackSelectionParameters.buildUpon()
        var changed = false

        val matchedAudio = matchTrack(audioCandidates, pref.audioLang, pref.audioLabel)
        if (matchedAudio != null) {
            val group = tracks.groups[matchedAudio.groupIndex]
            builder.setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, false)
            builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, matchedAudio.trackIndex))
            changed = true
        }

        if (pref.subDisabled) {
            builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            builder.clearOverridesOfType(C.TRACK_TYPE_TEXT)
            changed = true
        } else {
            val matchedText = matchTrack(textCandidates, pref.subLang, pref.subLabel)
            if (matchedText != null) {
                val group = tracks.groups[matchedText.groupIndex]
                builder.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                builder.setOverrideForType(TrackSelectionOverride(group.mediaTrackGroup, matchedText.trackIndex))
                changed = true
            }
        }

        if (changed) {
            player.trackSelectionParameters = builder.build()
        }
        return changed
    }
}
