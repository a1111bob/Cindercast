package io.github.ravindren_sm.cindercast.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException

/** Metadata for a rollback APK saved on device storage. */
data class SavedRollbackApk(
    val version: String,
    val fileName: String,
    val displayPath: String,
    val sizeBytes: Long,
)

/**
 * Persists rollback APKs in `Downloads/Cindercast/` (API 29+, survives uninstall) with fallback to
 * app-private external storage. Pre-update snapshots capture the running APK before installing an update.
 */
class RollbackStorage(
    private val context: Context,
) {
    fun fileNameFor(version: String): String {
        val clean = version.trim()
            .removePrefix("v")
            .removePrefix("V")
            .replace(Regex("[^A-Za-z0-9._-]"), "_")
            .trim('.')
            .ifEmpty { "previous" }
        return "Cindercast-v$clean.apk"
    }

    fun fallbackDir(): File =
        context.getExternalFilesDir("rollbacks") ?: File(context.filesDir, "rollbacks")

    fun snapshotCurrentApk(currentVersion: String): Result<SavedRollbackApk> {
        val src = context.applicationInfo?.publicSourceDir?.let(::File)
            ?: return Result.failure(IOException("Could not locate the installed APK."))
        if (!src.isFile || src.length() <= 0L) {
            return Result.failure(IOException("Installed APK is unavailable."))
        }
        return saveApkFile(src, currentVersion)
    }

    fun saveApkFile(sourceApk: File, version: String, preferDownloads: Boolean = true): Result<SavedRollbackApk> {
        if (!sourceApk.isFile || sourceApk.length() <= 0L) {
            return Result.failure(IOException("Rollback APK file is missing or empty."))
        }
        val fileName = fileNameFor(version)
        if (preferDownloads && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val saved = saveToDownloads(sourceApk, version, fileName)
            if (saved.isSuccess) return saved
        }
        return saveToFallback(sourceApk, version, fileName)
    }

    private fun saveToDownloads(sourceApk: File, version: String, fileName: String): Result<SavedRollbackApk> {
        val resolver = context.contentResolver
        val relPath = "${Environment.DIRECTORY_DOWNLOADS}/${BackupStorage.DOWNLOADS_SUBDIR}"
        runCatching {
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
            val args = arrayOf(fileName)
            resolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.MediaColumns._ID, MediaStore.MediaColumns.RELATIVE_PATH),
                selection,
                args,
                null,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val relCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                while (idCol >= 0 && cursor.moveToNext()) {
                    val rowRel = if (relCol >= 0) cursor.getString(relCol).orEmpty() else ""
                    if (rowRel.isEmpty() || rowRel.contains(BackupStorage.DOWNLOADS_SUBDIR)) {
                        val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cursor.getLong(idCol))
                        resolver.delete(uri, null, null)
                    }
                }
            }
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, fileName)
            put(MediaStore.MediaColumns.MIME_TYPE, APK_MIME_TYPE)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relPath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = try {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        } catch (_: Exception) {
            null
        } ?: return Result.failure(IOException("Could not create APK entry in Downloads."))

        return try {
            var copied = 0L
            resolver.openOutputStream(uri)?.use { out ->
                sourceApk.inputStream().use { input ->
                    copied = input.copyTo(out)
                }
                out.flush()
            } ?: throw IOException("Could not open Downloads output stream.")
            if (copied <= 0L) throw IOException("Rollback APK copy was empty.")
            val done = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
                put(MediaStore.MediaColumns.SIZE, copied)
            }
            resolver.update(uri, done, null, null)
            Result.success(
                SavedRollbackApk(
                    version = version,
                    fileName = fileName,
                    displayPath = "Downloads/${BackupStorage.DOWNLOADS_SUBDIR}/$fileName",
                    sizeBytes = copied,
                ),
            )
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            Result.failure(e)
        }
    }

    private fun saveToFallback(sourceApk: File, version: String, fileName: String): Result<SavedRollbackApk> {
        return try {
            val dir = fallbackDir()
            if (!dir.exists() && !dir.mkdirs()) {
                return Result.failure(IOException("Could not create rollback folder."))
            }
            val target = File(dir, fileName)
            val tmp = File(dir, "$fileName.tmp")
            sourceApk.inputStream().use { input ->
                tmp.outputStream().use { out ->
                    input.copyTo(out)
                    out.fd.sync()
                }
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
            Result.success(
                SavedRollbackApk(
                    version = version,
                    fileName = fileName,
                    displayPath = target.absolutePath,
                    sizeBytes = target.length(),
                ),
            )
        } catch (e: IOException) {
            Result.failure(e)
        } catch (e: SecurityException) {
            Result.failure(e)
        }
    }

    fun findSavedApk(version: String): SavedRollbackApk? {
        val fileName = fileNameFor(version)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val found = runCatching {
                val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} = ?"
                val args = arrayOf(fileName)
                context.contentResolver.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    arrayOf(MediaStore.MediaColumns.SIZE, MediaStore.MediaColumns.RELATIVE_PATH),
                    selection,
                    args,
                    null,
                )?.use { cursor ->
                    val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                    val relCol = cursor.getColumnIndex(MediaStore.MediaColumns.RELATIVE_PATH)
                    var match: SavedRollbackApk? = null
                    while (cursor.moveToNext()) {
                        val rowRel = if (relCol >= 0) cursor.getString(relCol).orEmpty() else ""
                        if (rowRel.isNotEmpty() && !rowRel.contains(BackupStorage.DOWNLOADS_SUBDIR)) continue
                        val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                        if (size > 0L) {
                            match = SavedRollbackApk(
                                version = version,
                                fileName = fileName,
                                displayPath = "Downloads/${BackupStorage.DOWNLOADS_SUBDIR}/$fileName",
                                sizeBytes = size,
                            )
                            break
                        }
                    }
                    match
                }
            }.getOrNull()
            if (found != null) return found
        }
        val local = File(fallbackDir(), fileName)
        return if (local.isFile && local.length() > 0L) {
            SavedRollbackApk(
                version = version,
                fileName = fileName,
                displayPath = local.absolutePath,
                sizeBytes = local.length(),
            )
        } else null
    }

    companion object {
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}
