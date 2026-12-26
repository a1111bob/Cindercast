package io.github.ravindren_sm.cindercast.data.imdb

import io.github.ravindren_sm.cindercast.profiles.db.TitleTagDao
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

/**
 * IMDb's free ratings file (title.ratings.tsv.gz), which IMDb publishes for personal, non-commercial use and allows to be kept as a local copy.
 * Terms (read 2026-11-22 at help.imdb.com and data.imdb.com): personal and non-commercial use only; do not republish or turn the data into a database
 * of movie information for others; no scraping of the site; the credit line below must be shown; IMDb may withdraw permission at any time.
 * Each device downloads its own copy straight from IMDb, keeps only the rating and vote count of titles it already knows, and shares nothing.
 */
/** A title's average rating and the number of votes behind it (null when the line has none). */
data class ImdbScore(val rating: Double, val votes: Int?)

object ImdbRatings {
    const val CREDIT = "Information courtesy of IMDb (https://www.imdb.com). Used with permission."
    const val URL = "https://datasets.imdbws.com/title.ratings.tsv.gz"

    /** Reads "tconst, averageRating, numVotes" lines (a header line is skipped) and keeps those of the [wanted] ids. */
    fun parse(lines: Sequence<String>, wanted: Set<String>): Map<String, ImdbScore> {
        val out = HashMap<String, ImdbScore>()
        for (line in lines) {
            val tab1 = line.indexOf('\t')
            if (tab1 < 3) continue
            val id = line.substring(0, tab1)
            if (id !in wanted) continue
            val tab2 = line.indexOf('\t', tab1 + 1).let { if (it < 0) line.length else it }
            val rating = line.substring(tab1 + 1, tab2).toDoubleOrNull() ?: continue          // the header's "averageRating" is not a number
            if (rating > 0) out[id] = ImdbScore(rating, if (tab2 < line.length) line.substring(tab2 + 1).trim().toIntOrNull() else null)
        }
        return out
    }
}

sealed interface ImdbResult {
    class Done(val rated: Int) : ImdbResult
    class Failed(val message: String) : ImdbResult
}

/** Policy for keeping local IMDb ratings fresh without hammering datasets.imdbws.com. */
object ImdbRefreshPolicy {
    const val REFRESH_MILLIS = 7L * 24 * 3600 * 1000
    const val MIN_RETRY_GAP_MILLIS = 6L * 3600 * 1000
    const val NEW_IDS_THRESHOLD = 25

    fun shouldAutoRefresh(withImdbId: Int, imdbScored: Int, lastRefreshedAtMs: Long, nowMs: Long): Boolean {
        if (withImdbId <= 0) return false
        if (lastRefreshedAtMs <= 0L) return true
        val elapsed = nowMs - lastRefreshedAtMs
        return elapsed >= REFRESH_MILLIS ||
            (elapsed >= MIN_RETRY_GAP_MILLIS && (withImdbId - imdbScored) >= NEW_IDS_THRESHOLD)
    }
}

/** Downloads the file and stores the ratings of known titles. Blocking: call off the main thread. */
class ImdbRatingsLoader(
    private val dao: TitleTagDao,
    http: OkHttpClient = defaultClient(),
    private val url: String = ImdbRatings.URL,
    private val requireHttps: Boolean = url.startsWith("https://", ignoreCase = true),
) {
    private val client: OkHttpClient = if (requireHttps) {
        http.newBuilder()
            .followSslRedirects(false)
            .addNetworkInterceptor { chain ->
                if (!chain.request().url.isHttps) throw IOException("Non-HTTPS request blocked.")
                chain.proceed(chain.request())
            }
            .build()
    } else {
        http
    }

    fun load(): ImdbResult = try {
        val wanted = kotlinx.coroutines.runBlocking { dao.imdbIds() }.toHashSet()
        if (wanted.isEmpty()) ImdbResult.Failed("No titles have an IMDb id yet. Let the online tags finish first.")
        else client.newCall(Request.Builder().url(url).build()).execute().use { r ->
            if (!r.isSuccessful) return@use ImdbResult.Failed("IMDb answered HTTP ${r.code}")
            val stream = r.body?.byteStream() ?: return@use ImdbResult.Failed("Empty answer")
            val boundedRaw = BoundedInputStream(stream, MAX_COMPRESSED_BYTES)
            val ratings = GZIPInputStream(boundedRaw).use { gz ->
                val boundedPlain = BoundedInputStream(gz, MAX_DECOMPRESSED_BYTES)
                BufferedReader(InputStreamReader(boundedPlain, Charsets.UTF_8)).use { reader ->
                    ImdbRatings.parse(reader.lineSequence(), wanted)
                }
            }
            kotlinx.coroutines.runBlocking { dao.setImdbScores(ratings) }
            ImdbResult.Done(ratings.size)
        }
    } catch (e: IOException) {
        ImdbResult.Failed("Network error (${e.javaClass.simpleName})")
    }

    private class BoundedInputStream(
        private val delegate: java.io.InputStream,
        private val maxBytes: Long,
    ) : java.io.InputStream() {
        private var readSoFar = 0L
        override fun read(): Int {
            val b = delegate.read()
            if (b >= 0 && ++readSoFar > maxBytes) throw IOException("Stream exceeds size limit")
            return b
        }
        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val n = delegate.read(b, off, len)
            if (n > 0) {
                readSoFar += n
                if (readSoFar > maxBytes) throw IOException("Stream exceeds size limit")
            }
            return n
        }
        override fun close() = delegate.close()
    }

    companion object {
        private const val MAX_COMPRESSED_BYTES = 32L * 1024 * 1024
        private const val MAX_DECOMPRESSED_BYTES = 256L * 1024 * 1024

        private fun defaultClient(): OkHttpClient = OkHttpClient.Builder()
            .followSslRedirects(false)
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .build()
    }
}
