package io.github.ravindren_sm.cindercast.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.BindException
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketException
import java.net.SocketTimeoutException
import java.net.URLDecoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/** What the local-network companion web form collects or serves. */
enum class CompanionMode { PORTAL, TMDB, BACKUP_UPLOAD, BACKUP_DOWNLOAD }

/** Current lifecycle state of [CompanionServer]. */
sealed interface CompanionStatus {
    data object Stopped : CompanionStatus
    data class Running(val url: String?, val port: Int, val pairingCode: String) : CompanionStatus {
        val displayUrl: String get() = url ?: "http://<this-tv-ip>:$port"
    }
    data class PortBusy(val message: String) : CompanionStatus
    data class Failed(val message: String) : CompanionStatus
}

/**
 * Pure [ServerSocket] HTTP/1.1 companion web server (`:8080`) so household users can paste long
 * portal URLs, MAC addresses, or TMDB keys from a phone browser on the same LAN.
 *
 * Security invariants:
 * - Binds only while Setup's portal step or the TMDB key dialog is open; stops immediately on close/`ON_STOP`.
 * - Uses `reuseAddress = true`, 5 s socket read timeout, 8 KB header limit, and 16 KB body limit.
 * - Requires a fresh 6-digit [pairingCode] per session, rotates the code after a 60 s lockout (5 wrong attempts),
 *   and stops accepting after 15 cumulative failures.
 * - Enforces `Host` and same-origin `Origin` checks on `POST /submit` and adds `nosniff`/`DENY` response headers.
 * - Validates inputs and verifies portal connectivity via [verifyPortal] before calling [onPortalAccepted].
 * - Never logs or echoes credentials, URLs, MACs, or keys.
 */
class CompanionServer(
    private val mode: CompanionMode,
    private val port: Int = DEFAULT_PORT,
    initialPairingCode: String = generatePairingCode(),
    private val verifyPortal: suspend (PortalSettings) -> TestResult = { ConnectionTester.run(it) },
    private val onPortalAccepted: suspend (PortalSettings, TestResult.Success) -> Result<Unit> = { _, _ -> Result.success(Unit) },
    private val onTmdbAccepted: suspend (String) -> Result<Unit> = { Result.success(Unit) },
    private val onBackupUploaded: suspend (String, ByteArray) -> Result<Unit> = { _, _ -> Result.success(Unit) },
    private val backupDownloadProvider: suspend () -> Pair<String, ByteArray>? = { null },
    private val discoverIp: () -> String? = ::discoverLanIpv4,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    var pairingCode: String = initialPairingCode
        private set

    var status: CompanionStatus by mutableStateOf(CompanionStatus.Stopped)
        private set

    @Volatile
    var actualPort: Int = -1
        private set

    @Volatile
    private var boundLanIp: String? = null

    private val running = AtomicBoolean(false)
    private val submissionAccepted = AtomicBoolean(false)
    private val lock = Any()
    private var serverSocket: ServerSocket? = null
    private var acceptThread: Thread? = null
    private var workers: ExecutorService? = null

    private val authLock = Any()
    private sealed interface PairingAuthState {
        data class Active(val code: String, val attempts: Int, val totalFailures: Int) : PairingAuthState
        data class Locked(val untilMillis: Long, val totalFailures: Int) : PairingAuthState
        data object Exhausted : PairingAuthState
        data object Accepted : PairingAuthState
    }
    private var authState: PairingAuthState = PairingAuthState.Active(initialPairingCode, attempts = 0, totalFailures = 0)

    fun start(): CompanionStatus {
        synchronized(lock) {
            if (running.get()) return status
            val ss = try {
                ServerSocket().apply {
                    reuseAddress = true
                    bind(InetSocketAddress(port))
                }
            } catch (_: BindException) {
                actualPort = -1
                status = CompanionStatus.PortBusy(PORT_BUSY_MESSAGE)
                return status
            } catch (_: IOException) {
                actualPort = -1
                status = CompanionStatus.Failed("Could not start phone setup on this device.")
                return status
            }
            val boundPort = ss.localPort
            actualPort = boundPort
            serverSocket = ss
            submissionAccepted.set(false)
            running.set(true)
            val pool = Executors.newFixedThreadPool(MAX_WORKERS) { r ->
                Thread(r, "companion-worker").apply { isDaemon = true }
            }
            workers = pool
            val lanIp = runCatching { discoverIp() }.getOrNull()
            boundLanIp = lanIp
            val url = lanIp?.let { "http://$it:$boundPort" }
            val current = CompanionStatus.Running(url, boundPort, pairingCode)
            status = current
            acceptThread = Thread({ acceptLoop(ss, pool) }, "companion-accept").apply {
                isDaemon = true
                start()
            }
            return current
        }
    }

    fun stopAccepting() {
        val ss: ServerSocket?
        synchronized(lock) {
            running.set(false)
            ss = serverSocket
            serverSocket = null
            actualPort = -1
        }
        runCatching { ss?.close() }
    }

    fun stop() {
        val ss: ServerSocket?
        val pool: ExecutorService?
        val thread: Thread?
        synchronized(lock) {
            running.set(false)
            ss = serverSocket
            serverSocket = null
            pool = workers
            workers = null
            thread = acceptThread
            acceptThread = null
            actualPort = -1
            status = CompanionStatus.Stopped
        }
        runCatching { ss?.close() }
        runCatching { pool?.shutdownNow() }
        if (thread != null && thread !== Thread.currentThread()) {
            runCatching { thread.join(300) }
        }
    }

    private fun acceptLoop(ss: ServerSocket, pool: ExecutorService) {
        while (running.get() && !ss.isClosed) {
            val client = try {
                ss.accept()
            } catch (_: SocketException) {
                break
            } catch (_: IOException) {
                if (!running.get()) break else continue
            }
            try {
                pool.execute { handleClient(client) }
            } catch (_: Exception) {
                runCatching { client.close() }
            }
        }
    }

    private fun handleClient(socket: Socket) {
        try {
            socket.soTimeout = SOCKET_TIMEOUT_MS
            val input = BufferedInputStream(socket.getInputStream())
            val output = socket.getOutputStream()

            val headerBlock = readHeaders(input) ?: run {
                writeResponse(output, 400, "Bad Request", "text/plain; charset=utf-8", "Malformed request.")
                return
            }
            if (headerBlock.tooLarge) {
                writeResponse(output, 431, "Request Header Fields Too Large", "text/plain; charset=utf-8", "Request headers exceed 8 KB limit.")
                return
            }
            val lines = headerBlock.text.split("\r\n", "\n").filter { it.isNotBlank() }
            if (lines.isEmpty()) {
                writeResponse(output, 400, "Bad Request", "text/plain; charset=utf-8", "Empty request.")
                return
            }
            val requestParts = lines[0].trim().split(Regex("\\s+"))
            if (requestParts.size < 2 || requestParts[0].isEmpty() || requestParts[1].isEmpty()) {
                writeResponse(output, 400, "Bad Request", "text/plain; charset=utf-8", "Invalid request line.")
                return
            }
            val method = requestParts[0].uppercase()
            val rawPath = requestParts[1].substringBefore('?')
            val headers = HashMap<String, String>()
            for (i in 1 until lines.size) {
                val colon = lines[i].indexOf(':')
                if (colon > 0) {
                    headers[lines[i].substring(0, colon).trim().lowercase()] = lines[i].substring(colon + 1).trim()
                }
            }

            when {
                method == "GET" && (rawPath == "/" || rawPath == "/index.html") -> {
                    writeResponse(output, 200, "OK", "text/html; charset=utf-8", renderFormHtml())
                }
                rawPath == "/submit" && method != "POST" -> {
                    writeResponse(output, 405, "Method Not Allowed", "text/plain; charset=utf-8", "Use POST to submit.")
                }
                method == "POST" && rawPath == "/submit" -> {
                    handleSubmit(socket, input, output, headers)
                }
                else -> {
                    writeResponse(output, 404, "Not Found", "text/plain; charset=utf-8", "Not found.")
                }
            }
        } catch (_: SocketTimeoutException) {
            // Timed out waiting on slow/idle client; close quietly.
        } catch (_: IOException) {
            // Client disconnected.
        } finally {
            runCatching { socket.close() }
        }
    }

    private fun isAllowedHost(hostHeader: String?): Boolean {
        val raw = hostHeader?.trim()?.lowercase() ?: return false
        val portNow = actualPort
        if (portNow <= 0) return false
        val allowed = buildSet {
            add("127.0.0.1:$portNow")
            add("localhost:$portNow")
            add("127.0.0.1")
            add("localhost")
            boundLanIp?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }?.let { ip ->
                add("$ip:$portNow")
                add(ip)
            }
        }
        return raw in allowed
    }

    private fun handleSubmit(socket: Socket, input: InputStream, output: OutputStream, headers: Map<String, String>) {
        val hostHeader = headers["host"]?.trim()
        if (!isAllowedHost(hostHeader)) {
            writeResponse(output, 403, "Forbidden", "text/plain; charset=utf-8", "Invalid Host header.")
            return
        }
        val originHeader = headers["origin"]?.trim()
        if (!originHeader.isNullOrEmpty() && !originHeader.equals("http://$hostHeader", ignoreCase = true)) {
            writeResponse(output, 403, "Forbidden", "text/plain; charset=utf-8", "Cross-origin request blocked.")
            return
        }
        if (mode == CompanionMode.BACKUP_UPLOAD) {
            handleBackupUpload(socket, input, output, headers)
            return
        }
        val lenStr = headers["content-length"]
        val contentLength = lenStr?.toIntOrNull()
        if (contentLength == null || contentLength < 0) {
            writeResponse(output, 411, "Length Required", "text/plain; charset=utf-8", "Content-Length required.")
            return
        }
        if (contentLength > MAX_BODY_BYTES) {
            writeResponse(output, 413, "Payload Too Large", "text/plain; charset=utf-8", "Request body exceeds 16 KB limit.")
            return
        }
        val bodyBytes = readExact(input, contentLength) ?: run {
            writeResponse(output, 400, "Bad Request", "text/plain; charset=utf-8", "Incomplete request body.")
            return
        }
        val contentType = headers["content-type"].orEmpty().lowercase()
        val wantsHtml = headers["accept"].orEmpty().contains("text/html", ignoreCase = true) && !contentType.contains("application/json")
        val params = parseBody(String(bodyBytes, Charsets.UTF_8), contentType)

        fun respond(code: Int, reason: String, message: String) {
            if (wantsHtml) {
                writeResponse(output, code, reason, "text/html; charset=utf-8", renderResultHtml(code == 200, message))
            } else {
                writeResponse(output, code, reason, "text/plain; charset=utf-8", message)
            }
        }

        val submittedCode = params["pairingCode"]?.trim().orEmpty()
        val authOutcome = checkPairingCode(submittedCode)
        when (authOutcome) {
            is AuthOutcome.Locked -> {
                respond(429, "Too Many Requests", "Too many wrong pairing codes. Try again in 60 seconds.")
                return
            }
            is AuthOutcome.Exhausted -> {
                respond(403, "Forbidden", "Too many failed pairing attempts. Reopen setup on TV.")
                return
            }
            is AuthOutcome.Wrong -> {
                respond(403, "Forbidden", "Wrong pairing code. ${authOutcome.remaining} attempts left.")
                return
            }
            AuthOutcome.Ok -> Unit
        }

        when (mode) {
            CompanionMode.PORTAL -> {
                val url = params["portalUrl"] ?: params["url"].orEmpty()
                val mac = params["mac"].orEmpty()
                val serial = params["serial"].orEmpty()
                val deviceId = params["deviceId"].orEmpty()
                val deviceId2 = params["deviceId2"].orEmpty()
                val stbType = params["stbType"].orEmpty()
                val signature = params["signature"].orEmpty()
                when (val v = PortalSettings.validate(url, mac, serial, deviceId, deviceId2, stbType, signature)) {
                    is PortalSettings.Result.Invalid -> {
                        respond(422, "Unprocessable Entity", v.problems.joinToString(" ") { it.message })
                    }
                    is PortalSettings.Result.Valid -> {
                        when (val test = runBlocking { verifyPortal(v.settings) }) {
                            is TestResult.Failure -> {
                                respond(422, "Unprocessable Entity", "Connection failed. ${test.message}")
                            }
                            is TestResult.Success -> {
                                if (!submissionAccepted.compareAndSet(false, true)) {
                                    respond(409, "Conflict", "Pairing already completed.")
                                    return
                                }
                                val saved = runBlocking { onPortalAccepted(v.settings, test) }
                                if (saved.isSuccess) {
                                    stopAccepting()
                                    respond(200, "OK", "Connection verified and saved on TV. You can close this page.")
                                } else {
                                    submissionAccepted.set(false)
                                    respond(500, "Internal Server Error", "Could not save the settings on this device.")
                                }
                            }
                            TestResult.Idle, TestResult.Testing -> {
                                respond(422, "Unprocessable Entity", "Connection test did not complete.")
                            }
                        }
                    }
                }
            }
            CompanionMode.TMDB -> {
                val key = (params["tmdbKey"] ?: params["key"].orEmpty()).trim()
                if (!TMDB_KEY_REGEX.matches(key)) {
                    respond(422, "Unprocessable Entity", "Enter a valid API key (16–512 printable ASCII characters, no spaces).")
                    return
                }
                if (!submissionAccepted.compareAndSet(false, true)) {
                    respond(409, "Conflict", "Pairing already completed.")
                    return
                }
                val saved = runBlocking { onTmdbAccepted(key) }
                if (saved.isSuccess) {
                    synchronized(authLock) { authState = PairingAuthState.Accepted }
                    stopAccepting()
                    respond(200, "OK", "API key sent to TV. You can close this page.")
                } else {
                    submissionAccepted.set(false)
                    respond(500, "Internal Server Error", "Could not save the API key on this device.")
                }
            }
            CompanionMode.BACKUP_DOWNLOAD -> {
                val item = runBlocking { backupDownloadProvider() }
                if (item == null) {
                    respond(404, "Not Found", "No backup file available to download.")
                    return
                }
                val (rawName, bytes) = item
                val safeName = sanitizeBackupFilename(rawName)
                if (!submissionAccepted.compareAndSet(false, true)) {
                    respond(409, "Conflict", "Download already completed.")
                    return
                }
                synchronized(authLock) { authState = PairingAuthState.Accepted }
                stopAccepting()
                writeBinaryResponse(output, 200, "OK", "application/octet-stream", safeName, bytes)
            }
            CompanionMode.BACKUP_UPLOAD -> Unit
        }
    }

    private fun handleBackupUpload(socket: Socket, input: InputStream, output: OutputStream, headers: Map<String, String>) {
        // Authenticate BEFORE streaming up to 16 MiB from the client.
        val submittedCode = headers["x-pairing-code"]?.trim().orEmpty()
        when (val authOutcome = checkPairingCode(submittedCode)) {
            is AuthOutcome.Locked -> {
                writeResponse(output, 429, "Too Many Requests", "text/plain; charset=utf-8", "Too many wrong pairing codes. Try again in 60 seconds.")
                return
            }
            is AuthOutcome.Exhausted -> {
                writeResponse(output, 403, "Forbidden", "text/plain; charset=utf-8", "Too many failed pairing attempts. Reopen transfer on TV.")
                return
            }
            is AuthOutcome.Wrong -> {
                writeResponse(output, 403, "Forbidden", "text/plain; charset=utf-8", "Wrong pairing code. ${authOutcome.remaining} attempts left.")
                return
            }
            AuthOutcome.Ok -> Unit
        }
        val contentLength = headers["content-length"]?.toIntOrNull()
        if (contentLength == null || contentLength < 0) {
            writeResponse(output, 411, "Length Required", "text/plain; charset=utf-8", "Content-Length required.")
            return
        }
        if (contentLength > MAX_BACKUP_UPLOAD_BYTES) {
            writeResponse(output, 413, "Payload Too Large", "text/plain; charset=utf-8", "Backup file exceeds 16 MB limit.")
            return
        }
        if (contentLength < MIN_BACKUP_BYTES) {
            writeResponse(output, 422, "Unprocessable Entity", "text/plain; charset=utf-8", "Not a valid .cindercast backup file.")
            return
        }
        runCatching { socket.soTimeout = BACKUP_SOCKET_TIMEOUT_MS }
        val bodyBytes = readExact(input, contentLength) ?: run {
            writeResponse(output, 400, "Bad Request", "text/plain; charset=utf-8", "Incomplete upload.")
            return
        }
        if (!isValidBackupMagic(bodyBytes)) {
            writeResponse(output, 422, "Unprocessable Entity", "text/plain; charset=utf-8", "Not a valid .cindercast backup file.")
            return
        }
        val decodedName = headers["x-backup-name"]?.let { raw ->
            runCatching { URLDecoder.decode(raw, "UTF-8") }.getOrDefault(raw)
        }.orEmpty()
        val safeName = sanitizeBackupFilename(decodedName)
        if (!submissionAccepted.compareAndSet(false, true)) {
            writeResponse(output, 409, "Conflict", "text/plain; charset=utf-8", "Backup transfer already completed.")
            return
        }
        val saved = runBlocking { onBackupUploaded(safeName, bodyBytes) }
        if (saved.isSuccess) {
            synchronized(authLock) { authState = PairingAuthState.Accepted }
            stopAccepting()
            writeResponse(output, 200, "OK", "text/plain; charset=utf-8", "Backup received on TV. Enter your passphrase on the TV to restore.")
        } else {
            submissionAccepted.set(false)
            writeResponse(output, 500, "Internal Server Error", "text/plain; charset=utf-8", "Could not save the backup file on this device.")
        }
    }

    private sealed interface AuthOutcome {
        data object Ok : AuthOutcome
        class Wrong(val remaining: Int) : AuthOutcome
        data object Locked : AuthOutcome
        data object Exhausted : AuthOutcome
    }

    private fun checkPairingCode(submitted: String): AuthOutcome = synchronized(authLock) {
        val now = nowMillis()
        val current = when (val s = authState) {
            is PairingAuthState.Exhausted -> return@synchronized AuthOutcome.Exhausted
            is PairingAuthState.Accepted -> return@synchronized AuthOutcome.Locked
            is PairingAuthState.Locked -> {
                if (now < s.untilMillis) return@synchronized AuthOutcome.Locked
                if (s.totalFailures >= MAX_TOTAL_FAILURES) {
                    authState = PairingAuthState.Exhausted
                    stopAccepting()
                    return@synchronized AuthOutcome.Exhausted
                }
                val rotated = generatePairingCode()
                pairingCode = rotated
                val curStatus = status
                if (curStatus is CompanionStatus.Running) {
                    status = curStatus.copy(pairingCode = rotated)
                }
                PairingAuthState.Active(rotated, attempts = 0, totalFailures = s.totalFailures).also { authState = it }
            }
            is PairingAuthState.Active -> s
        }
        val expectedBytes = current.code.toByteArray(Charsets.UTF_8)
        val actualBytes = submitted.toByteArray(Charsets.UTF_8)
        if (expectedBytes.size == actualBytes.size && MessageDigest.isEqual(expectedBytes, actualBytes)) {
            authState = current.copy(attempts = 0)
            return@synchronized AuthOutcome.Ok
        }
        val nextAttempts = current.attempts + 1
        val nextTotal = current.totalFailures + 1
        if (nextTotal >= MAX_TOTAL_FAILURES) {
            authState = PairingAuthState.Exhausted
            stopAccepting()
            AuthOutcome.Exhausted
        } else if (nextAttempts >= MAX_FAILED_ATTEMPTS) {
            authState = PairingAuthState.Locked(now + LOCKOUT_MILLIS, totalFailures = nextTotal)
            AuthOutcome.Locked
        } else {
            authState = current.copy(attempts = nextAttempts, totalFailures = nextTotal)
            AuthOutcome.Wrong(MAX_FAILED_ATTEMPTS - nextAttempts)
        }
    }

    private class HeaderRead(val text: String, val tooLarge: Boolean)

    private fun readHeaders(input: InputStream): HeaderRead? {
        val buf = ByteArrayOutputStream(512)
        var hasAnyLine = false
        var lineHasContent = false
        while (true) {
            val b = input.read()
            if (b < 0) return if (buf.size() == 0) null else HeaderRead(buf.toString(Charsets.UTF_8.name()), false)
            if (buf.size() >= MAX_HEADER_BYTES) return HeaderRead("", true)
            buf.write(b)
            when (b) {
                '\r'.code -> Unit
                '\n'.code -> {
                    if (!lineHasContent && hasAnyLine) {
                        return HeaderRead(buf.toString(Charsets.UTF_8.name()), false)
                    }
                    hasAnyLine = true
                    lineHasContent = false
                }
                else -> lineHasContent = true
            }
        }
    }

    private fun readExact(input: InputStream, length: Int): ByteArray? {
        val out = ByteArray(length)
        var offset = 0
        while (offset < length) {
            val n = input.read(out, offset, length - offset)
            if (n < 0) return null
            offset += n
        }
        return out
    }

    private fun parseBody(raw: String, contentType: String): Map<String, String> {
        if (contentType.contains("application/json")) {
            return try {
                val obj = Json.parseToJsonElement(raw) as? JsonObject ?: return emptyMap()
                obj.entries.mapNotNull { (k, v) ->
                    (v as? JsonPrimitive)?.contentOrNull?.let { k to it }
                }.toMap()
            } catch (_: Exception) {
                emptyMap()
            }
        }
        val map = LinkedHashMap<String, String>()
        if (raw.isEmpty()) return map
        for (pair in raw.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val k = if (idx >= 0) pair.substring(0, idx) else pair
            val v = if (idx >= 0) pair.substring(idx + 1) else ""
            runCatching {
                map[URLDecoder.decode(k, "UTF-8")] = URLDecoder.decode(v, "UTF-8")
            }
        }
        return map
    }

    private fun writeResponse(output: OutputStream, status: Int, reason: String, contentType: String, body: String) {
        val bodyBytes = body.toByteArray(Charsets.UTF_8)
        val headers = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.US_ASCII)
        output.write(headers)
        output.write(bodyBytes)
        output.flush()
    }

    private fun writeBinaryResponse(
        output: OutputStream,
        status: Int,
        reason: String,
        contentType: String,
        fileName: String,
        bodyBytes: ByteArray,
    ) {
        val headers = buildString {
            append("HTTP/1.1 ").append(status).append(' ').append(reason).append("\r\n")
            append("Content-Type: ").append(contentType).append("\r\n")
            append("Content-Disposition: attachment; filename=\"").append(fileName).append("\"\r\n")
            append("Content-Length: ").append(bodyBytes.size).append("\r\n")
            append("Cache-Control: no-store\r\n")
            append("X-Content-Type-Options: nosniff\r\n")
            append("X-Frame-Options: DENY\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.US_ASCII)
        output.write(headers)
        output.write(bodyBytes)
        output.flush()
    }

    private fun renderFormHtml(): String {
        if (mode == CompanionMode.BACKUP_UPLOAD) {
            return """
                <!doctype html>
                <html lang="en">
                <head>
                  <meta charset="utf-8" />
                  <meta name="viewport" content="width=device-width, initial-scale=1" />
                  <title>Cindercast · Send Backup to TV</title>
                  <style>
                    body { font-family: -apple-system, BlinkMacSystemFont, sans-serif; background: #0f1116; color: #f1f5f9; margin: 0; padding: 24px; }
                    .card { max-width: 460px; margin: 0 auto; background: #1a1f29; border-radius: 14px; padding: 24px; }
                    h1 { font-size: 20px; margin: 0 0 8px; }
                    p { color: #94a3b8; font-size: 14px; line-height: 1.5; margin: 0 0 18px; }
                    label { display: block; font-size: 14px; margin: 14px 0 6px; color: #cbd5e1; }
                    input { width: 100%; box-sizing: border-box; padding: 12px; border-radius: 8px; border: 1px solid #334155; background: #0f1116; color: #f8fafc; font-size: 16px; }
                    button { width: 100%; margin-top: 20px; padding: 14px; border: 0; border-radius: 8px; background: #f97316; color: #0f1116; font-weight: 700; font-size: 16px; cursor: pointer; }
                    button:disabled { opacity: 0.6; cursor: default; }
                    .status { margin-top: 16px; font-size: 15px; line-height: 1.5; }
                    .ok { color: #22c55e; }
                    .err { color: #ef4444; }
                  </style>
                </head>
                <body>
                  <div class="card">
                    <h1>Cindercast · Send Backup to TV</h1>
                    <p>Choose your encrypted <code>.cindercast</code> backup file and enter the 6-digit pairing code shown on your TV. Only the encrypted file is sent; your passphrase stays on the TV.</p>
                    <form id="uploadForm">
                      <label for="pairingCode">6-Digit Pairing Code</label>
                      <input id="pairingCode" name="pairingCode" type="text" inputmode="numeric" pattern="[0-9]{6}" maxlength="6" required placeholder="000000" autocomplete="off" />
                      <label for="backupFile">Backup file (.cindercast)</label>
                      <input id="backupFile" name="backupFile" type="file" accept=".cindercast,*/*" required />
                      <button id="submitBtn" type="submit">Send backup to TV</button>
                    </form>
                    <div id="status" class="status"></div>
                  </div>
                  <script>
                    document.getElementById('uploadForm').addEventListener('submit', async function (e) {
                      e.preventDefault();
                      var code = document.getElementById('pairingCode').value.trim();
                      var fileInput = document.getElementById('backupFile');
                      var status = document.getElementById('status');
                      var btn = document.getElementById('submitBtn');
                      var file = fileInput.files && fileInput.files[0];
                      if (!file) { status.className = 'status err'; status.textContent = 'Select a .cindercast file first.'; return; }
                      btn.disabled = true;
                      status.className = 'status';
                      status.textContent = 'Sending backup to TV…';
                      try {
                        var resp = await fetch('/submit', {
                          method: 'POST',
                          headers: {
                            'Content-Type': 'application/octet-stream',
                            'X-Pairing-Code': code,
                            'X-Backup-Name': encodeURIComponent(file.name)
                          },
                          body: file
                        });
                        var text = await resp.text();
                        status.className = resp.ok ? 'status ok' : 'status err';
                        status.textContent = text;
                        if (!resp.ok) btn.disabled = false;
                      } catch (err) {
                        status.className = 'status err';
                        status.textContent = 'Could not reach the TV. Check your Wi-Fi connection.';
                        btn.disabled = false;
                      }
                    });
                  </script>
                </body>
                </html>
            """.trimIndent()
        }
        val fieldsHtml = when (mode) {
            CompanionMode.PORTAL -> """
                <label for="portalUrl">Portal URL</label>
                <input id="portalUrl" name="portalUrl" type="url" required placeholder="http://portal.example.test/c/" autocomplete="off" autocapitalize="none" spellcheck="false" />
                <label for="mac">Registered MAC Address</label>
                <input id="mac" name="mac" type="text" required placeholder="00:1A:79:00:00:01" autocomplete="off" autocapitalize="characters" spellcheck="false" />
                <label for="serial">Serial number (optional)</label>
                <input id="serial" name="serial" type="text" placeholder="Only if required by your provider" autocomplete="off" autocapitalize="characters" spellcheck="false" />
                <label for="deviceId">Device ID (optional)</label>
                <input id="deviceId" name="deviceId" type="text" placeholder="Only if required by your provider" autocomplete="off" autocapitalize="characters" spellcheck="false" />
                <details>
                  <summary>Advanced identity (optional)</summary>
                  <label for="deviceId2">Device ID 2</label>
                  <input id="deviceId2" name="deviceId2" type="text" placeholder="Defaults to Device ID when blank" autocomplete="off" autocapitalize="characters" spellcheck="false" />
                  <label for="stbType">STB model</label>
                  <input id="stbType" name="stbType" type="text" placeholder="MAG250" autocomplete="off" autocapitalize="characters" spellcheck="false" />
                  <label for="signature">Signature</label>
                  <input id="signature" name="signature" type="text" placeholder="Only if required by your provider" autocomplete="off" autocapitalize="none" spellcheck="false" />
                </details>
            """.trimIndent()
            CompanionMode.TMDB -> """
                <label for="tmdbKey">TMDB API Key</label>
                <input id="tmdbKey" name="tmdbKey" type="password" required placeholder="Paste API key" autocomplete="off" autocapitalize="none" spellcheck="false" />
            """.trimIndent()
            CompanionMode.BACKUP_DOWNLOAD -> ""
            CompanionMode.BACKUP_UPLOAD -> ""
        }
        val heading = when (mode) {
            CompanionMode.PORTAL -> "Cindercast · Portal Setup"
            CompanionMode.TMDB -> "Cindercast · TMDB API Key"
            CompanionMode.BACKUP_DOWNLOAD -> "Cindercast · Download Backup"
            CompanionMode.BACKUP_UPLOAD -> "Cindercast · Send Backup to TV"
        }
        val subtitle = if (mode == CompanionMode.BACKUP_DOWNLOAD) {
            "Enter the 6-digit pairing code shown on your TV to download your encrypted .cindercast backup file to this device."
        } else {
            "Enter the 6-digit pairing code shown on your TV. Use this page only on a trusted home Wi-Fi network; submitted values are encrypted on your TV."
        }
        val buttonLabel = if (mode == CompanionMode.BACKUP_DOWNLOAD) "Download encrypted backup" else "Save to TV"
        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1" />
              <title>$heading</title>
              <style>
                body { font-family: -apple-system, BlinkMacSystemFont, sans-serif; background: #0f1116; color: #f1f5f9; margin: 0; padding: 24px; }
                .card { max-width: 460px; margin: 0 auto; background: #1a1f29; border-radius: 14px; padding: 24px; }
                h1 { font-size: 20px; margin: 0 0 8px; }
                p { color: #94a3b8; font-size: 14px; line-height: 1.5; margin: 0 0 18px; }
                label { display: block; font-size: 14px; margin: 14px 0 6px; color: #cbd5e1; }
                input { width: 100%; box-sizing: border-box; padding: 12px; border-radius: 8px; border: 1px solid #334155; background: #0f1116; color: #f8fafc; font-size: 16px; }
                button { width: 100%; margin-top: 20px; padding: 14px; border: 0; border-radius: 8px; background: #f97316; color: #0f1116; font-weight: 700; font-size: 16px; cursor: pointer; }
                details { margin-top: 16px; padding: 10px 12px; border-radius: 8px; border: 1px solid #334155; background: #0f1116; }
                summary { cursor: pointer; color: #cbd5e1; font-size: 14px; font-weight: 600; }
              </style>
            </head>
            <body>
              <div class="card">
                <h1>$heading</h1>
                <p>$subtitle</p>
                <form method="POST" action="/submit">
                  <label for="pairingCode">6-Digit Pairing Code</label>
                  <input id="pairingCode" name="pairingCode" type="text" inputmode="numeric" pattern="[0-9]{6}" maxlength="6" required placeholder="000000" autocomplete="off" />
                  $fieldsHtml
                  <button type="submit">$buttonLabel</button>
                </form>
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    private fun renderResultHtml(success: Boolean, message: String): String {
        val color = if (success) "#22c55e" else "#ef4444"
        val escaped = message.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        return """
            <!doctype html>
            <html lang="en">
            <head>
              <meta charset="utf-8" />
              <meta name="viewport" content="width=device-width, initial-scale=1" />
              <title>Cindercast Setup</title>
              <style>
                body { font-family: -apple-system, BlinkMacSystemFont, sans-serif; background: #0f1116; color: #f1f5f9; margin: 0; padding: 24px; }
                .card { max-width: 460px; margin: 0 auto; background: #1a1f29; border-radius: 14px; padding: 24px; }
                .msg { color: $color; font-size: 16px; line-height: 1.5; }
                a { display: inline-block; margin-top: 16px; color: #f97316; text-decoration: none; font-weight: 600; }
              </style>
            </head>
            <body>
              <div class="card">
                <p class="msg">$escaped</p>
                ${if (success) "" else "<a href=\"/\">Back to form</a>"}
              </div>
            </body>
            </html>
        """.trimIndent()
    }

    companion object {
        const val DEFAULT_PORT = 8080
        const val MAX_HEADER_BYTES = 8 * 1024
        const val MAX_BODY_BYTES = 16 * 1024
        const val MAX_BACKUP_UPLOAD_BYTES = 16 * 1024 * 1024
        const val MIN_BACKUP_BYTES = 25
        const val SOCKET_TIMEOUT_MS = 5_000
        const val BACKUP_SOCKET_TIMEOUT_MS = 30_000
        const val MAX_FAILED_ATTEMPTS = 5
        const val MAX_TOTAL_FAILURES = 15
        const val LOCKOUT_MILLIS = 60_000L
        private const val MAX_WORKERS = 4
        const val PORT_BUSY_MESSAGE = "Port 8080 is busy on this device; enter details using the remote."
        private val TMDB_KEY_REGEX = Regex("^[A-Za-z0-9._-]{16,512}$")
        private val BACKUP_MAGIC_V1 = "CCBK1".toByteArray(Charsets.US_ASCII)
        private val BACKUP_MAGIC_V2 = "CCBK2".toByteArray(Charsets.US_ASCII)

        internal fun isValidBackupMagic(bytes: ByteArray): Boolean {
            if (bytes.size < MIN_BACKUP_BYTES) return false
            val prefix = bytes.copyOfRange(0, 5)
            return prefix.contentEquals(BACKUP_MAGIC_V1) || prefix.contentEquals(BACKUP_MAGIC_V2)
        }

        internal fun sanitizeBackupFilename(raw: String): String {
            val base = File(raw.trim().replace('\\', '/')).name
            val cleaned = base.replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.')
                .ifEmpty { "cindercast-backup.cindercast" }
            return if (cleaned.endsWith(".cindercast", ignoreCase = true)) cleaned else "$cleaned.cindercast"
        }

        private val random = SecureRandom()

        fun generatePairingCode(): String = random.nextInt(1_000_000).toString().padStart(6, '0')

        /** Discovers the device's LAN IPv4 address via [NetworkInterface], or null if unavailable. */
        fun discoverLanIpv4(): String? {
            val interfaces = try {
                NetworkInterface.getNetworkInterfaces() ?: return null
            } catch (_: Exception) {
                return null
            }
            var fallback: String? = null
            for (iface in interfaces) {
                val usable = try { iface.isUp && !iface.isLoopback && !iface.isVirtual } catch (_: Exception) { false }
                if (!usable) continue
                for (addr in iface.inetAddresses) {
                    if (addr is Inet4Address && !addr.isLoopbackAddress && !addr.isLinkLocalAddress) {
                        val host = addr.hostAddress ?: continue
                        if (addr.isSiteLocalAddress) return host
                        if (fallback == null) fallback = host
                    }
                }
            }
            return fallback
        }
    }
}
