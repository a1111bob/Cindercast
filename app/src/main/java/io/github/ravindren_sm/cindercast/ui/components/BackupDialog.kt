package io.github.ravindren_sm.cindercast.ui.components

import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.BackupEntry
import io.github.ravindren_sm.cindercast.data.BackupStorage
import io.github.ravindren_sm.cindercast.provider.SealedBoxException
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.trapFocus
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class BackupDialogMode { EXPORT, RESTORE }

enum class BackupDestination(val label: String) {
    DEVICE_BACKUPS("Downloads/Cindercast (with app backup fallback)"),
    SYSTEM_PICKER("Choose folder with system file picker…"),
}

/**
 * TV-focusable D-pad dialog for exporting an encrypted `.cindercast` backup or restoring
 * from device storage / SAF. Passphrases and decrypted credentials are never logged.
 */
@Composable
fun BackupDialog(
    initialMode: BackupDialogMode = BackupDialogMode.EXPORT,
    memory: FocusMemory,
    storage: BackupStorage,
    onExport: suspend (passphrase: String, destination: BackupDestination, safUri: Uri?) -> Result<String>,
    onRestore: suspend (bytes: ByteArray, passphrase: String, replaceExisting: Boolean) -> Result<String>,
    onClose: () -> Unit,
    allowModeSwitch: Boolean = true,
) {
    var mode by remember(initialMode) { mutableStateOf(initialMode) }
    var shown by remember { mutableStateOf(false) }

    // Export state
    var exportPass by remember { mutableStateOf("") }
    var exportConfirm by remember { mutableStateOf("") }
    var destination by remember { mutableStateOf(BackupDestination.DEVICE_BACKUPS) }

    // Restore state
    var entries by remember { mutableStateOf<List<BackupEntry>>(emptyList()) }
    var selectedEntry by remember { mutableStateOf<BackupEntry?>(null) }
    var selectedSafUri by remember { mutableStateOf<Uri?>(null) }
    var restorePass by remember { mutableStateOf("") }
    var replaceExisting by remember { mutableStateOf(true) }

    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun refreshBackups() {
        scope.launch {
            val list = withContext(Dispatchers.IO) { storage.listBackups() }
            entries = list
            if (selectedEntry == null && selectedSafUri == null) {
                selectedEntry = list.firstOrNull()
            }
        }
    }

    val createDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument(BackupStorage.MIME_TYPE),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        busy = true
        errorMessage = null
        statusMessage = "Encrypting and saving backup…"
        scope.launch {
            val res = withContext(Dispatchers.IO) { onExport(exportPass, BackupDestination.SYSTEM_PICKER, uri) }
            busy = false
            res.fold(
                onSuccess = { msg -> statusMessage = msg; errorMessage = null },
                onFailure = { err -> statusMessage = null; errorMessage = err.message ?: "Could not save backup." },
            )
        }
    }

    val openDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            selectedSafUri = uri
            selectedEntry = null
            errorMessage = null
            statusMessage = "Selected external backup file."
        }
    }

    LaunchedEffect(Unit) {
        shown = true
        refreshBackups()
        withFrameNanos { }
        memory.tryFocus(if (mode == BackupDialogMode.EXPORT) "backup-export-pass" else "backup-restore-pass")
    }
    LaunchedEffect(mode) {
        errorMessage = null
        statusMessage = null
        if (mode == BackupDialogMode.RESTORE) refreshBackups()
        withFrameNanos { }
        memory.tryFocus(if (mode == BackupDialogMode.EXPORT) "backup-export-pass" else "backup-restore-pass")
    }

    BackHandler {
        if (!memory.justFinishedEditing() && !busy) onClose()
    }

    Box(
        Modifier.fillMaxSize().trapFocus(memory).background(Tokens.BgCanvas.copy(alpha = 0.92f)),
        contentAlignment = Alignment.Center,
    ) {
        AnimatedVisibility(
            visible = shown,
            enter = fadeIn(tween(180)) + scaleIn(
                initialScale = 0.96f,
                animationSpec = tween(180, easing = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)),
            ),
        ) {
            Column(
                Modifier
                    .width(980.dp)
                    .heightIn(max = 920.dp)
                    .background(Tokens.Surface1)
                    .padding(Spacing.S3)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.S2),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        if (mode == BackupDialogMode.EXPORT) "Export encrypted backup" else "Restore from backup",
                        style = Tokens.TitleLarge,
                        color = Tokens.TextPrimary,
                    )
                    if (allowModeSwitch) {
                        Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S2)) {
                            OsButton(
                                id = "backup-tab-export",
                                memory = memory,
                                text = "Export",
                                enabled = !busy,
                                onSelect = { mode = BackupDialogMode.EXPORT },
                            )
                            OsButton(
                                id = "backup-tab-restore",
                                memory = memory,
                                text = "Restore",
                                enabled = !busy,
                                onSelect = { mode = BackupDialogMode.RESTORE },
                            )
                        }
                    }
                }

                if (mode == BackupDialogMode.EXPORT) {
                    Text(
                        "Backups are encrypted with AES-256-GCM using your passphrase so you can restore profiles, favorites, watch history, and settings on another device or after reinstalling.",
                        style = Tokens.Body,
                        color = Tokens.TextSecondary,
                    )
                    OsTextField(
                        id = "backup-export-pass",
                        memory = memory,
                        value = exportPass,
                        onValueChange = { exportPass = it; errorMessage = null },
                        label = "Backup passphrase",
                        hint = "Remember this passphrase — there is no recovery without it.",
                        keyboardType = KeyboardType.Password,
                        downId = "backup-export-confirm",
                    )
                    OsTextField(
                        id = "backup-export-confirm",
                        memory = memory,
                        value = exportConfirm,
                        onValueChange = { exportConfirm = it; errorMessage = null },
                        label = "Confirm passphrase",
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        downId = "backup-export-dest",
                    )
                    OsFocusable(
                        id = "backup-export-dest",
                        memory = memory,
                        variant = FocusVariant.ROW,
                        modifier = Modifier.fillMaxWidth(),
                        onSelect = {
                            destination = if (destination == BackupDestination.DEVICE_BACKUPS) {
                                BackupDestination.SYSTEM_PICKER
                            } else {
                                BackupDestination.DEVICE_BACKUPS
                            }
                        },
                    ) { _ ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = Spacing.S2, vertical = Spacing.S1),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Save location", style = Tokens.BodyLarge, color = Tokens.TextPrimary, modifier = Modifier.width(300.dp))
                            Text(destination.label, style = Tokens.Body, color = Tokens.AccentPrimary, modifier = Modifier.weight(1f))
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S3)) {
                        OsButton(
                            id = "backup-export-run",
                            memory = memory,
                            text = if (busy) "Exporting…" else "Export backup",
                            enabled = !busy,
                            onSelect = {
                                when {
                                    exportPass.length < io.github.ravindren_sm.cindercast.data.BackupCodec.MIN_PASSPHRASE_LENGTH -> {
                                        errorMessage = "Use at least ${io.github.ravindren_sm.cindercast.data.BackupCodec.MIN_PASSPHRASE_LENGTH} characters."
                                    }
                                    exportPass != exportConfirm -> {
                                        errorMessage = "Passphrases do not match."
                                    }
                                    destination == BackupDestination.SYSTEM_PICKER -> {
                                        val launched = storage.launchSafSafely {
                                            createDocLauncher.launch(storage.defaultFileName())
                                        }
                                        if (!launched) {
                                            errorMessage = "System file picker is not available on this device. Switch save location to Downloads/Cindercast."
                                        }
                                    }
                                    else -> {
                                        busy = true
                                        errorMessage = null
                                        statusMessage = "Encrypting and saving backup…"
                                        scope.launch {
                                            val res = withContext(Dispatchers.IO) { onExport(exportPass, destination, null) }
                                            busy = false
                                            res.fold(
                                                onSuccess = { msg -> statusMessage = msg; errorMessage = null },
                                                onFailure = { err -> statusMessage = null; errorMessage = err.message ?: "Could not save backup." },
                                            )
                                        }
                                    }
                                }
                            },
                        )
                        OsButton(
                            id = "backup-close",
                            memory = memory,
                            text = "Close",
                            enabled = !busy,
                            onSelect = onClose,
                        )
                    }
                } else {
                    Text(
                        "Choose a .cindercast backup file and enter the passphrase used when it was created.",
                        style = Tokens.Body,
                        color = Tokens.TextSecondary,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S2)) {
                        OsButton(
                            id = "backup-browse-saf",
                            memory = memory,
                            text = "Browse files…",
                            enabled = !busy,
                            onSelect = {
                                val launched = storage.launchSafSafely {
                                    openDocLauncher.launch(arrayOf("*/*"))
                                }
                                if (!launched) {
                                    errorMessage = "System file picker is not available on this device. Select a backup listed below."
                                }
                            },
                        )
                        OsButton(
                            id = "backup-refresh",
                            memory = memory,
                            text = "Refresh list",
                            enabled = !busy,
                            onSelect = { refreshBackups() },
                        )
                    }
                    if (entries.isEmpty()) {
                        Text(
                            "No .cindercast backups found in Downloads/Cindercast or app storage.",
                            style = Tokens.Body,
                            color = Tokens.TextSecondary,
                        )
                    } else {
                        LazyColumn(
                            Modifier.fillMaxWidth().heightIn(max = 220.dp),
                            verticalArrangement = Arrangement.spacedBy(Spacing.S1),
                        ) {
                            itemsIndexed(entries, key = { i, e -> "$i-${e.displayName}-${e.sourceLabel}" }) { i, entry ->
                                val selected = selectedEntry == entry && selectedSafUri == null
                                OsFocusable(
                                    id = "backup-file-$i",
                                    memory = memory,
                                    variant = FocusVariant.ROW,
                                    modifier = Modifier.fillMaxWidth(),
                                    onSelect = {
                                        selectedEntry = entry
                                        selectedSafUri = null
                                        errorMessage = null
                                    },
                                ) { _ ->
                                    Row(
                                        Modifier.fillMaxWidth().padding(horizontal = Spacing.S2, vertical = Spacing.S1),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            (if (selected) "✓  " else "    ") + entry.displayName,
                                            style = Tokens.BodyLarge,
                                            color = if (selected) Tokens.AccentPrimary else Tokens.TextPrimary,
                                            modifier = Modifier.weight(1f),
                                            maxLines = 1,
                                        )
                                        Text(
                                            "${entry.sourceLabel} · ${formatDate(entry.modifiedMs)}",
                                            style = Tokens.Body,
                                            color = Tokens.TextSecondary,
                                            maxLines = 1,
                                        )
                                    }
                                }
                            }
                        }
                    }
                    selectedSafUri?.let { uri ->
                        Text(
                            "Selected external file: ${uri.lastPathSegment ?: "document"}",
                            style = Tokens.Body,
                            color = Tokens.AccentPrimary,
                        )
                    }
                    OsFocusable(
                        id = "backup-restore-mode",
                        memory = memory,
                        variant = FocusVariant.ROW,
                        modifier = Modifier.fillMaxWidth(),
                        onSelect = { replaceExisting = !replaceExisting },
                    ) { _ ->
                        Row(
                            Modifier.fillMaxWidth().padding(horizontal = Spacing.S2, vertical = Spacing.S1),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text("Restore mode", style = Tokens.BodyLarge, color = Tokens.TextPrimary, modifier = Modifier.width(300.dp))
                            Text(
                                if (replaceExisting) "Replace all profiles & settings" else "Merge profiles into existing household",
                                style = Tokens.Body,
                                color = Tokens.AccentPrimary,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                    OsTextField(
                        id = "backup-restore-pass",
                        memory = memory,
                        value = restorePass,
                        onValueChange = { restorePass = it; errorMessage = null },
                        label = "Backup passphrase",
                        keyboardType = KeyboardType.Password,
                        imeAction = ImeAction.Done,
                        downId = "backup-restore-run",
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S3)) {
                        OsButton(
                            id = "backup-restore-run",
                            memory = memory,
                            text = if (busy) "Restoring…" else "Restore backup",
                            enabled = !busy,
                            onSelect = {
                                val entry = selectedEntry
                                val safUri = selectedSafUri
                                when {
                                    entry == null && safUri == null -> errorMessage = "Select a backup file first."
                                    restorePass.isEmpty() -> errorMessage = "Enter the backup passphrase."
                                    else -> {
                                        busy = true
                                        errorMessage = null
                                        statusMessage = "Decrypting and restoring backup…"
                                        scope.launch {
                                            val result = withContext(Dispatchers.IO) {
                                                val loaded = if (safUri != null) storage.loadUri(safUri) else storage.load(entry!!)
                                                loaded.fold(
                                                    onSuccess = { bytes -> onRestore(bytes, restorePass, replaceExisting) },
                                                    onFailure = { err -> Result.failure(err) },
                                                )
                                            }
                                            busy = false
                                            result.fold(
                                                onSuccess = { msg -> statusMessage = msg; errorMessage = null },
                                                onFailure = { err ->
                                                    statusMessage = null
                                                    errorMessage = if (err is SealedBoxException) {
                                                        "Wrong passphrase or damaged backup file."
                                                    } else {
                                                        err.message ?: "Could not restore backup."
                                                    }
                                                },
                                            )
                                        }
                                    }
                                }
                            },
                        )
                        OsButton(
                            id = "backup-close",
                            memory = memory,
                            text = "Close",
                            enabled = !busy,
                            onSelect = onClose,
                        )
                    }
                }

                statusMessage?.let { Text(it, style = Tokens.BodyLarge, color = Tokens.StatusSuccess) }
                errorMessage?.let { Text(it, style = Tokens.BodyLarge, color = Tokens.StatusError) }
            }
        }
    }
}

private fun formatDate(ms: Long): String {
    if (ms <= 0L) return ""
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))
}
