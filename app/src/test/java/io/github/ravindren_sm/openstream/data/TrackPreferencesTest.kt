package io.github.ravindren_sm.openstream.data

import android.content.SharedPreferences
import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.VodItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackPreferencesTest {

    private class MemoryPrefs : SharedPreferences {
        private val map = linkedMapOf<String, Any?>()
        override fun getAll(): MutableMap<String, *> = map
        override fun getString(key: String, defValue: String?): String? = (map[key] as? String) ?: defValue
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String, defValue: Int): Int = defValue
        override fun getLong(key: String, defValue: Long): Long = defValue
        override fun getFloat(key: String, defValue: Float): Float = defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = defValue
        override fun contains(key: String): Boolean = map.containsKey(key)
        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            override fun putString(key: String, value: String?) = apply { if (value == null) map.remove(key) else map[key] = value }
            override fun putStringSet(key: String, values: MutableSet<String>?) = this
            override fun putInt(key: String, value: Int) = this
            override fun putLong(key: String, value: Long) = this
            override fun putFloat(key: String, value: Float) = this
            override fun putBoolean(key: String, value: Boolean) = this
            override fun remove(key: String) = apply { map.remove(key) }
            override fun clear() = apply { map.clear() }
            override fun commit(): Boolean = true
            override fun apply() {}
        }
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }

    @Test fun `TrackPrefKey distinguishes channel, series, and movie keys`() {
        val chFhd = LiveChannel("10", "1", "ESPN FHD", null)
        val ch4k = LiveChannel("11", "2", "ESPN 4K", null)
        assertEquals("ch:espn", TrackPrefKey.channelKey(chFhd))
        assertEquals(TrackPrefKey.channelKey(chFhd), TrackPrefKey.channelKey(ch4k))

        val file = VodItem("f1", "Ep 1", false, false, false, "cmd", emptyList())
        val epTarget = PlayTarget(file, "Show S1 E1", ResumeKeys.episode("show42", "s1", "e1"), kind = "EPISODE", titleId = "show42")
        val mvTarget = PlayTarget(file, "Movie", ResumeKeys.movie("mov99"), kind = "MOVIE", titleId = "mov99")

        assertEquals("series:show42", TrackPrefKey.forTarget(epTarget))
        assertEquals("movie:mov99", TrackPrefKey.forTarget(mvTarget))
    }

    @Test fun `store persists audio and subtitles independently and round-trips exportAll importAll`() {
        val store = TrackPreferencesStore(MemoryPrefs())
        val key = TrackPrefKey.seriesKey("show-7")

        store.saveAudio(key, "spa", "Spanish")
        assertEquals(TrackPreference(audioLang = "spa", audioLabel = "Spanish"), store.get(key))

        store.saveSubtitle(key, "eng", "English", disabled = false)
        assertEquals(
            TrackPreference(audioLang = "spa", audioLabel = "Spanish", subLang = "eng", subLabel = "English", subDisabled = false),
            store.get(key),
        )

        store.saveSubtitle(key, null, null, disabled = true)
        val afterDisable = store.get(key)!!
        assertEquals("spa", afterDisable.audioLang)
        assertTrue(afterDisable.subDisabled)
        assertNull(afterDisable.subLang)

        val exported = store.exportAll()
        assertEquals(1, exported.size)

        val restored = TrackPreferencesStore(MemoryPrefs())
        restored.importAll(exported)
        assertEquals(afterDisable, restored.get(key))
        assertFalse(restored.exportAll().isEmpty())

        restored.clear(key)
        assertNull(restored.get(key))
    }

    @Test fun `TrackMatcher matches exact, ISO language equivalents, and label fallbacks`() {
        val candidates = listOf(
            TrackCandidate(0, 0, "eng", "English 2.0"),
            TrackCandidate(0, 1, "eng", "English 5.1"),
            TrackCandidate(0, 2, "spa", "Spanish"),
            TrackCandidate(1, 0, null, "Director Commentary"),
        )

        // Exact lang + label match picks track 1 over track 0.
        assertEquals(1, TrackMatcher.matchTrack(candidates, "en", "English 5.1")?.trackIndex)

        // ISO 639-1 ("es") matches ISO 639-2 ("spa").
        assertEquals(2, TrackMatcher.matchTrack(candidates, "es", null)?.trackIndex)

        // Regional tag ("en-US") matches "eng".
        assertEquals(0, TrackMatcher.matchTrack(candidates, "en-US", null)?.trackIndex)

        // Label-only fallback matches track with null language.
        val commentary = TrackMatcher.matchTrack(candidates, null, "director commentary")
        assertEquals(1, commentary?.groupIndex)
        assertEquals(0, commentary?.trackIndex)

        // Unmatched preference returns null.
        assertNull(TrackMatcher.matchTrack(candidates, "jpn", "Japanese"))
    }
}
