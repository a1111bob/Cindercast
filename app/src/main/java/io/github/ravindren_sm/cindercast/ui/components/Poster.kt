package io.github.ravindren_sm.cindercast.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Poster images, sized for a 32-bit stick with little memory: decoded as RGB_565 (2 bytes a pixel),
 * downsampled to about the size they are shown at, kept in a byte-bounded LRU cache, and fetched at most
 * [MAX_CONCURRENT] at a time so a fast scroll does not flood the host. A failed fetch is not cached, so
 * the placeholder stays and a later visit tries again. Poster addresses are never logged.
 */
object PosterLoader {
    private const val MAX_CONCURRENT = 4
    internal const val CACHE_BYTES = 10 * 1024 * 1024
    private const val MAX_DOWNLOAD_BYTES = 4 * 1024 * 1024

    private val client = OkHttpClient.Builder()
        .dispatcher(Dispatcher().apply { maxRequests = MAX_CONCURRENT; maxRequestsPerHost = MAX_CONCURRENT })
        .connectionPool(ConnectionPool(2, 30, TimeUnit.SECONDS))
        .connectTimeout(8, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS).callTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(false)
        .build()
    private val gate = Semaphore(MAX_CONCURRENT)
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<ImageBitmap?>>()
    private val cache = object : LruCache<String, ImageBitmap>(CACHE_BYTES) {
        override fun sizeOf(key: String, value: ImageBitmap) =
            value.asAndroidBitmap().allocationByteCount.coerceAtLeast(value.width * value.height * 2)
    }
    private val moodCache = LruCache<String, Color>(128)

    fun cached(url: String): ImageBitmap? = cache.get(url)

    /** Cached calm mood color sampled from [url]'s poster bitmap, or null if not yet loaded. */
    fun moodColor(url: String?): Color? = if (url.isNullOrBlank()) null else moodCache.get(url)

    /** Drops every cached poster (Settings: clear cache). Posters are fetched again when next shown. */
    fun clearCache() {
        cache.evictAll()
        moodCache.evictAll()
    }

    /** Trims the in-memory cache down to at most [maxBytes]. */
    fun trimMemory(maxBytes: Int) = cache.trimToSize(maxBytes.coerceAtLeast(0))

    /** Bytes held by the cache now (actual bitmap allocation bytes, at least RGB_565 size). */
    fun cacheBytes(): Int = cache.size()

    /** Fetches and decodes [url] at about [targetWidthPx] wide; null on any failure. Deduplicates concurrent loads for the same URL. */
    suspend fun load(url: String, targetWidthPx: Int): ImageBitmap? {
        cache.get(url)?.let { return it }
        val fresh = CompletableDeferred<ImageBitmap?>()
        val existing = inFlight.putIfAbsent(url, fresh)
        if (existing != null) return existing.await()
        return try {
            val result = withContext(Dispatchers.IO) {
                gate.withPermit {
                    cache.get(url)?.let { return@withPermit it }
                    val bytes = try {
                        client.newCall(Request.Builder().url(url).build()).execute().use { r ->
                            if (!r.isSuccessful) return@withPermit null
                            r.body?.byteStream()?.use { readCapped(it, MAX_DOWNLOAD_BYTES) }
                        }
                    } catch (_: Exception) { null } ?: return@withPermit null
                    decode(bytes, targetWidthPx)?.let { bmp ->
                        extractMoodColor(bmp)?.let { moodCache.put(url, it) }
                        bmp.asImageBitmap().also { cache.put(url, it) }
                    }
                }
            }
            fresh.complete(result)
            result
        } catch (t: Throwable) {
            fresh.complete(null)
            throw t
        } finally {
            inFlight.remove(url, fresh)
        }
    }

    private const val MAX_DECODED_PIXELS = 2048L * 2048L

    internal fun decode(bytes: ByteArray, targetWidthPx: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        val w = bounds.outWidth
        val h = bounds.outHeight
        if (w <= 0 || h <= 0) return null
        val target = targetWidthPx.coerceAtLeast(1)
        val maxSide = maxOf(target * 2, 1024)
        var sample = 1
        while ((w / (sample * 2) >= target) ||
            ((w.toLong() / sample) * (h.toLong() / sample) > MAX_DECODED_PIXELS) ||
            (h / sample > maxSide * 2)
        ) {
            if (sample >= 64) return null
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample; inPreferredConfig = Bitmap.Config.RGB_565 }
        return BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
    }

    /** Samples a 4x4 grid to pick the warmest/most saturated mid-tone for the subtle Home backdrop wash. */
    internal fun extractMoodColor(bitmap: Bitmap): Color? {
        val w = bitmap.width
        val h = bitmap.height
        if (w <= 0 || h <= 0) return null
        val hsv = FloatArray(3)
        var bestColor: Int? = null
        var bestScore = 0f
        for (ix in 1..4) {
            for (iy in 1..4) {
                val px = ((ix * w) / 5).coerceIn(0, w - 1)
                val py = ((iy * h) / 5).coerceIn(0, h - 1)
                val c = bitmap.getPixel(px, py)
                android.graphics.Color.colorToHSV(c, hsv)
                val sat = hsv[1]
                val value = hsv[2]
                // Skip near-black and near-white samples.
                if (value < 0.18f || value > 0.96f || sat < 0.18f) continue
                val score = sat * (1f - kotlin.math.abs(value - 0.58f))
                if (score > bestScore) {
                    bestScore = score
                    bestColor = c
                }
            }
        }
        val picked = bestColor ?: return null
        return Color(picked)
    }

    /** Reads at most [max] bytes; null if the body is larger (not a poster). */
    private fun readCapped(input: java.io.InputStream, max: Int): ByteArray? {
        val out = java.io.ByteArrayOutputStream()
        val buf = ByteArray(8192)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            out.write(buf, 0, n)
            if (out.size() > max) return null
        }
        return out.toByteArray()
    }
}

private val PosterFadeSpec = tween<Float>(durationMillis = 120)

/** A poster that fills its parent, with an instant handoff when cached and a draw-phase fade-in when newly fetched. */
@Composable
fun Poster(url: String?, modifier: Modifier = Modifier, targetWidthPx: Int = 400) {
    val wasCached = remember(url) { url != null && PosterLoader.cached(url) != null }
    var image by remember(url) { mutableStateOf(url?.let { PosterLoader.cached(it) }) }
    LaunchedEffect(url) { if (image == null && url != null) image = PosterLoader.load(url, targetWidthPx) }
    val alphaState = if (!wasCached) {
        animateFloatAsState(targetValue = if (image != null) 1f else 0f, animationSpec = PosterFadeSpec, label = "posterAlpha")
    } else null
    Box(modifier.background(Tokens.SurfaceEmpty)) {
        image?.let {
            Image(
                it,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().then(
                    if (alphaState != null) Modifier.graphicsLayer { alpha = alphaState.value } else Modifier,
                ),
            )
        }
    }
}
