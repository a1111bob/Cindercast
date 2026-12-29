package io.github.ravindren_sm.cindercast.data

/**
 * Voice search on the Search screen, through keyboard dictation.
 *
 * Fire OS gives apps no speech recognizer (none is installed: no RecognitionService and no RECOGNIZE_SPEECH activity) and
 * keeps the Alexa remote's microphone for Alexa. While the on-screen keyboard is open, though, holding that button types
 * the spoken words into the focused text field. On Android TV the keyboard's own microphone key does the same.
 *
 * These rules tell dictation from typing, so a spoken search can run by itself: the keyboard closes and the results get
 * focus. Nothing here records, stores or logs what was said.
 */
object VoiceSearch {

    /**
     * Whether a change of the box from [before] to [after] looks like dictation rather than typing: dictation puts
     * several characters in at once, typing one at a time (deleting is never dictation).
     */
    fun looksDictated(before: String, after: String): Boolean =
        after.isNotBlank() && after.length - before.length >= DICTATION_MIN_JUMP

    /**
     * The search to run when words were dictated into a box that still held [previous] (the last search) and nothing was
     * typed first: the spoken words alone, not added to the old ones. Text that does not start with [previous] is kept.
     */
    fun spokenPart(previous: String, after: String): String =
        if (previous.isNotEmpty() && after.startsWith(previous)) after.removePrefix(previous).trim().ifEmpty { after.trim() } else after.trim()

    /** Characters that must arrive in one change to count as dictation. */
    const val DICTATION_MIN_JUMP = 2

    /** How long the dictated text must stay unchanged before the search runs (dictation can arrive in pieces). */
    const val DICTATION_SETTLE_MILLIS = 1_000L
}
