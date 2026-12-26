package io.github.ravindren_sm.cindercast.provider

import okhttp3.ConnectionPool
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit

/**
 * The only place in the project that sends HTTP requests to the provider.
 *
 * Guarantees, enforced here rather than by callers:
 * - Every request first takes a slot from [budget] (count cap and pacing).
 * - No retries: OkHttp's connection-failure retry is off, and a failure is returned
 *   to the caller as [ProbeOutcome.Failure], never retried.
 * - No redirects followed: a redirect is recorded (Location shape) but not visited,
 *   so a request cannot wander to another host.
 * - No cookie storage, no cache, and no connection reuse: every request opens a fresh connection.
 *   A server that closes an idle connection (the 120 s keep-alive is longer than many idle
 *   timeouts) would otherwise fail the next request at once, because retries are off.
 * - TLS: OkHttp defaults, which validate the certificate chain and hostname against
 *   the JDK trust store. There is no code path that relaxes this (hard rule 4).
 * - At most [maxBodyBytes] of a response body are read.
 *
 * Results hold raw data; callers print them only through [ProbeOutcome.describe].
 */
class HttpProbe internal constructor(
    private val budget: RequestGate,
    private val maxBodyBytes: Int,
    private val client: OkHttpClient,
) {
    /** Public entry point: always the locked-down default client (OkHttp stays internal). */
    constructor(budget: RequestGate, maxBodyBytes: Int = DEFAULT_MAX_BODY_BYTES) :
        this(budget, maxBodyBytes, defaultClient())

    /**
     * Hook for debug-only observers. [interceptors] are added as application interceptors
     * (they see each logical call once, and the final response). They cannot change the
     * client's TLS, redirect or retry settings, which are set in [defaultClient].
     * Release code passes nothing; the debug logger is the only caller that passes any.
     */
    constructor(budget: RequestGate, maxBodyBytes: Int, interceptors: List<Interceptor>) :
        this(budget, maxBodyBytes, defaultClient(interceptors))

    /** [bodyLimit] replaces the usual response size cap for this one call (for the rare answer that is known to be large). */
    fun send(request: ProbeRequest, bodyLimit: Int = maxBodyBytes): ProbeOutcome {
        budget.acquire()
        val built = try {
            val builder = Request.Builder().url(request.url).method(request.method, null)
            request.headers.forEach { (name, value) -> builder.header(name, value) }
            builder.build()
        } catch (_: IllegalArgumentException) {
            return ProbeOutcome.Failure(request, IOException("Invalid request URL or header"))
        }
        return try {
            client.newCall(built).execute().use { response ->
                val body = response.body?.byteStream()?.use { readUpTo(it, bodyLimit) } ?: ByteArray(0)
                val tls = response.handshake?.let { hs ->
                    val leaf = hs.peerCertificates.firstOrNull() as? X509Certificate
                    TlsInfo(
                        tlsVersion = hs.tlsVersion.javaName,
                        cipherSuite = hs.cipherSuite.javaName,
                        subject = leaf?.subjectX500Principal?.name,
                        issuer = leaf?.issuerX500Principal?.name,
                        notAfter = leaf?.notAfter?.toInstant()?.toString(),
                    )
                }
                ProbeOutcome.Response(
                    request = request,
                    status = response.code,
                    headers = response.headers.map { it.first to it.second },
                    bodyPrefix = body,
                    tls = tls,
                )
            }
        } catch (e: IOException) {
            ProbeOutcome.Failure(request, e)
        }
    }

    /**
     * Like [send] for an answer too long to hold in memory: [read] takes the body as it arrives. The response returned carries
     * only the first [maxBodyBytes] of it. The time limit is longer than usual, and a connection that breaks part-way is a
     * failure; whatever [read] had taken by then is the caller's to keep.
     */
    fun sendStreaming(request: ProbeRequest, read: (java.io.InputStream) -> Unit): ProbeOutcome {
        budget.acquire()
        val built = try {
            val builder = Request.Builder().url(request.url).method(request.method, null)
            request.headers.forEach { (name, value) -> builder.header(name, value) }
            builder.build()
        } catch (_: IllegalArgumentException) {
            return ProbeOutcome.Failure(request, IOException("Invalid request URL or header"))
        }
        return try {
            client.newBuilder().callTimeout(STREAMING_TIMEOUT_SECONDS, TimeUnit.SECONDS).build().newCall(built).execute().use { response ->
                val head = java.io.ByteArrayOutputStream()
                response.body?.byteStream()?.use { raw ->
                    read(object : java.io.FilterInputStream(raw) {
                        override fun read(): Int = ByteArray(1).let { one -> if (read(one, 0, 1) < 0) -1 else one[0].toInt() and 0xff }
                        override fun read(b: ByteArray, off: Int, len: Int): Int = super.read(b, off, len).also { n ->
                            if (n > 0 && head.size() < maxBodyBytes) head.write(b, off, minOf(n, maxBodyBytes - head.size()))
                        }
                    })
                }
                ProbeOutcome.Response(request, response.code, response.headers.map { it.first to it.second }, head.toByteArray(), tls = null)
            }
        } catch (e: IOException) {
            ProbeOutcome.Failure(request, e)
        }
    }

    /**
     * Sends [request] and follows at most [maxHops] redirects by hand. Each hop is a new
     * request through [send], so it takes its own budget slot and is returned in the list
     * (first outcome first). Used only for stream fetches, where CDNs redirect to an edge
     * server; API calls keep using [send], which never follows redirects.
     * Stops early at a non-redirect, a failure, a missing Location, or a non-http(s) target.
     */
    fun sendFollowingRedirects(
        request: ProbeRequest,
        maxHops: Int,
        allowHttpsDowngrade: Boolean = false,
    ): List<ProbeOutcome> {
        require(maxHops in 0..MAX_REDIRECT_HOPS) { "maxHops must be 0..$MAX_REDIRECT_HOPS" }
        val outcomes = mutableListOf(send(request))
        var hops = 0
        while (hops < maxHops) {
            val last = outcomes.last() as? ProbeOutcome.Response ?: break
            if (last.status !in 300..399) break
            val location = last.header("Location")?.trim()?.takeIf { it.isNotEmpty() } ?: break
            val prev = try { java.net.URI(last.request.url) } catch (_: Exception) { break }
            val next = try { prev.resolve(location) } catch (_: Exception) { break }
            val prevScheme = prev.scheme?.lowercase() ?: break
            val nextScheme = next.scheme?.lowercase() ?: break
            if (nextScheme !in setOf("http", "https")) break
            if (!allowHttpsDowngrade && prevScheme == "https" && nextScheme == "http") break
            val crossOrigin = !sameOrigin(prev, next)
            val nextHeaders = if (crossOrigin) {
                last.request.headers.filterKeys { it.lowercase() !in SENSITIVE_REDIRECT_HEADERS }
            } else {
                last.request.headers
            }
            hops++
            outcomes += send(
                last.request.copy(
                    url = next.toString(),
                    headers = nextHeaders,
                    purpose = "redirect hop $hops of ${last.request.purpose}",
                ),
            )
        }
        return outcomes
    }

    private fun sameOrigin(a: java.net.URI, b: java.net.URI): Boolean {
        val sa = a.scheme?.lowercase() ?: return false
        val sb = b.scheme?.lowercase() ?: return false
        val ha = a.host?.lowercase() ?: return false
        val hb = b.host?.lowercase() ?: return false
        val pa = if (a.port > 0) a.port else if (sa == "https") 443 else 80
        val pb = if (b.port > 0) b.port else if (sb == "https") 443 else 80
        return sa == sb && ha == hb && pa == pb
    }

    companion object {
        /** Reads at most [max] bytes. Hand-written: InputStream.readNBytes needs Android 13+. */
        internal fun readUpTo(input: java.io.InputStream, max: Int): ByteArray {
            val out = java.io.ByteArrayOutputStream(minOf(max, 8192))
            val buf = ByteArray(8192)
            while (out.size() < max) {
                val n = input.read(buf, 0, minOf(buf.size, max - out.size()))
                if (n < 0) break
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }

        const val DEFAULT_MAX_BODY_BYTES = 4096
        private const val STREAMING_TIMEOUT_SECONDS = 60L
        /** Upper bound for [sendFollowingRedirects]. */
        const val MAX_REDIRECT_HOPS = 2
        private val SENSITIVE_REDIRECT_HEADERS = setOf("authorization", "cookie", "referer", "proxy-authorization")

        internal fun defaultClient(interceptors: List<Interceptor> = emptyList()): OkHttpClient = OkHttpClient.Builder()
            .retryOnConnectionFailure(false)
            .connectionPool(ConnectionPool(0, 1, TimeUnit.SECONDS))   // keeps no idle connections: see the class comment
            .followRedirects(false)
            .followSslRedirects(false)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .apply { interceptors.forEach { addInterceptor(it) } }
            .build()
    }
}

data class TlsInfo(
    val tlsVersion: String,
    val cipherSuite: String,
    val subject: String?,
    val issuer: String?,
    val notAfter: String?,
)

/** Result of one request. [describe] is the only sanctioned way to print it. */
sealed class ProbeOutcome {
    abstract val request: ProbeRequest

    class Response(
        override val request: ProbeRequest,
        val status: Int,
        val headers: List<Pair<String, String>>,
        val bodyPrefix: ByteArray,
        val tls: TlsInfo?,
    ) : ProbeOutcome() {
        fun header(name: String): String? = headers.firstOrNull { it.first.equals(name, ignoreCase = true) }?.second
    }

    class Failure(override val request: ProbeRequest, val error: IOException) : ProbeOutcome()

    /**
     * Redacted, human-readable summary; [previewChars] caps the body preview, and
     * [includeBody] = false omits it entirely (portal API calls: summaries only).
     */
    fun describe(redactor: Redactor, previewChars: Int = BODY_PREVIEW_CHARS, includeBody: Boolean = true): String = redactor.redact(buildString {
        appendLine("request: ${request.method} ${request.url}")
        when (val o = this@ProbeOutcome) {
            is Response -> {
                appendLine("result: HTTP ${o.status}")
                SHOWN_HEADERS.forEach { h -> o.header(h)?.let { appendLine("  $h: $it") } }
                if (o.header("Set-Cookie") != null) appendLine("  Set-Cookie: present (value not shown)")
                o.tls?.let { t ->
                    appendLine("tls: ${t.tlsVersion}, ${t.cipherSuite}")
                    appendLine("  certificate subject: ${t.subject}")
                    appendLine("  certificate issuer: ${t.issuer}")
                    appendLine("  certificate valid until: ${t.notAfter}")
                } ?: appendLine("tls: none (plain HTTP)")
                val text = String(o.bodyPrefix, Charsets.UTF_8)
                    .replace(Regex("\\s+"), " ").trim().take(previewChars)
                appendLine("body: first ${o.bodyPrefix.size} bytes read")
                if (includeBody) appendLine("  preview: ${text.ifEmpty { "(empty)" }}")
            }
            is Failure -> {
                appendLine("result: FAILED, ${o.error::class.simpleName}")
                appendLine("  detail: ${redactor.redact(o.error)}")
            }
        }
    }).trimEnd()

    companion object {
        private val SHOWN_HEADERS = listOf("Server", "Content-Type", "Content-Length", "Location", "X-Powered-By", "WWW-Authenticate")
        private const val BODY_PREVIEW_CHARS = 300
    }
}
