package io.github.ravindren_sm.cindercast.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceSearchTest {
    @Test fun dictationIsSeveralCharactersAtOnce() {
        assertTrue(VoiceSearch.looksDictated("", "cat in the hat"))
        assertTrue(VoiceSearch.looksDictated("cat", "cat in"))
        assertFalse("one typed letter", VoiceSearch.looksDictated("ca", "cat"))
        assertFalse("deleting", VoiceSearch.looksDictated("cat in", "cat"))
        assertFalse("blank", VoiceSearch.looksDictated("", "   "))
    }

    @Test fun spokenWordsReplaceTheLastSearch() {
        assertEquals("the hat", VoiceSearch.spokenPart("cat", "cat the hat"))
        assertEquals("cat in the hat", VoiceSearch.spokenPart("", "cat in the hat"))
        assertEquals("the hat", VoiceSearch.spokenPart("", " the hat "))
        assertEquals("kept when the keyboard replaced the text", "frozen", VoiceSearch.spokenPart("cat", "frozen"))
        assertEquals("same words said again", "cat", VoiceSearch.spokenPart("cat", "cat"))
    }
}
