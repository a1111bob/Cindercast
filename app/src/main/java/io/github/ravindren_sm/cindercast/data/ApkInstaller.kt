package io.github.ravindren_sm.cindercast.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest

sealed interface InstallLaunchResult {
    data object LaunchedInstaller : InstallLaunchResult
    data object RequestedUnknownSources : InstallLaunchResult
    data class Failed(val message: String) : InstallLaunchResult
}

/**
 * Prepares and launches Android's package installer for a downloaded update APK,
 * or routes to the per-app Unknown Sources permission screen when required on API 26+.
 * Pre-verifies package name, signing certificate digest, and version code before launching.
 */
object ApkInstaller {
    private const val APK_MIME_TYPE = "application/vnd.android.package-archive"

    fun canInstallPackages(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            context.packageManager.canRequestPackageInstalls()
        } else {
            true
        }
    }

    fun unknownSourcesIntent(context: Context): Intent {
        return Intent(
            Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun packageInstallIntent(context: Context, apkFile: File): Intent {
        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            apkFile,
        )
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME_TYPE)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun uninstallIntent(context: Context): Intent {
        return Intent(
            Intent.ACTION_DELETE,
            Uri.parse("package:${context.packageName}"),
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    fun launchUninstall(context: Context): InstallLaunchResult {
        return try {
            context.startActivity(uninstallIntent(context))
            InstallLaunchResult.LaunchedInstaller
        } catch (_: ActivityNotFoundException) {
            InstallLaunchResult.Failed("Open Fire TV Settings > Applications to uninstall Cindercast.")
        }
    }

    /**
     * Verifies that [apkFile] matches this app's package name, signing certificate digest, and
     * (when [requireUpgrade] is true) is not a downgrade. Returns null when valid, else an error message.
     */
    @Suppress("DEPRECATION")
    fun verifyApkForInstall(
        context: Context,
        apkFile: File,
        requireUpgrade: Boolean = true,
    ): String? {
        val pm = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            PackageManager.GET_SIGNING_CERTIFICATES
        } else {
            PackageManager.GET_SIGNATURES
        }
        val archive = pm.getPackageArchiveInfo(apkFile.absolutePath, flags)
            ?: return "Downloaded file is not a valid Android package."
        if (archive.packageName != context.packageName) {
            return "Update package ID does not match Cindercast."
        }
        val installed = runCatching { pm.getPackageInfo(context.packageName, flags) }.getOrNull()
            ?: return "Could not inspect the installed app signature."
        val archiveDigests = signerDigests(archive)
        val installedDigests = signerDigests(installed)
        if (archiveDigests.isEmpty() || installedDigests.isEmpty() || archiveDigests != installedDigests) {
            return "Update signing certificate does not match the installed app."
        }
        if (requireUpgrade) {
            val archiveCode = versionCodeOf(archive)
            val installedCode = versionCodeOf(installed)
            if (archiveCode < installedCode) {
                return "Update version is older than the installed version. Use Revert to previous version instead."
            }
        }
        return null
    }

    @Suppress("DEPRECATION")
    private fun signerDigests(info: PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            info.signingInfo?.let { si ->
                if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
            }
        } else {
            info.signatures
        } ?: return emptySet()
        val md = MessageDigest.getInstance("SHA-256")
        return sigs.map { sig ->
            md.reset()
            md.digest(sig.toByteArray()).joinToString("") { "%02x".format(it) }
        }.toSet()
    }

    @Suppress("DEPRECATION")
    private fun versionCodeOf(info: PackageInfo): Long =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) info.longVersionCode else info.versionCode.toLong()

    fun launchInstall(
        context: Context,
        apkFile: File,
        requireUpgrade: Boolean = true,
        verifier: (Context, File, Boolean) -> String? = ::verifyApkForInstall,
    ): InstallLaunchResult {
        if (!canInstallPackages(context)) {
            return try {
                context.startActivity(unknownSourcesIntent(context))
                InstallLaunchResult.RequestedUnknownSources
            } catch (_: ActivityNotFoundException) {
                InstallLaunchResult.Failed("Open device Settings and allow installing apps from this source.")
            }
        }
        if (!apkFile.isFile || apkFile.length() <= 0L) {
            return InstallLaunchResult.Failed("Update package file is missing.")
        }
        verifier(context, apkFile, requireUpgrade)?.let { err ->
            return InstallLaunchResult.Failed(err)
        }
        val intent = try {
            packageInstallIntent(context, apkFile)
        } catch (_: IllegalArgumentException) {
            return InstallLaunchResult.Failed("Could not prepare the update package for installation.")
        }
        return try {
            context.startActivity(intent)
            InstallLaunchResult.LaunchedInstaller
        } catch (_: ActivityNotFoundException) {
            InstallLaunchResult.Failed("This device cannot open the package installer.")
        }
    }
}
