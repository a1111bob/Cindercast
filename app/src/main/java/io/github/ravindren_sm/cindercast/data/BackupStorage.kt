package io.github.ravindren_sm.cindercast.data

import android.content.ActivityNotFoundException
import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Where an existing `.cindercast` backup file lives. */
sealed interface BackupLocation {
    data class AppFile(val file: File) : BackupLocation
    data class MediaStoreUri(val uri: Uri) : BackupLocation
    data class DocumentUri(val uri: Uri) : BackupLocation
}

/** Metadata for one discovered backup file. */
data class BackupEntry(
    val displayName: String,
    val modifiedMs: Long,
    val sizeBytes: Long,
    val sourceLabel: String,
    val location: BackupLocation,
)

/**
 * Reads, writes, and lists `.cindercast` encrypted backups across:
 * - `context.getExternalFilesDir("backups")` (app-private external storage)
 * - `MediaStore.Downloads` (`Downloads/Cindercast/` on Android 10 / API 29+, survives app reinstall)
 * - Android Storage Access Framework (`ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT`) with
 *   graceful [ActivityNotFoundException] handling on stripped Fire TV builds.
 */
class BackupStorage(
    private val context: Context,
    private val nowMillis: () -> Long = System::currentTimeMillis,
) {
    fun appBackupsDir(): File =
        context.getExternalFilesDir("backups") ?: File(context.filesDir, "backups")

    fun defaultFileName(timestampMs: Long = nowMillis()): String {
        val fmt = SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US)
        return "cindercast-backup-${fmt.format(Date(timestampMs))}$EXTENSION"
    }

    fun ensureExtension(name: String): String {
        val base = File(name.trim().replace('\\', '/')).name
        val sanitized = base.replace(Regex("[^A-Za-z0-9._-]"), "_").trimStart('.')
            .ifEmpty { "cindercast-backup" }
        return if (sanitized.endsWith(EXTENSION, ignoreCase = true)) sanitized else "$sanitized$EXTENSION"
    }

    /** Saves [bytes] to `Downloads/Cindercast/` (API 29+) with fallback to [saveToAppStorage] when needed. */
    fun save(
        bytes: ByteArray,
        fileName: String = defaultFileName(),
        preferDownloads: Boolean = true,
    ): Result<BackupEntry> {
        val safeName = ensureExtension(fileName)
        if (preferDownloads && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val dl = saveToDownloads(bytes, safeName)
            if (dl.isSuccess) return dl
        }
        return saveToAppStorage(bytes, safeName)
    }

    fun saveToAppStorage(bytes: ByteArray, fileName: String = defaultFileName()): Result<BackupEntry> {
        val safeName = ensureExtension(fileName)
        return try {
            val dir = appBackupsDir()
            if (!dir.exists() && !dir.mkdirs()) {
                return Result.failure(IOException("Could not create backup directory."))
            }
            val target = File(dir, safeName)
            val tmp = File(dir, "$safeName.tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(target)) {
                if (target.exists()) target.delete()
                if (!tmp.renameTo(target)) {
                    tmp.delete()
                    return Result.failure(IOException("Could not save backup file."))
                }
            }
            Result.success(
                BackupEntry(
                    displayName = target.name,
                    modifiedMs = target.lastModified().takeIf { it > 0L } ?: nowMillis(),
                    sizeBytes = target.length(),
                    sourceLabel = "Device app backups",
                    location = BackupLocation.AppFile(target),
                ),
            )
        } catch (e: IOException) {
            Result.failure(e)
        } catch (e: SecurityException) {
            Result.failure(e)
        }
    }

    fun saveToDownloads(bytes: ByteArray, fileName: String = defaultFileName()): Result<BackupEntry> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            return Result.failure(UnsupportedOperationException("MediaStore.Downloads requires API 29+."))
        }
        val safeName = ensureExtension(fileName)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
            put(MediaStore.MediaColumns.MIME_TYPE, MIME_TYPE)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/$DOWNLOADS_SUBDIR")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = try {
            resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        } catch (_: Exception) {
            null
        } ?: return Result.failure(IOException("Could not create entry in Downloads."))

        return try {
            resolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: throw IOException("Could not open Downloads output stream.")
            val done = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            resolver.update(uri, done, null, null)
            Result.success(
                BackupEntry(
                    displayName = safeName,
                    modifiedMs = nowMillis(),
                    sizeBytes = bytes.size.toLong(),
                    sourceLabel = "Downloads/$DOWNLOADS_SUBDIR",
                    location = BackupLocation.MediaStoreUri(uri),
                ),
            )
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) }
            Result.failure(e)
        }
    }

    fun saveToUri(uri: Uri, bytes: ByteArray): Result<Unit> {
        return try {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(bytes)
                out.flush()
            } ?: return Result.failure(IOException("Could not open selected document for writing."))
            Result.success(Unit)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun load(entry: BackupEntry): Result<ByteArray> = when (val loc = entry.location) {
        is BackupLocation.AppFile -> try {
            val bytes = loc.file.inputStream().use { readBytesBounded(it, MAX_BACKUP_BYTES) }
            Result.success(bytes)
        } catch (e: Exception) {
            Result.failure(e)
        }
        is BackupLocation.MediaStoreUri -> loadUri(loc.uri)
        is BackupLocation.DocumentUri -> loadUri(loc.uri)
    }

    fun loadUri(uri: Uri): Result<ByteArray> {
        return try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { readBytesBounded(it, MAX_BACKUP_BYTES) }
                ?: return Result.failure(IOException("Could not read selected backup file."))
            Result.success(bytes)
        } catch (e: Exception) {
            Result.failure(e)
        }
    }

    fun listBackups(): List<BackupEntry> {
        val found = ArrayList<BackupEntry>()
        val dir = appBackupsDir()
        if (dir.isDirectory) {
            dir.listFiles { f -> f.isFile && f.name.endsWith(EXTENSION, ignoreCase = true) }
                ?.forEach { f ->
                    found += BackupEntry(
                        displayName = f.name,
                        modifiedMs = f.lastModified(),
                        sizeBytes = f.length(),
                        sourceLabel = "Device app backups",
                        location = BackupLocation.AppFile(f),
                    )
                }
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            queryDownloads()?.let { found += it }
        }
        return found.sortedByDescending { it.modifiedMs }
    }

    private fun queryDownloads(): List<BackupEntry>? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) return null
        return try {
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.DATE_MODIFIED,
                MediaStore.MediaColumns.SIZE,
            )
            val selection = "${MediaStore.MediaColumns.DISPLAY_NAME} LIKE ?"
            val args = arrayOf("%$EXTENSION")
            val sort = "${MediaStore.MediaColumns.DATE_MODIFIED} DESC"
            val list = ArrayList<BackupEntry>()
            context.contentResolver.query(
                MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                projection,
                selection,
                args,
                sort,
            )?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val modCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                while (cursor.moveToNext()) {
                    if (idCol < 0 || nameCol < 0) continue
                    val id = cursor.getLong(idCol)
                    val name = cursor.getString(nameCol) ?: continue
                    if (!name.endsWith(EXTENSION, ignoreCase = true)) continue
                    val modSec = if (modCol >= 0) cursor.getLong(modCol) else 0L
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    val uri = ContentUris.withAppendedId(MediaStore.Downloads.EXTERNAL_CONTENT_URI, id)
                    list += BackupEntry(
                        displayName = name,
                        modifiedMs = modSec * 1000L,
                        sizeBytes = size,
                        sourceLabel = "Downloads/$DOWNLOADS_SUBDIR",
                        location = BackupLocation.MediaStoreUri(uri),
                    )
                }
            }
            list
        } catch (_: Exception) {
            null
        }
    }

    fun createDocumentIntent(fileName: String = defaultFileName()): Intent =
        Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = MIME_TYPE
            putExtra(Intent.EXTRA_TITLE, ensureExtension(fileName))
        }

    fun openDocumentIntent(): Intent =
        Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "*/*"
        }

    fun canOpenDocument(): Boolean = try {
        openDocumentIntent().resolveActivity(context.packageManager) != null
    } catch (_: Exception) {
        false
    }

    fun canCreateDocument(): Boolean = try {
        createDocumentIntent().resolveActivity(context.packageManager) != null
    } catch (_: Exception) {
        false
    }

    /** Runs a SAF launcher safely on stripped Fire TV builds that omit DocumentsUI. */
    fun launchSafSafely(launcher: () -> Unit): Boolean = try {
        launcher()
        true
    } catch (_: ActivityNotFoundException) {
        false
    } catch (_: SecurityException) {
        false
    }

    companion object {
        const val EXTENSION = ".cindercast"
        const val MIME_TYPE = "application/octet-stream"
        const val DOWNLOADS_SUBDIR = "Cindercast"
        const val MAX_BACKUP_BYTES = 16 * 1024 * 1024

        internal fun readBytesBounded(input: java.io.InputStream, maxBytes: Int = MAX_BACKUP_BYTES): ByteArray {
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(16 * 1024)
            var total = 0
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                total += n
                if (total > maxBytes) {
                    throw IOException("Backup file exceeds ${maxBytes / (1024 * 1024)} MB limit.")
                }
                out.write(buf, 0, n)
            }
            return out.toByteArray()
        }
    }
}
