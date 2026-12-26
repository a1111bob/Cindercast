package io.github.ravindren_sm.cindercast.data

import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean

enum class DiagCategory { NAV, PLAYBACK, FALLBACK, SYSTEM, CRASH }

data class DiagEntry(val timestampMs: Long, val category: DiagCategory, val message: String)

/**
 * Lightweight, privacy-safe, zero-telemetry local ring buffer for playback, fallback, navigation,
 * system, and crash diagnostics. Nothing leaves the device; URLs, MAC addresses, IPv4/IPv6 addresses,
 * registered portal hosts, bearer tokens, Cookie headers, and secret parameters are redacted before storage.
 */
object AppDiagnostics {
    const val MAX_ENTRIES = 250
    const val CRASH_FILE = "last-crash.txt"
    private const val MAX_CRASH_BYTES = 8 * 1024

    private val lock = Any()
    private val buffer = ArrayDeque<DiagEntry>(MAX_ENTRIES)
    private val crashInstalled = AtomicBoolean(false)
    @Volatile private var sensitiveHosts: List<String> = emptyList()
    @Volatile private var sensitiveMacs: List<String> = emptyList()

    private val URL_REGEX = Regex("""(?i)\b(?:https?|rtmps?|rtsps?|udp|rtp|mms)://\S+""")
    private val MAC_COLON_DASH_REGEX = Regex("""\b(?:[0-9A-Fa-f]{2}[:-]){5}[0-9A-Fa-f]{2}\b""")
    private val MAC_ENCODED_REGEX = Regex("""(?i)\b(?:[0-9A-F]{2}%3A){5}[0-9A-F]{2}\b""")
    private val IPV4_REGEX = Regex("""\b(?:\d{1,3}\.){3}\d{1,3}\b""")
    private val IPV6_REGEX = Regex("""(?i)(?<![A-Za-z0-9:])(?:(?:[0-9a-f]{1,4}:){7}[0-9a-f]{1,4}|(?:[0-9a-f]{1,4}:){1,6}:[0-9a-f]{1,4}|(?:[0-9a-f]{1,4}:){1,5}(?::[0-9a-f]{1,4}){1,2}|(?:[0-9a-f]{1,4}:){1,4}(?::[0-9a-f]{1,4}){1,3}|(?:[0-9a-f]{1,4}:){1,3}(?::[0-9a-f]{1,4}){1,4}|(?:[0-9a-f]{1,4}:){1,2}(?::[0-9a-f]{1,4}){1,5}|[0-9a-f]{1,4}:(?::[0-9a-f]{1,4}){1,6}|::1)(?![A-Za-z0-9:])""")
    private val BEARER_REGEX = Regex("""(?i)(Bearer\s+)[A-Za-z0-9._~+/=-]+""")
    private val COOKIE_HEADER_REGEX = Regex("""(?im)((?:Set-)?Cookie:\s*)[^\r\n]+""")
    private val PARAM_REGEX = Regex("""(?i)((?:token|api_key|key|password|pass|mac|sn|device_id2?|signature)=)(?!<(?:mac|url|ip|host)>)[^\s&;,"']+""")
    private val JSON_SECRET_REGEX = Regex("""(?i)("(?:token|cmd|mac|sn|device_id2?|signature|api_key|password)"\s*:\s*")[^"]*(")""")

    /** Registers the active portal host in memory so bare hostnames in exceptions are redacted. */
    fun registerSensitiveHost(host: String?) {
        val clean = host?.trim()?.lowercase()?.takeIf { it.length >= 4 } ?: return
        synchronized(lock) {
            if (clean !in sensitiveHosts) sensitiveHosts = (sensitiveHosts + clean).takeLast(8)
        }
    }

    /** Registers the active portal MAC in memory (all common spellings) for redaction. */
    fun registerSensitiveMac(mac: String?) {
        val clean = mac?.trim().orEmpty()
        if (clean.length < 12) return
        val compact = clean.replace(Regex("[^0-9A-Fa-f]"), "")
        val variants = buildList {
            add(clean)
            if (compact.length == 12) add(compact)
        }.filter { it.length >= 6 }
        if (variants.isEmpty()) return
        synchronized(lock) {
            sensitiveMacs = (sensitiveMacs + variants).distinct().takeLast(12)
        }
    }

    fun redact(raw: String): String {
        var out = raw
            .replace(URL_REGEX, "<url>")
            .replace(MAC_ENCODED_REGEX, "<mac>")
            .replace(MAC_COLON_DASH_REGEX, "<mac>")
            .replace(COOKIE_HEADER_REGEX, "$1<redacted>")
            .replace(BEARER_REGEX, "$1<redacted>")
            .replace(PARAM_REGEX, "$1<redacted>")
            .replace(JSON_SECRET_REGEX, "$1<redacted>$2")
            .replace(IPV4_REGEX, "<ip>")
            .replace(IPV6_REGEX, "<ip>")
        for (m in sensitiveMacs) {
            out = out.replace(m, "<mac>", ignoreCase = true)
        }
        for (h in sensitiveHosts) {
            out = out.replace(h, "<host>", ignoreCase = true)
        }
        return out
    }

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
