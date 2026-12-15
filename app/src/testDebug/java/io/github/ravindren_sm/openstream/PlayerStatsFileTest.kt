package io.github.ravindren_sm.openstream

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlayerStatsFileTest {
    @Test fun `lines are appended with a time and the file keeps only its newest part`() {
        val file = File.createTempFile("player-log", ".txt").apply { delete(); deleteOnExit() }
        val stats = PlayerStatsFile(file, now = { 0L }, echo = {})
        stats.write("first"); stats.flush()
        assertTrue(file.readText().trimEnd().endsWith(" first"))
        repeat(12_000) { stats.write("line $it " + "x".repeat(90)) }
        stats.flush()
        assertTrue(file.length() <= PlayerStatsFile.MAX_CHARS)
        assertTrue(file.readLines().last().contains("line 11999 "))
        assertEquals(false, file.readText().contains(" first\n"))
    }
}
