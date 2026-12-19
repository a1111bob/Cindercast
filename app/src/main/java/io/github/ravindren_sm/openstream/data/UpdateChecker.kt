package io.github.ravindren_sm.openstream.data

import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    class UpToDate(val version: String) : UpdateStatus
    class Available(val version: String, val url: String) : UpdateStatus
    class Failed(val message: String) : UpdateStatus
}

/**
 * Checks GitHub Releases for a newer version of Cindercast. Notification-only (no APK download or install permission).
 * Automatic launch checks are cached for 24 hours; manual checks from Settings bypass the cache.
 */
class UpdateChecker(
    private val prefs: SharedPreferences,
    private val currentVersion: String,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    fun check(force: Boolean = false): UpdateStatus {
        val now = nowMillis()
        if (!force) {
            val lastAt = prefs.getLong(KEY_CHECKED_AT, 0L)
            val cachedTag = prefs.getString(KEY_LATEST_TAG, null)
            val cachedUrl = prefs.getString(KEY_LATEST_URL, null)
            if (lastAt > 0L && now - lastAt < CHECK_INTERVAL_MS && cachedTag != null) {
                return if (isNewer(cachedTag, currentVersion)) UpdateStatus.Available(cachedTag, cachedUrl ?: RELEASES_URL)
                else UpdateStatus.UpToDate(currentVersion)
            }
        }
        return try {
            val req = Request.Builder()
                .url(API_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Cindercast/$currentVersion")
                .build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return UpdateStatus.Failed("Could not check GitHub (HTTP ${resp.code}).")
                val body = resp.body?.string().orEmpty()
                val obj = json.parseToJsonElement(body) as? JsonObject ?: return UpdateStatus.Failed("Unexpected response from GitHub.")
                val tag = (obj["tag_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                val htmlUrl = (obj["html_url"] as? JsonPrimitive)?.contentOrNull?.trim() ?: RELEASES_URL
                if (tag.isEmpty()) return UpdateStatus.UpToDate(currentVersion)
                prefs.edit().putLong(KEY_CHECKED_AT, now).putString(KEY_LATEST_TAG, tag).putString(KEY_LATEST_URL, htmlUrl).apply()
                if (isNewer(tag, currentVersion)) UpdateStatus.Available(tag, htmlUrl) else UpdateStatus.UpToDate(currentVersion)
            }
        } catch (_: Exception) {
            UpdateStatus.Failed("Could not reach GitHub.")
        }
    }

    companion object {
        const val REPO_URL = "https://github.com/ravindren-sm/Cindercast"
        const val RELEASES_URL = "$REPO_URL/releases"
        private const val API_URL = "https://api.github.com/repos/ravindren-sm/Cindercast/releases/latest"
        private const val CHECK_INTERVAL_MS = 24L * 3600 * 1000
        private const val KEY_CHECKED_AT = "update_checked_at"
        private const val KEY_LATEST_TAG = "update_latest_tag"
        private const val KEY_LATEST_URL = "update_latest_url"

        private val json = Json { ignoreUnknownKeys = true }
        private val client = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(8, TimeUnit.SECONDS)
            .build()

        fun isNewer(remoteTag: String, localVersion: String): Boolean {
            fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V")
                .substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val r = parts(remoteTag)
            val l = parts(localVersion)
            val len = maxOf(r.size, l.size)
            for (i in 0 until len) {
                val rv = r.getOrElse(i) { 0 }
                val lv = l.getOrElse(i) { 0 }
                if (rv != lv) return rv > lv
            }
            return false
        }
    }
}
