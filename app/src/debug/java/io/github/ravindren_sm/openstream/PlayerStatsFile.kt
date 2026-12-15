package io.github.ravindren_sm.openstream

import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

/**
 * Debug only: keeps the player's diagnostic lines in a file, because logcat is overwritten within minutes and a stall is
 * usually looked at later. The lines are the ones [PlayerDiagnostics] and [StreamTrafficLog] already write (numbers, codecs,
 * status codes, channel names): no address, path or token. The file keeps its newest [KEEP_CHARS] when it passes [MAX_CHARS].
 * Read with: adb shell run-as <package> cat files/player-log.txt
 */
class PlayerStatsFile(
    private val file: File,
    private val now: () -> Long = System::currentTimeMillis,
    private val echo: (String) -> Unit = { Log.i(PlayerDiagnostics.TAG, it) },
) {
    private val executor = Executors.newSingleThreadExecutor { r -> Thread(r, "player-stats").apply { isDaemon = true } }
    private val time = SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US)

    fun write(line: String) {
        echo(line)
        val at = now()
        executor.execute {
            runCatching {
                file.appendText(time.format(Date(at)) + " " + line + "\n")
                if (file.length() > MAX_CHARS) file.writeText(file.readText().takeLast(KEEP_CHARS).substringAfter('\n'))
            }
        }
    }

    /** Waits for queued lines to be written (tests). */
    fun flush() { executor.submit {}.get() }

    companion object {
        const val FILE_NAME = "player-log.txt"
        const val MAX_CHARS = 1_000_000
        const val KEEP_CHARS = 800_000
    }
}
