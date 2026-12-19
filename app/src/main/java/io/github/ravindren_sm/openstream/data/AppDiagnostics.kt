package io.github.ravindren_sm.openstream.data

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class DiagCategory { NAV, PLAYBACK, FALLBACK, SYSTEM, CRASH }

data class DiagEntry(val timestampMs: Long, val category: DiagCategory, val message: String)

/**
 * Lightweight, privacy-safe, zero-telemetry local ring buffer for playback, fallback, navigation,
 * system, and crash diagnostics. Nothing leaves the device; URLs, MAC addresses, IPv4 addresses,
 * bearer tokens, and secret query parameters are redacted before storage.
 */
object AppDiagnostics {
    const val MAX_ENTRIES = 250
    const val CRASH_FILE = "last-crash.txt"
    private const val MAX_CRASH_BYTES = 8 * 1024

    private val lock = Any()
    private val buffer = ArrayDeque<DiagEntry>(MAX_ENTRIES)
    private val crashInstalled = AtomicBoolean(false)

    private val URL_REGEX = Regex("""https?://\S+""")
    private val MAC_REGEX = Regex("""\b(?:[0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}\b""")
    private val IP_REGEX = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
    private val BEARER_REGEX = Regex("""(?i)(Bearer\s+)[A-Za-z0-9._~+/=-]+""")
    private val PARAM_REGEX = Regex("""(?i)((?:token|api_key|key|password|pass)=)[^\s&;,"']+""")

    fun redact(raw: String): String = raw
        .replace(URL_REGEX, "<url>")
        .replace(MAC_REGEX, "<mac>")
        .replace(IP_REGEX, "<ip>")
        .replace(BEARER_REGEX, "$1<redacted>")
        .replace(PARAM_REGEX, "$1<redacted>")

    fun log(category: DiagCategory, message: String, nowMs: Long = System.currentTimeMillis()) {
        val clean = redact(message)
        synchronized(lock) {
            if (buffer.size >= MAX_ENTRIES) buffer.removeFirst()
            buffer.addLast(DiagEntry(nowMs, category, clean))
        }
    }

    /** Returns a snapshot of recorded entries, newest first. */
    fun entries(): List<DiagEntry> = synchronized(lock) { buffer.asReversed().toList() }

    /** Returns formatted log lines, newest first. */
    fun formattedLines(): List<String> {
        val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
        return entries().map { e -> "[${fmt.format(Date(e.timestampMs))}] [${e.category.name}] ${e.message}" }
    }

    fun count(): Int = synchronized(lock) { buffer.size }

    fun clear() = synchronized(lock) { buffer.clear() }

    fun writeCrash(filesDir: File, throwable: Throwable) {
        val recent = formattedLines().take(20)
        val header = buildString {
            appendLine("Exception: ${throwable.javaClass.name}")
            throwable.message?.let { appendLine("Message: ${redact(it)}") }
            appendLine("Stack:")
            throwable.stackTrace.take(12).forEach { frame ->
                appendLine("  at $frame")
            }
            if (recent.isNotEmpty()) {
                appendLine("Recent events:")
                recent.forEach { appendLine("  $it") }
            }
        }
        val bytes = header.toByteArray(Charsets.UTF_8)
        val capped = if (bytes.size > MAX_CRASH_BYTES) bytes.copyOf(MAX_CRASH_BYTES) else bytes
        File(filesDir, CRASH_FILE).writeBytes(capped)
    }

    fun readLastCrash(filesDir: File): String? {
        val f = File(filesDir, CRASH_FILE)
        if (!f.isFile) return null
        return runCatching { f.readText(Charsets.UTF_8).trim().takeIf { it.isNotEmpty() } }.getOrNull()
    }

    fun clearLastCrash(filesDir: File) {
        val f = File(filesDir, CRASH_FILE)
        if (f.exists()) runCatching { f.delete() }
    }

    fun installCrashHandler(filesDir: File) {
        if (!crashInstalled.compareAndSet(false, true)) return
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
            runCatching { writeCrash(filesDir, throwable) }
            previous?.uncaughtException(thread, throwable)
        }
    }
}
