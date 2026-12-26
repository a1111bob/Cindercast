package io.github.ravindren_sm.cindercast.data

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File

sealed interface InstallLaunchResult {
    data object LaunchedInstaller : InstallLaunchResult
    data object RequestedUnknownSources : InstallLaunchResult
    data class Failed(val message: String) : InstallLaunchResult
}

/**
 * Prepares and launches Android's package installer for a downloaded update APK,
 * or routes to the per-app Unknown Sources permission screen when required on API 26+.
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

    fun launchInstall(context: Context, apkFile: File): InstallLaunchResult {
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
