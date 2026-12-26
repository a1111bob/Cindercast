package io.github.ravindren_sm.cindercast.data

import android.content.SharedPreferences
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files
import java.security.MessageDigest

class UpdateCheckerTest {
    private lateinit var server: MockWebServer
    private lateinit var tempDir: File

    @Before
    fun setUp() {
        server = MockWebServer().apply { start() }
        tempDir = Files.createTempDirectory("update-checker-test").toFile()
    }

    @After
    fun tearDown() {
        server.shutdown()
        tempDir.deleteRecursively()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun fakeApkBytes(payloadSize: Int = 2048): ByteArray {
        val bytes = ByteArray(payloadSize)
        bytes[0] = 0x50
        bytes[1] = 0x4B
        bytes[2] = 0x03
        bytes[3] = 0x04
        for (i in 4 until payloadSize) {
            bytes[i] = (i and 0xFF).toByte()
        }
        return bytes
    }

    @Test
    fun `parses latest GitHub release APK metadata and digest`() {
        val digest = "A".repeat(64)
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "tag_name": "v0.2.0",
                  "html_url": "https://github.com/ravindren-sm/Cindercast/releases/tag/v0.2.0",
                  "assets": [
                    {
                      "name": "Cindercast-v0.2.0.apk",
                      "browser_download_url": "https://objects.example.test/Cindercast-v0.2.0.apk",
                      "size": 123456,
                      "digest": "sha256:$digest"
                    },
                    {
                      "name": "Cindercast-v0.2.0.apk.sha256",
                      "browser_download_url": "https://objects.example.test/Cindercast-v0.2.0.apk.sha256"
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )

        var clock = 1_000_000L
        val checker = UpdateChecker(
            prefs = InMemoryPrefs(),
            currentVersion = "0.1.3",
            nowMillis = { clock },
            apiUrl = server.url("/repos/ravindren-sm/Cindercast/releases/latest").toString(),
            requireHttps = false,
        )

        val status = checker.check(force = false)
        assertTrue(status is UpdateStatus.Available)
        val available = status as UpdateStatus.Available
        assertEquals("v0.2.0", available.version)
        assertEquals("https://github.com/ravindren-sm/Cindercast/releases/tag/v0.2.0", available.url)
        assertEquals("https://objects.example.test/Cindercast-v0.2.0.apk", available.apkUrl)
        assertEquals("Cindercast-v0.2.0.apk", available.apkName)
        assertEquals(123456L, available.apkSizeBytes)
        assertEquals(digest.lowercase(), available.apkSha256)
        assertEquals("https://objects.example.test/Cindercast-v0.2.0.apk.sha256", available.sha256Url)

        // Within 24h, non-forced check returns cached metadata without a second HTTP call.
        clock += 60_000L
        val cached = checker.check(force = false) as UpdateStatus.Available
        assertEquals(available.apkUrl, cached.apkUrl)
        assertEquals(available.apkSha256, cached.apkSha256)
        assertEquals(1, server.requestCount)
    }

    @Test
    fun `returns UpToDate when remote release is not newer`() {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """{"tag_name":"v0.1.3","html_url":"https://github.com/ravindren-sm/Cindercast/releases/tag/v0.1.3","assets":[]}""",
            ),
        )

        val checker = UpdateChecker(
            prefs = InMemoryPrefs(),
            currentVersion = "0.1.3",
            apiUrl = server.url("/releases/latest").toString(),
            requireHttps = false,
        )

        val status = checker.check(force = true)
        assertTrue(status is UpdateStatus.UpToDate)
        assertEquals("0.1.3", (status as UpdateStatus.UpToDate).version)
    }

    @Test
    fun `enforces HTTPS on API URL, parsed asset URLs, and APK download`() {
        val strictCheckerOnHttpApi = UpdateChecker(
            prefs = InMemoryPrefs(),
            currentVersion = "0.1.3",
            apiUrl = server.url("/releases/latest").toString(),
            requireHttps = true,
        )
        assertTrue(strictCheckerOnHttpApi.check(force = true) is UpdateStatus.Failed)
        assertEquals(0, server.requestCount)

        // Even if parsed JSON had http:// assets, requireHttps=true strips them.
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                {
                  "tag_name": "v0.2.0",
                  "html_url": "http://insecure.example.test/release",
                  "assets": [
                    {
                      "name": "Cindercast-v0.2.0.apk",
                      "browser_download_url": "http://insecure.example.test/app.apk",
                      "size": 999
                    },
                    {
                      "name": "Cindercast-v0.2.0.apk.sha256",
                      "browser_download_url": "http://insecure.example.test/app.apk.sha256"
                    }
                  ]
                }
                """.trimIndent(),
            ),
        )
        val permissiveCheck = UpdateChecker(
            prefs = InMemoryPrefs(),
            currentVersion = "0.1.3",
            apiUrl = server.url("/releases/latest").toString(),
            requireHttps = false,
        )
        val avail = permissiveCheck.check(force = true) as UpdateStatus.Available
        assertEquals("http://insecure.example.test/app.apk", avail.apkUrl)

        val strictDownload = strictCheckerOnHttpApi.downloadApk(
            UpdateInfo(version = "v0.2.0", releaseUrl = UpdateChecker.RELEASES_URL, apkUrl = "http://insecure.example.test/app.apk"),
            tempDir,
        )
        assertTrue(strictDownload is DownloadResult.Failed)
        assertNull((strictDownload as? DownloadResult.Ready)?.file)

        // When requireHttps = true on an HTTPS API response, any http:// html_url/assets are rejected/stripped.
        val interceptClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """
                        {
                          "tag_name": "v0.2.0",
                          "html_url": "http://insecure.example.test/release",
                          "assets": [
                            {
                              "name": "Cindercast-v0.2.0.apk",
                              "browser_download_url": "http://insecure.example.test/app.apk",
                              "size": 999
                            },
                            {
                              "name": "Cindercast-v0.2.0.apk.sha256",
                              "browser_download_url": "http://insecure.example.test/app.apk.sha256"
                            }
                          ]
                        }
                        """.trimIndent().toResponseBody("application/json".toMediaType()),
                    )
                    .build()
            }
            .build()
        val strictHttpsChecker = UpdateChecker(
            prefs = InMemoryPrefs(),
            currentVersion = "0.1.3",
            apiUrl = "https://api.github.com/repos/ravindren-sm/Cindercast/releases/latest",
            httpClient = interceptClient,
            requireHttps = true,
        )
        val strictAvail = strictHttpsChecker.check(force = true) as UpdateStatus.Available
        assertEquals(UpdateChecker.RELEASES_URL, strictAvail.url)
        assertNull(strictAvail.apkUrl)
        assertNull(strictAvail.sha256Url)
    }

    @Test
    fun `rejects https to http to https downgrade-and-bounce redirect chain when requireHttps is true`() {
        val apkBytes = fakeApkBytes(512)
        val sha = sha256Hex(apkBytes)
        val initialReq = Request.Builder().url("https://objects.example.test/Cindercast-v0.2.0.apk").build()
        val httpHopReq = Request.Builder().url("http://insecure-hop.example.test/Cindercast-v0.2.0.apk").build()
        val finalReq = Request.Builder().url("https://cdn.example.test/Cindercast-v0.2.0.apk").build()

        val redirectClient = OkHttpClient.Builder()
            .addInterceptor {
                val hop1 = Response.Builder()
                    .request(initialReq)
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", httpHopReq.url.toString())
                    .build()
                val hop2 = Response.Builder()
                    .request(httpHopReq)
                    .protocol(Protocol.HTTP_1_1)
                    .code(302)
                    .message("Found")
                    .header("Location", finalReq.url.toString())
                    .priorResponse(hop1)
                    .build()
                Response.Builder()
                    .request(finalReq)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .priorResponse(hop2)
                    .body(apkBytes.toResponseBody("application/vnd.android.package-archive".toMediaType()))
                    .build()
            }
            .build()

        val checker = UpdateChecker(
            prefs = InMemoryPrefs(),
            currentVersion = "0.1.3",
            httpClient = redirectClient,
            requireHttps = true,
        )
        val result = checker.downloadApk(
            UpdateInfo(
                version = "v0.2.0",
                releaseUrl = UpdateChecker.RELEASES_URL,
                apkUrl = initialReq.url.toString(),
                apkSha256 = sha,
            ),
            tempDir,
        )
        assertTrue(result is DownloadResult.Failed)
        assertTrue(tempDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `downloadApk streams APK, cleans stale files, reports progress, and verifies SHA-256`() {
        val apkBytes = fakeApkBytes(32_768)
        val expectedSha = sha256Hex(apkBytes)
        val staleApk = File(tempDir, "cindercast-0.1.2.apk").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val stalePart = File(tempDir, "cindercast-0.1.2.apk.part").apply { writeBytes(byteArrayOf(4, 5, 6)) }

        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(apkBytes))
                .addHeader("Content-Length", apkBytes.size.toString()),
        )

        val checker = UpdateChecker(
            prefs = InMemoryPrefs(),
            currentVersion = "0.1.3",
            requireHttps = false,
        )
        val progressCalls = mutableListOf<Pair<Long, Long>>()
        val result = checker.downloadApk(
            update = UpdateInfo(
                version = "v0.2.0",
                releaseUrl = UpdateChecker.RELEASES_URL,
                apkUrl = server.url("/Cindercast-v0.2.0.apk").toString(),
                apkName = "Cindercast-v0.2.0.apk",
                apkSizeBytes = apkBytes.size.toLong(),
                apkSha256 = expectedSha,
            ),
            destDir = tempDir,
            onProgress = { read, total -> progressCalls += read to total },
        )

        assertTrue(result is DownloadResult.Ready)
        val ready = result as DownloadResult.Ready
        assertEquals("cindercast-0.2.0.apk", ready.file.name)
        assertEquals(expectedSha, ready.sha256)
        assertTrue(ready.file.readBytes().contentEquals(apkBytes))
        assertFalse(staleApk.exists())
        assertFalse(stalePart.exists())
        assertTrue(progressCalls.isNotEmpty())
        assertEquals(apkBytes.size.toLong(), progressCalls.last().first)
        assertEquals(apkBytes.size.toLong(), progressCalls.last().second)
    }

    @Test
    fun `downloadApk verifies SHA-256 against fetched sidecar asset`() {
        val apkBytes = fakeApkBytes(4096)
        val expectedSha = sha256Hex(apkBytes)
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse {
                return when (request.path) {
                    "/app.apk" -> MockResponse().setResponseCode(200).setBody(Buffer().write(apkBytes))
                    "/app.apk.sha256" -> MockResponse().setResponseCode(200).setBody("$expectedSha  Cindercast-v0.2.0.apk\n")
                    else -> MockResponse().setResponseCode(404)
                }
            }
        }

        val checker = UpdateChecker(prefs = InMemoryPrefs(), currentVersion = "0.1.3", requireHttps = false)
        val result = checker.downloadApk(
            update = UpdateInfo(
                version = "v0.2.0",
                releaseUrl = UpdateChecker.RELEASES_URL,
                apkUrl = server.url("/app.apk").toString(),
                sha256Url = server.url("/app.apk.sha256").toString(),
            ),
            destDir = tempDir,
        )

        assertTrue(result is DownloadResult.Ready)
        assertEquals(expectedSha, (result as DownloadResult.Ready).sha256)
    }

    @Test
    fun `downloadApk rejects SHA-256 mismatch and deletes file`() {
        val apkBytes = fakeApkBytes(2048)
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(apkBytes)))

        val checker = UpdateChecker(prefs = InMemoryPrefs(), currentVersion = "0.1.3", requireHttps = false)
        val result = checker.downloadApk(
            update = UpdateInfo(
                version = "v0.2.0",
                releaseUrl = UpdateChecker.RELEASES_URL,
                apkUrl = server.url("/app.apk").toString(),
                apkSha256 = "f".repeat(64),
            ),
            destDir = tempDir,
        )

        assertTrue(result is DownloadResult.Failed)
        assertTrue(tempDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `downloadApk rejects non-ZIP payload and deletes file`() {
        server.enqueue(MockResponse().setResponseCode(200).setBody("<html>not an apk</html>"))

        val checker = UpdateChecker(prefs = InMemoryPrefs(), currentVersion = "0.1.3", requireHttps = false)
        val result = checker.downloadApk(
            update = UpdateInfo(
                version = "v0.2.0",
                releaseUrl = UpdateChecker.RELEASES_URL,
                apkUrl = server.url("/app.apk").toString(),
            ),
            destDir = tempDir,
        )

        assertTrue(result is DownloadResult.Failed)
        assertTrue(tempDir.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun `downloadApk fails closed when SHA-256 is missing and blocks non-GitHub hosts`() {
        val apkBytes = fakeApkBytes(2048)
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(apkBytes)))

        val checker = UpdateChecker(prefs = InMemoryPrefs(), currentVersion = "0.3.1", requireHttps = false)
        val missingSha = checker.downloadApk(
            update = UpdateInfo(
                version = "v0.3.2",
                releaseUrl = UpdateChecker.RELEASES_URL,
                apkUrl = server.url("/app.apk").toString(),
                apkSha256 = null,
                sha256Url = null,
            ),
            destDir = tempDir,
        )
        assertTrue(missingSha is DownloadResult.Failed)
        assertTrue(tempDir.listFiles().orEmpty().isEmpty())

        val httpsChecker = UpdateChecker(prefs = InMemoryPrefs(), currentVersion = "0.3.1", requireHttps = true)
        val badHost = httpsChecker.downloadApk(
            update = UpdateInfo(
                version = "v0.3.2",
                releaseUrl = UpdateChecker.RELEASES_URL,
                apkUrl = "https://evil.example.test/Cindercast-v0.3.2.apk",
                apkSha256 = sha256Hex(apkBytes),
            ),
            destDir = tempDir,
        )
        assertTrue(badHost is DownloadResult.Failed)
    }

    @Test
    fun `recordCurrentVersion saves previous version on upgrade only`() {
        val prefs = InMemoryPrefs()
        val v29 = UpdateChecker(prefs = prefs, currentVersion = "0.2.9", requireHttps = false)
        v29.recordCurrentVersion()
        assertNull(v29.lastKnownGoodVersion())

        val v30 = UpdateChecker(prefs = prefs, currentVersion = "0.3.0", requireHttps = false)
        v30.recordCurrentVersion()
        assertEquals("0.2.9", v30.lastKnownGoodVersion())

        // Re-launching the same version keeps the previous last-known-good version intact.
        v30.recordCurrentVersion()
        assertEquals("0.2.9", v30.lastKnownGoodVersion())

        // A rollback (downgrade) does not overwrite lastKnownGood with a newer broken version.
        val backTo29 = UpdateChecker(prefs = prefs, currentVersion = "0.2.9", requireHttps = false)
        backTo29.recordCurrentVersion()
        assertNull(backTo29.lastKnownGoodVersion())
    }

    @Test
    fun `listPreviousReleases returns older published releases sorted newest first and blocks HTTP when required`() {
        server.enqueue(
            MockResponse().setResponseCode(200).setBody(
                """
                [
                  {
                    "tag_name": "v0.3.1",
                    "draft": false,
                    "prerelease": false,
                    "html_url": "https://github.com/ravindren-sm/Cindercast/releases/tag/v0.3.1",
                    "assets": [{"name": "Cindercast-v0.3.1.apk", "browser_download_url": "https://objects.example.test/v0.3.1.apk"}]
                  },
                  {
                    "tag_name": "v0.2.8",
                    "draft": false,
                    "prerelease": false,
                    "html_url": "https://github.com/ravindren-sm/Cindercast/releases/tag/v0.2.8",
                    "assets": [{"name": "Cindercast-v0.2.8.apk", "browser_download_url": "https://objects.example.test/v0.2.8.apk"}]
                  },
                  {
                    "tag_name": "v0.2.9",
                    "draft": false,
                    "prerelease": false,
                    "html_url": "https://github.com/ravindren-sm/Cindercast/releases/tag/v0.2.9",
                    "assets": [{"name": "Cindercast-v0.2.9.apk", "browser_download_url": "https://objects.example.test/v0.2.9.apk"}]
                  },
                  {
                    "tag_name": "v0.2.7-rc1",
                    "draft": false,
                    "prerelease": true,
                    "html_url": "https://github.com/ravindren-sm/Cindercast/releases/tag/v0.2.7-rc1",
                    "assets": [{"name": "Cindercast-v0.2.7.apk", "browser_download_url": "https://objects.example.test/v0.2.7.apk"}]
                  },
                  {
                    "tag_name": "v0.2.6",
                    "draft": true,
                    "prerelease": false,
                    "html_url": "https://github.com/ravindren-sm/Cindercast/releases/tag/v0.2.6",
                    "assets": [{"name": "Cindercast-v0.2.6.apk", "browser_download_url": "https://objects.example.test/v0.2.6.apk"}]
                  },
                  {
                    "tag_name": "v0.2.5",
                    "draft": false,
                    "prerelease": false,
                    "html_url": "https://github.com/ravindren-sm/Cindercast/releases/tag/v0.2.5",
                    "assets": []
                  }
                ]
                """.trimIndent(),
            ),
        )

        val checker = UpdateChecker(
            prefs = InMemoryPrefs(),
            currentVersion = "0.3.0",
            releasesApiUrl = server.url("/repos/ravindren-sm/Cindercast/releases?per_page=10").toString(),
            requireHttps = false,
        )
        val res = checker.listPreviousReleases()
        assertTrue(res is PreviousReleasesResult.Ready)
        val versions = (res as PreviousReleasesResult.Ready).releases.map { it.version }
        assertEquals(listOf("v0.2.9", "v0.2.8"), versions)

        val httpsOnly = UpdateChecker(
            prefs = InMemoryPrefs(),
            currentVersion = "0.3.0",
            releasesApiUrl = server.url("/repos/ravindren-sm/Cindercast/releases?per_page=10").toString(),
            requireHttps = true,
        )
        assertTrue(httpsOnly.listPreviousReleases() is PreviousReleasesResult.Failed)
    }

    private class InMemoryPrefs : SharedPreferences {
        private val values = HashMap<String, Any?>()

        override fun getAll(): MutableMap<String, *> = values
        override fun getString(key: String?, defValue: String?): String? = (values[key] as? String) ?: defValue
        override fun getStringSet(key: String?, defValues: MutableSet<String>?): MutableSet<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = (values[key] as? Int) ?: defValue
        override fun getLong(key: String?, defValue: Long): Long = (values[key] as? Long) ?: defValue
        override fun getFloat(key: String?, defValue: Float): Float = (values[key] as? Float) ?: defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = (values[key] as? Boolean) ?: defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener?) = Unit

        override fun edit(): SharedPreferences.Editor = object : SharedPreferences.Editor {
            private val pending = HashMap<String, Any?>()
            private var cleared = false

            override fun putString(key: String?, value: String?) = apply { if (key != null) pending[key] = value }
            override fun putStringSet(key: String?, values: MutableSet<String>?) = this
            override fun putInt(key: String?, value: Int) = apply { if (key != null) pending[key] = value }
            override fun putLong(key: String?, value: Long) = apply { if (key != null) pending[key] = value }
            override fun putFloat(key: String?, value: Float) = apply { if (key != null) pending[key] = value }
            override fun putBoolean(key: String?, value: Boolean) = apply { if (key != null) pending[key] = value }
            override fun remove(key: String?) = apply { if (key != null) pending[key] = null }
            override fun clear() = apply { cleared = true; pending.clear() }
            override fun commit(): Boolean { apply(); return true }
            override fun apply() {
                if (cleared) values.clear()
                for ((k, v) in pending) {
                    if (v == null) values.remove(k) else values[k] = v
                }
            }
        }
    }
}
