package io.github.ravindren_sm.cindercast.data

import android.content.SharedPreferences
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class UpdateInfo(
    val version: String,
    val releaseUrl: String,
    val apkUrl: String? = null,
    val apkName: String? = null,
    val apkSizeBytes: Long? = null,
    val apkSha256: String? = null,
    val sha256Url: String? = null,
)

sealed interface UpdateStatus {
    data object Idle : UpdateStatus
    data object Checking : UpdateStatus
    class UpToDate(val version: String) : UpdateStatus
    class Available(
        val version: String,
        val url: String,
        val apkUrl: String? = null,
        val apkName: String? = null,
        val apkSizeBytes: Long? = null,
        val apkSha256: String? = null,
        val sha256Url: String? = null,
    ) : UpdateStatus {
        fun toUpdateInfo(): UpdateInfo = UpdateInfo(
            version = version,
            releaseUrl = url,
            apkUrl = apkUrl,
            apkName = apkName,
            apkSizeBytes = apkSizeBytes,
            apkSha256 = apkSha256,
            sha256Url = sha256Url,
        )
    }
    class Failed(val message: String) : UpdateStatus
}

sealed interface DownloadResult {
    data class Ready(val file: File, val sha256: String) : DownloadResult
    data class Failed(val message: String) : DownloadResult
}

sealed interface PreviousReleasesResult {
    data class Ready(val releases: List<UpdateInfo>) : PreviousReleasesResult
    data class Failed(val message: String) : PreviousReleasesResult
}

/**
 * Checks GitHub Releases for a newer version of Cindercast and downloads verified APK assets.
 * Automatic launch checks are cached for 24 hours; manual checks from Settings bypass the cache.
 */
class UpdateChecker(
    private val prefs: SharedPreferences,
    private val currentVersion: String,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val apiUrl: String = API_URL,
    private val httpClient: OkHttpClient = client,
    private val requireHttps: Boolean = true,
    private val releasesApiUrl: String = RELEASES_API_URL,
) {
    private val effectiveClient: OkHttpClient = if (requireHttps) {
        httpClient.newBuilder()
            .followSslRedirects(false)
            .addNetworkInterceptor { chain ->
                val url = chain.request().url
                if (!url.isHttps || url.host.lowercase() !in ALLOWED_HOSTS) {
                    throw IOException("Disallowed update host or non-HTTPS request.")
                }
                chain.proceed(chain.request())
            }
            .build()
    } else {
        httpClient
    }

    /** Records the running version so upgrades automatically preserve the previous version as last known good. */
    fun recordCurrentVersion() {
        val prev = prefs.getString(KEY_LAST_SEEN_VERSION, null)?.trim()
        val editor = prefs.edit()
        if (!prev.isNullOrEmpty() && prev != currentVersion && isNewer(currentVersion, prev)) {
            editor.putString(KEY_LAST_GOOD_VERSION, prev)
        }
        editor.putString(KEY_LAST_SEEN_VERSION, currentVersion).apply()
    }

    /** Explicitly saves [version] as last known good right before installing an update. */
    fun recordPreUpdateVersion(version: String = currentVersion) {
        val clean = version.trim()
        if (clean.isNotEmpty()) {
            prefs.edit().putString(KEY_LAST_GOOD_VERSION, clean).apply()
        }
    }

    /** Returns the recorded last-known-good version when it is strictly older than [currentVersion]. */
    fun lastKnownGoodVersion(): String? =
        prefs.getString(KEY_LAST_GOOD_VERSION, null)?.trim()?.takeIf {
            it.isNotEmpty() && isNewer(currentVersion, it)
        }

    /** Fetches published, non-prerelease GitHub Releases older than [currentVersion] that include an APK asset. */
    fun listPreviousReleases(limit: Int = 6): PreviousReleasesResult {
        if (sanitizeAllowedUrl(releasesApiUrl) == null) {
            return PreviousReleasesResult.Failed("Invalid releases server URL.")
        }
        return try {
            val req = Request.Builder()
                .url(releasesApiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Cindercast/$currentVersion")
                .build()
            effectiveClient.newCall(req).execute().use { resp ->
                if (requireHttps && !allHopsAreHttps(resp)) {
                    return PreviousReleasesResult.Failed("Releases server did not use HTTPS.")
                }
                if (resp.code == 404) {
                    return PreviousReleasesResult.Failed("No releases were found on GitHub.")
                }
                if (!resp.isSuccessful) {
                    return PreviousReleasesResult.Failed("Could not load releases (HTTP ${resp.code}).")
                }
                val body = resp.body?.byteStream()?.use { readCappedString(it, MAX_JSON_BYTES) }.orEmpty()
                val array = json.parseToJsonElement(body) as? JsonArray
                    ?: return PreviousReleasesResult.Failed("Unexpected response from GitHub.")
                val releases = array.mapNotNull { elem ->
                    val obj = elem as? JsonObject ?: return@mapNotNull null
                    val draft = (obj["draft"] as? JsonPrimitive)?.booleanOrNull ?: false
                    val prerelease = (obj["prerelease"] as? JsonPrimitive)?.booleanOrNull ?: false
                    if (draft || prerelease) return@mapNotNull null
                    val tag = (obj["tag_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                    if (tag.isEmpty() || !isNewer(currentVersion, tag)) return@mapNotNull null
                    val parsedAssets = parseAssets(obj["assets"] as? JsonArray)
                    if (parsedAssets.apkUrl == null) return@mapNotNull null
                    val htmlUrl = sanitizeAllowedUrl((obj["html_url"] as? JsonPrimitive)?.contentOrNull) ?: RELEASES_URL
                    UpdateInfo(
                        version = tag,
                        releaseUrl = htmlUrl,
                        apkUrl = parsedAssets.apkUrl,
                        apkName = parsedAssets.apkName,
                        apkSizeBytes = parsedAssets.apkSizeBytes,
                        apkSha256 = parsedAssets.apkSha256,
                        sha256Url = parsedAssets.sha256Url,
                    )
                }.sortedWith { a, b -> compareVersions(b.version, a.version) }.take(limit.coerceAtLeast(1))
                PreviousReleasesResult.Ready(releases)
            }
        } catch (_: Exception) {
            PreviousReleasesResult.Failed("Could not reach GitHub.")
        }
    }

    fun check(force: Boolean = false): UpdateStatus {
        val now = nowMillis()
        if (!force) {
            val lastAt = prefs.getLong(KEY_CHECKED_AT, 0L)
            val cachedTag = prefs.getString(KEY_LATEST_TAG, null)
            val cachedUrl = prefs.getString(KEY_LATEST_URL, null)
            if (lastAt > 0L && now - lastAt < CHECK_INTERVAL_MS && cachedTag != null) {
                return if (isNewer(cachedTag, currentVersion)) {
                    UpdateStatus.Available(
                        version = cachedTag,
                        url = sanitizeAllowedUrl(cachedUrl) ?: RELEASES_URL,
                        apkUrl = sanitizeAllowedUrl(prefs.getString(KEY_APK_URL, null)),
                        apkName = prefs.getString(KEY_APK_NAME, null),
                        apkSizeBytes = prefs.getLong(KEY_APK_SIZE, -1L).takeIf { it > 0L },
                        apkSha256 = normalizeSha256(prefs.getString(KEY_APK_SHA256, null)),
                        sha256Url = sanitizeAllowedUrl(prefs.getString(KEY_SHA256_URL, null)),
                    )
                } else {
                    UpdateStatus.UpToDate(currentVersion)
                }
            }
        }
        if (sanitizeAllowedUrl(apiUrl) == null) {
            return UpdateStatus.Failed("Invalid update server URL.")
        }
        return try {
            val req = Request.Builder()
                .url(apiUrl)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "Cindercast/$currentVersion")
                .build()
            effectiveClient.newCall(req).execute().use { resp ->
                if (requireHttps && !allHopsAreHttps(resp)) {
                    return UpdateStatus.Failed("Update server did not use HTTPS.")
                }
                // GitHub answers 404 when a repository has no published release.
                if (resp.code == 404) return UpdateStatus.Failed("No release has been published on GitHub yet.")
                if (!resp.isSuccessful) return UpdateStatus.Failed("Could not check GitHub (HTTP ${resp.code}).")
                val body = resp.body?.byteStream()?.use { readCappedString(it, MAX_JSON_BYTES) }.orEmpty()
                val obj = json.parseToJsonElement(body) as? JsonObject
                    ?: return UpdateStatus.Failed("Unexpected response from GitHub.")
                val tag = (obj["tag_name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
                if (tag.isEmpty()) return UpdateStatus.UpToDate(currentVersion)
                val htmlUrl = sanitizeAllowedUrl((obj["html_url"] as? JsonPrimitive)?.contentOrNull) ?: RELEASES_URL
                val parsedAssets = parseAssets(obj["assets"] as? JsonArray)

                prefs.edit()
                    .putLong(KEY_CHECKED_AT, now)
                    .putString(KEY_LATEST_TAG, tag)
                    .putString(KEY_LATEST_URL, htmlUrl)
                    .putString(KEY_APK_URL, parsedAssets.apkUrl)
                    .putString(KEY_APK_NAME, parsedAssets.apkName)
                    .putLong(KEY_APK_SIZE, parsedAssets.apkSizeBytes ?: -1L)
                    .putString(KEY_APK_SHA256, parsedAssets.apkSha256)
                    .putString(KEY_SHA256_URL, parsedAssets.sha256Url)
                    .apply()

                if (isNewer(tag, currentVersion)) {
                    UpdateStatus.Available(
                        version = tag,
                        url = htmlUrl,
                        apkUrl = parsedAssets.apkUrl,
                        apkName = parsedAssets.apkName,
                        apkSizeBytes = parsedAssets.apkSizeBytes,
                        apkSha256 = parsedAssets.apkSha256,
                        sha256Url = parsedAssets.sha256Url,
                    )
                } else {
                    UpdateStatus.UpToDate(currentVersion)
                }
            }
        } catch (_: Exception) {
            UpdateStatus.Failed("Could not reach GitHub.")
        }
    }

    fun downloadApk(
        update: UpdateInfo,
        destDir: File,
        onProgress: (Long, Long) -> Unit = { _, _ -> },
    ): DownloadResult {
        val downloadUrl = sanitizeAllowedUrl(update.apkUrl)
            ?: return DownloadResult.Failed("Release APK download URL is missing or not HTTPS.")

        val expectedShaFromMeta = update.apkSha256?.let { raw ->
            normalizeSha256(raw) ?: return DownloadResult.Failed("Invalid release checksum metadata.")
        }
        val sidecarUrl = if (expectedShaFromMeta == null && update.sha256Url != null) {
            sanitizeAllowedUrl(update.sha256Url)
                ?: return DownloadResult.Failed("Checksum sidecar URL is not HTTPS.")
        } else {
            null
        }

        if (!destDir.exists() && !destDir.mkdirs()) {
            return DownloadResult.Failed("Could not create update folder.")
        }
        cleanStaleApks(destDir)

        val safeVersion = sanitizeVersionForFile(update.version)
        val targetFile = File(destDir, "cindercast-$safeVersion.apk")
        val partFile = File(destDir, "cindercast-$safeVersion.apk.part")

        return try {
            val req = Request.Builder()
                .url(downloadUrl)
                .header("User-Agent", "Cindercast/$currentVersion")
                .build()
            val actualSha = effectiveClient.newCall(req).execute().use { resp ->
                if (requireHttps && !allHopsAreHttps(resp)) {
                    return DownloadResult.Failed("Update download must use HTTPS.")
                }
                if (!resp.isSuccessful) {
                    return DownloadResult.Failed("Could not download update (HTTP ${resp.code}).")
                }
                val body = resp.body ?: return DownloadResult.Failed("Update download was empty.")
                val totalBytes = body.contentLength().takeIf { it > 0L } ?: update.apkSizeBytes ?: -1L
                val digest = MessageDigest.getInstance("SHA-256")
                var bytesReadTotal = 0L
                val buffer = ByteArray(16 * 1024)

                body.byteStream().use { input ->
                    FileOutputStream(partFile).use { output ->
                        while (true) {
                            val read = input.read(buffer)
                            if (read < 0) break
                            if (read == 0) continue
                            bytesReadTotal += read
                            if (bytesReadTotal > MAX_APK_BYTES) {
                                partFile.delete()
                                return DownloadResult.Failed("Update package exceeds 100 MB limit.")
                            }
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            onProgress(bytesReadTotal, totalBytes)
                        }
                        output.fd.sync()
                    }
                }
                if (bytesReadTotal <= 0L) {
                    partFile.delete()
                    return DownloadResult.Failed("Downloaded file is empty.")
                }
                digest.digest().toHexLower()
            }

            if (!hasZipMagicHeader(partFile)) {
                partFile.delete()
                return DownloadResult.Failed("Downloaded file is not a valid APK package.")
            }

            val expectedSha = expectedShaFromMeta ?: sidecarUrl?.let { url ->
                fetchSidecarSha256(url) ?: run {
                    partFile.delete()
                    return DownloadResult.Failed("Could not verify update checksum.")
                }
            }

            if (expectedSha == null) {
                partFile.delete()
                return DownloadResult.Failed("Release checksum is missing; refusing unverified APK.")
            }
            if (!actualSha.equals(expectedSha, ignoreCase = true)) {
                partFile.delete()
                return DownloadResult.Failed("Update verification failed (SHA-256 mismatch).")
            }

            if (targetFile.exists()) targetFile.delete()
            if (!partFile.renameTo(targetFile)) {
                partFile.copyTo(targetFile, overwrite = true)
                partFile.delete()
            }
            DownloadResult.Ready(targetFile, actualSha)
        } catch (_: Exception) {
            partFile.delete()
            DownloadResult.Failed("Could not download update.")
        }
    }

    private fun fetchSidecarSha256(url: String): String? {
        return try {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", "Cindercast/$currentVersion")
                .build()
            effectiveClient.newCall(req).execute().use { resp ->
                if (requireHttps && !allHopsAreHttps(resp)) return null
                if (!resp.isSuccessful) return null
                parseSha256Sidecar(resp.body?.byteStream()?.use { readCappedString(it, MAX_SIDECAR_BYTES) }.orEmpty())
            }
        } catch (_: Exception) {
            null
        }
    }

    private fun parseAssets(assets: JsonArray?): ParsedAssets {
        if (assets == null) return ParsedAssets()
        val objects = assets.mapNotNull { it as? JsonObject }
        val apkAsset = objects.firstOrNull { obj ->
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            name.endsWith(".apk", ignoreCase = true)
        }
        val apkName = (apkAsset?.get("name") as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
        val apkUrl = sanitizeAllowedUrl((apkAsset?.get("browser_download_url") as? JsonPrimitive)?.contentOrNull)
        val apkSize = (apkAsset?.get("size") as? JsonPrimitive)?.longOrNull?.takeIf { it > 0L }
        val apkSha256 = normalizeSha256((apkAsset?.get("digest") as? JsonPrimitive)?.contentOrNull)

        val sidecarAsset = objects.firstOrNull { obj ->
            val name = (obj["name"] as? JsonPrimitive)?.contentOrNull?.trim().orEmpty()
            (apkName != null && name.equals("$apkName.sha256", ignoreCase = true)) ||
                name.endsWith(".sha256", ignoreCase = true)
        }
        val sha256Url = sanitizeAllowedUrl((sidecarAsset?.get("browser_download_url") as? JsonPrimitive)?.contentOrNull)

        return ParsedAssets(
            apkUrl = apkUrl,
            apkName = apkName,
            apkSizeBytes = apkSize,
            apkSha256 = apkSha256,
            sha256Url = sha256Url,
        )
    }

    private fun allHopsAreHttps(resp: Response): Boolean {
        var cur: Response? = resp
        while (cur != null) {
            if (!cur.request.url.isHttps) return false
            if (cur.request.url.host.lowercase() !in ALLOWED_HOSTS) return false
            val location = cur.header("Location")
            if (location != null && cur.isRedirect) {
                val resolved = cur.request.url.resolve(location)
                if (resolved == null || !resolved.isHttps || resolved.host.lowercase() !in ALLOWED_HOSTS) return false
            }
            cur = cur.priorResponse
        }
        return true
    }

    private fun sanitizeAllowedUrl(raw: String?): String? {
        val trimmed = raw?.trim().orEmpty()
        if (trimmed.isEmpty()) return null
        val parsed = trimmed.toHttpUrlOrNull() ?: return null
        return if (requireHttps) {
            if (parsed.isHttps && parsed.host.lowercase() in ALLOWED_HOSTS) parsed.toString() else null
        } else {
            parsed.toString()
        }
    }

    private data class ParsedAssets(
        val apkUrl: String? = null,
        val apkName: String? = null,
        val apkSizeBytes: Long? = null,
        val apkSha256: String? = null,
        val sha256Url: String? = null,
    )

    companion object {
        const val REPO_URL = "https://github.com/ravindren-sm/Cindercast"
        const val RELEASES_URL = "$REPO_URL/releases"
        private const val API_URL = "https://api.github.com/repos/ravindren-sm/Cindercast/releases/latest"
        private const val RELEASES_API_URL = "https://api.github.com/repos/ravindren-sm/Cindercast/releases?per_page=10"
        private const val CHECK_INTERVAL_MS = 24L * 3600 * 1000
        private const val KEY_CHECKED_AT = "update_checked_at"
        private const val KEY_LATEST_TAG = "update_latest_tag"
        private const val KEY_LATEST_URL = "update_latest_url"
        private const val KEY_APK_URL = "update_apk_url"
        private const val KEY_APK_NAME = "update_apk_name"
        private const val KEY_APK_SIZE = "update_apk_size"
        private const val KEY_APK_SHA256 = "update_apk_sha256"
        private const val KEY_SHA256_URL = "update_sha256_url"
        private const val KEY_LAST_SEEN_VERSION = "update_last_seen_version"
        private const val KEY_LAST_GOOD_VERSION = "update_last_good_version"

        private val ZIP_MAGIC = byteArrayOf(0x50, 0x4B, 0x03, 0x04)
        private val HEX_64 = Regex("^[0-9a-fA-F]{64}$")

        private val ALLOWED_HOSTS = setOf(
            "api.github.com",
            "github.com",
            "objects.githubusercontent.com",
            "release-assets.githubusercontent.com",
            "codeload.github.com",
        )
        private const val MAX_APK_BYTES = 100L * 1024 * 1024
        private const val MAX_JSON_BYTES = 1024 * 1024
        private const val MAX_SIDECAR_BYTES = 4 * 1024

        private val json = Json { ignoreUnknownKeys = true }
        private val client = OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .callTimeout(120, TimeUnit.SECONDS)
            .build()

        internal fun readCappedString(input: java.io.InputStream, maxBytes: Int): String {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(8 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) throw IOException("Response exceeds size limit.")
                out.write(buf, 0, n)
            }
            return out.toString(Charsets.UTF_8.name())
        }

        fun compareVersions(a: String, b: String): Int {
            fun parts(v: String) = v.trim().removePrefix("v").removePrefix("V")
                .substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
            val pa = parts(a)
            val pb = parts(b)
            val len = maxOf(pa.size, pb.size)
            for (i in 0 until len) {
                val av = pa.getOrElse(i) { 0 }
                val bv = pb.getOrElse(i) { 0 }
                if (av != bv) return av.compareTo(bv)
            }
            return 0
        }

        fun isNewer(remoteTag: String, localVersion: String): Boolean =
            compareVersions(remoteTag, localVersion) > 0

        internal fun normalizeSha256(raw: String?): String? {
            val cleaned = raw?.trim().orEmpty()
                .removePrefix("sha256:")
                .removePrefix("SHA256:")
                .trim()
            return if (HEX_64.matches(cleaned)) cleaned.lowercase() else null
        }

        internal fun parseSha256Sidecar(content: String): String? {
            val firstToken = content.trim().split(Regex("\\s+")).firstOrNull() ?: return null
            return normalizeSha256(firstToken)
        }

        private fun sanitizeVersionForFile(version: String): String {
            val cleaned = version.trim()
                .removePrefix("v")
                .removePrefix("V")
                .replace(Regex("[^A-Za-z0-9._-]"), "_")
                .trim('.')
            return cleaned.ifEmpty { "latest" }
        }

        private fun cleanStaleApks(destDir: File) {
            destDir.listFiles()?.forEach { child ->
                if (child.isFile && (child.name.endsWith(".apk", ignoreCase = true) || child.name.endsWith(".apk.part", ignoreCase = true))) {
                    child.delete()
                }
            }
        }

        private fun hasZipMagicHeader(file: File): Boolean {
            if (!file.isFile || file.length() < ZIP_MAGIC.size) return false
            val header = ByteArray(ZIP_MAGIC.size)
            file.inputStream().use { input ->
                var offset = 0
                while (offset < header.size) {
                    val n = input.read(header, offset, header.size - offset)
                    if (n <= 0) return false
                    offset += n
                }
            }
            return header.contentEquals(ZIP_MAGIC)
        }

        private fun ByteArray.toHexLower(): String = joinToString("") { "%02x".format(it) }
    }
}
