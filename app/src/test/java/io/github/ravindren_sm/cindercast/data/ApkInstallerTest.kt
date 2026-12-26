package io.github.ravindren_sm.cindercast.data

import android.app.Application
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30])
class ApkInstallerTest {
    private lateinit var app: Application
    private lateinit var updatesDir: File
    private lateinit var apkFile: File

    @Before
    fun setUp() {
        clearFileProviderCache()
        app = RuntimeEnvironment.getApplication()
        updatesDir = File(app.cacheDir, "updates").apply { mkdirs() }
        apkFile = File(updatesDir, "cindercast-0.2.0.apk").apply {
            writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x00, 0x00))
        }
    }

    @After
    fun tearDown() {
        updatesDir.deleteRecursively()
        clearFileProviderCache()
    }

    private fun clearFileProviderCache() {
        // Robolectric creates a fresh cacheDir per test method while FileProvider caches sCache statically.
        val field = FileProvider::class.java.getDeclaredField("sCache")
        field.isAccessible = true
        @Suppress("UNCHECKED_CAST")
        (field.get(null) as? MutableMap<*, *>)?.clear()
    }

    @Test
    fun `packageInstallIntent creates FileProvider URI with ACTION_VIEW and grant read permission`() {
        val intent = ApkInstaller.packageInstallIntent(app, apkFile)

        assertEquals(Intent.ACTION_VIEW, intent.action)
        assertEquals("application/vnd.android.package-archive", intent.type)
        val uri = intent.data
        assertNotNull(uri)
        assertEquals("content", uri?.scheme)
        assertEquals("${app.packageName}.fileprovider", uri?.authority)
        assertTrue(uri?.path.orEmpty().contains("cindercast-0.2.0.apk"))
        assertTrue((intent.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test
    fun `unknownSourcesIntent targets app package URI`() {
        val intent = ApkInstaller.unknownSourcesIntent(app)

        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, intent.action)
        assertEquals(Uri.parse("package:${app.packageName}"), intent.data)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test
    fun `launchInstall redirects to unknown sources settings when package installs are disallowed`() {
        Shadows.shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        assertFalse(ApkInstaller.canInstallPackages(app))

        val result = ApkInstaller.launchInstall(app, apkFile, verifier = { _, _, _ -> null })

        assertEquals(InstallLaunchResult.RequestedUnknownSources, result)
        val started = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, started.action)
        assertEquals(Uri.parse("package:${app.packageName}"), started.data)
    }

    @Test
    fun `launchInstall starts package installer when package installs are allowed`() {
        Shadows.shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        assertTrue(ApkInstaller.canInstallPackages(app))

        val result = ApkInstaller.launchInstall(app, apkFile, verifier = { _, _, _ -> null })

        assertEquals(InstallLaunchResult.LaunchedInstaller, result)
        val started = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_VIEW, started.action)
        assertEquals("application/vnd.android.package-archive", started.type)
        assertEquals("${app.packageName}.fileprovider", started.data?.authority)
        assertTrue((started.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION) != 0)
    }

    @Test
    fun `launchInstall handles ActivityNotFoundException gracefully`() {
        val throwingContext: Context = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent?) {
                throw ActivityNotFoundException("No installer available")
            }
        }

        Shadows.shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        val installerMissing = ApkInstaller.launchInstall(throwingContext, apkFile, verifier = { _, _, _ -> null })
        assertEquals(
            InstallLaunchResult.Failed("This device cannot open the package installer."),
            installerMissing,
        )

        Shadows.shadowOf(app.packageManager).setCanRequestPackageInstalls(false)
        val settingsMissing = ApkInstaller.launchInstall(throwingContext, apkFile)
        assertEquals(
            InstallLaunchResult.Failed("Open device Settings and allow installing apps from this source."),
            settingsMissing,
        )
    }

    @Test
    fun `uninstallIntent targets app package with ACTION_DELETE`() {
        val intent = ApkInstaller.uninstallIntent(app)
        assertEquals(Intent.ACTION_DELETE, intent.action)
        assertEquals(Uri.parse("package:${app.packageName}"), intent.data)
        assertTrue((intent.flags and Intent.FLAG_ACTIVITY_NEW_TASK) != 0)
    }

    @Test
    fun `launchUninstall starts uninstall confirmation and handles missing handler`() {
        val result = ApkInstaller.launchUninstall(app)
        assertEquals(InstallLaunchResult.LaunchedInstaller, result)
        val started = Shadows.shadowOf(app).nextStartedActivity
        assertNotNull(started)
        assertEquals(Intent.ACTION_DELETE, started.action)
        assertEquals(Uri.parse("package:${app.packageName}"), started.data)

        val throwingContext: Context = object : ContextWrapper(app) {
            override fun startActivity(intent: Intent?) {
                throw ActivityNotFoundException("No uninstaller")
            }
        }
        val missing = ApkInstaller.launchUninstall(throwingContext)
        assertEquals(
            InstallLaunchResult.Failed("Open Fire TV Settings > Applications to uninstall Cindercast."),
            missing,
        )
    }

    @Test
    fun `launchInstall rejects APK when signature or package verifier fails`() {
        Shadows.shadowOf(app.packageManager).setCanRequestPackageInstalls(true)
        val res = ApkInstaller.launchInstall(
            app,
            apkFile,
            verifier = { _, _, _ -> "Update signing certificate does not match the installed app." },
        )
        assertEquals(
            InstallLaunchResult.Failed("Update signing certificate does not match the installed app."),
            res,
        )
    }
}
