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
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.BackupCodec
import io.github.ravindren_sm.cindercast.data.BackupEntry
import io.github.ravindren_sm.cindercast.data.BackupStorage
import io.github.ravindren_sm.cindercast.data.CompanionMode
import io.github.ravindren_sm.cindercast.data.CompanionServer
import io.github.ravindren_sm.cindercast.data.CompanionStatus
import io.github.ravindren_sm.cindercast.provider.SealedBoxException
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.trapFocus
import io.github.ravindren_sm.cindercast.ui.theme.Radii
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
    DEVICE_BACKUPS("Downloads/Cindercast"),
    SYSTEM_PICKER("System file picker…"),
}

private enum class TransferMode { NONE, UPLOAD, DOWNLOAD }

/**
 * TV-focusable D-pad dialog for exporting an encrypted `.cindercast` backup or restoring one
 * from local storage, SAF (when supported by the device), or a phone/computer on the same Wi-Fi.
 * Passphrases and decrypted credentials are never logged or sent over Wi-Fi.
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
    companionPort: Int = CompanionServer.DEFAULT_PORT,
    onCompanionServerChange: ((CompanionServer?) -> Unit)? = null,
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

    // Optional LAN phone/PC transfer state (explicit single-mode state machine).
    var transferMode by remember { mutableStateOf(TransferMode.NONE) }
    var companionServer by remember { mutableStateOf<CompanionServer?>(null) }

    var busy by remember { mutableStateOf(false) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    val canOpenDoc = remember(storage) { storage.canOpenDocument() }
    val canCreateDoc = remember(storage) { storage.canCreateDocument() }

    fun refreshBackups(selectFileName: String? = null) {
        scope.launch {
            val list = withContext(Dispatchers.IO) { storage.listBackups() }
            entries = list
            if (selectFileName != null) {
                selectedEntry = list.firstOrNull { it.displayName == selectFileName } ?: list.firstOrNull()
                selectedSafUri = null
            } else if (selectedEntry == null && selectedSafUri == null) {
                selectedEntry = list.firstOrNull()
            }
        }
    }

    DisposableEffect(transferMode, lifecycleOwner, companionPort) {
        if (transferMode == TransferMode.NONE) {
            companionServer = null
            onCompanionServerChange?.invoke(null)
            return@DisposableEffect onDispose { }
        }
        var completed = false
        val server = when (transferMode) {
            TransferMode.UPLOAD -> CompanionServer(
                mode = CompanionMode.BACKUP_UPLOAD,
                port = companionPort,
                onBackupUploaded = { fileName, bytes ->
                    withContext(Dispatchers.IO) { storage.saveToAppStorage(bytes, fileName) }.map { savedEntry ->
                        completed = true
                        withContext(Dispatchers.Main) {
                            transferMode = TransferMode.NONE
                            statusMessage = "Received ${savedEntry.displayName}. Enter your passphrase to restore."
                            errorMessage = null
                            refreshBackups(selectFileName = savedEntry.displayName)
                            memory.tryFocus("backup-restore-pass")
                        }
                    }
                },
            )
            TransferMode.DOWNLOAD -> CompanionServer(
                mode = CompanionMode.BACKUP_DOWNLOAD,
                port = companionPort,
                backupDownloadProvider = {
                    val latest = withContext(Dispatchers.IO) { storage.listBackups().firstOrNull() }
                    if (latest == null) {
                        null
                    } else {
                        val bytes = withContext(Dispatchers.IO) { storage.load(latest).getOrNull() }
                        if (bytes != null) {
                            completed = true
                            withContext(Dispatchers.Main) {
                                transferMode = TransferMode.NONE
                                statusMessage = "Sent ${latest.displayName} to your device."
                                errorMessage = null
                            }
                            latest.displayName to bytes
                        } else {
                            null
                        }
                    }
                },
            )
            TransferMode.NONE -> return@DisposableEffect onDispose { }
        }
        companionServer = server
        onCompanionServerChange?.invoke(server)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            server.start()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!completed) server.start()
                Lifecycle.Event.ON_STOP -> server.stop()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            server.stop()
            if (companionServer === server) companionServer = null
            onCompanionServerChange?.invoke(null)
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
                onSuccess = { msg -> statusMessage = msg; errorMessage = null; refreshBackups() },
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
        transferMode = TransferMode.NONE
        errorMessage = null
        statusMessage = null
        if (mode == BackupDialogMode.RESTORE) refreshBackups()
        withFrameNanos { }
        memory.tryFocus(if (mode == BackupDialogMode.EXPORT) "backup-export-pass" else "backup-restore-pass")
    }

    BackHandler {
        if (!memory.justFinishedEditing() && !busy) {
            if (transferMode != TransferMode.NONE) transferMode = TransferMode.NONE else onClose()
        }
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
                    .width(920.dp)
                    .heightIn(max = 880.dp)
                    .clip(RoundedCornerShape(Radii.Lg))
                    .background(Tokens.Surface1)
                    .padding(Spacing.S4)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.S3),
            ) {
                // Header: single-purpose title + 1-line description. Mode switcher only when explicitly enabled.
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            if (mode == BackupDialogMode.EXPORT) "Export backup" else "Restore backup",
                            style = Tokens.TitleLarge,
                            color = Tokens.TextPrimary,
                        )
                        Text(
                            if (mode == BackupDialogMode.EXPORT) {
                                "Saves your portal, profiles, favorites, watch history, and settings."
                            } else {
                                "Pick a backup file and enter its passphrase."
                            },
                            style = Tokens.Body,
                            color = Tokens.TextSecondary,
                        )
                    }
                    if (allowModeSwitch) {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(Radii.Sm))
                                .background(Tokens.Surface2)
                                .padding(4.dp),
                            horizontalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            ModeSegment(
                                id = "backup-tab-export",
                                memory = memory,
                                label = "Export",
                                active = mode == BackupDialogMode.EXPORT,
                                enabled = !busy,
                                onSelect = { mode = BackupDialogMode.EXPORT },
                            )
                            ModeSegment(
                                id = "backup-tab-restore",
                                memory = memory,
                                label = "Restore",
                                active = mode == BackupDialogMode.RESTORE,
                                enabled = !busy,
                                onSelect = { mode = BackupDialogMode.RESTORE },
                            )
                        }
                    }
                }

                if (mode == BackupDialogMode.EXPORT) {
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.S2)) {
                        OsTextField(
                            id = "backup-export-pass",
                            memory = memory,
                            value = exportPass,
                            onValueChange = { exportPass = it; errorMessage = null },
                            label = "Backup passphrase",
                            hint = "At least ${BackupCodec.MIN_PASSPHRASE_LENGTH} characters. Keep it safe — it cannot be recovered.",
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
                            downId = if (canCreateDoc) "backup-export-dest" else "backup-export-run",
                        )
                        if (canCreateDoc) {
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
                                    Text("Save location", style = Tokens.Body, color = Tokens.TextSecondary, modifier = Modifier.width(260.dp))
                                    Text(destination.label, style = Tokens.BodyLarge, color = Tokens.TextPrimary, modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }

                    if (entries.isNotEmpty()) {
                        Column(verticalArrangement = Arrangement.spacedBy(Spacing.S2)) {
                            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S2)) {
                                OsButton(
                                    id = "backup-phone-download",
                                    memory = memory,
                                    text = if (transferMode == TransferMode.DOWNLOAD) "Stop download link" else "Save copy to phone / PC…",
                                    enabled = !busy,
                                    onSelect = {
                                        errorMessage = null
                                        transferMode = if (transferMode == TransferMode.DOWNLOAD) TransferMode.NONE else TransferMode.DOWNLOAD
                                    },
                                )
                            }
                            if (transferMode == TransferMode.DOWNLOAD) {
                                CompanionTransferCard(
                                    status = companionServer?.status,
                                    caption = "Download the encrypted .cindercast file on the same Wi-Fi so you keep a copy off this TV.",
                                )
                            }
                        }
                    }

                    Box(Modifier.fillMaxWidth().height(1.dp).background(Tokens.TextSecondary.copy(alpha = 0.14f)))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.S3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OsButton(
                            id = "backup-export-run",
                            memory = memory,
                            text = if (busy) "Exporting…" else "Export backup",
                            enabled = !busy,
                            primary = true,
                            onSelect = {
                                when {
                                    exportPass.length < BackupCodec.MIN_PASSPHRASE_LENGTH -> {
                                        errorMessage = "Use at least ${BackupCodec.MIN_PASSPHRASE_LENGTH} characters."
                                    }
                                    exportPass != exportConfirm -> {
                                        errorMessage = "Passphrases do not match."
                                    }
                                    canCreateDoc && destination == BackupDestination.SYSTEM_PICKER -> {
                                        val launched = storage.launchSafSafely {
                                            createDocLauncher.launch(storage.defaultFileName())
                                        }
                                        if (!launched) {
                                            errorMessage = "System file picker is not available on this device."
                                        }
                                    }
                                    else -> {
                                        busy = true
                                        errorMessage = null
                                        statusMessage = "Encrypting and saving backup…"
                                        scope.launch {
                                            val res = withContext(Dispatchers.IO) { onExport(exportPass, BackupDestination.DEVICE_BACKUPS, null) }
                                            busy = false
                                            res.fold(
                                                onSuccess = { msg ->
                                                    statusMessage = msg
                                                    errorMessage = null
                                                    refreshBackups()
                                                },
                                                onFailure = { err ->
                                                    statusMessage = null
                                                    errorMessage = err.message ?: "Could not save backup."
                                                },
                                            )
                                        }
                                    }
                                }
                            },
                        )
                        QuietDialogButton(
                            id = "backup-close",
                            memory = memory,
                            text = "Close",
                            enabled = !busy,
                            onSelect = onClose,
                        )
                    }
                } else {
                    // Restore section 1: Backup file source & list
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.S2)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.S2),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OsButton(
                                id = "backup-phone-upload",
                                memory = memory,
                                text = if (transferMode == TransferMode.UPLOAD) "Stop phone transfer" else "Send from phone / PC…",
                                enabled = !busy,
                                onSelect = {
                                    errorMessage = null
                                    transferMode = if (transferMode == TransferMode.UPLOAD) TransferMode.NONE else TransferMode.UPLOAD
                                },
                            )
                            if (canOpenDoc) {
                                QuietDialogButton(
                                    id = "backup-browse-saf",
                                    memory = memory,
                                    text = "Browse files…",
                                    enabled = !busy,
                                    onSelect = {
                                        val launched = storage.launchSafSafely {
                                            openDocLauncher.launch(arrayOf("*/*"))
                                        }
                                        if (!launched) {
                                            errorMessage = "System file picker is not available on this device."
                                        }
                                    },
                                )
                            }
                            QuietDialogButton(
                                id = "backup-refresh",
                                memory = memory,
                                text = "Refresh",
                                enabled = !busy,
                                onSelect = { refreshBackups() },
                            )
                        }

                        if (transferMode == TransferMode.UPLOAD) {
                            CompanionTransferCard(
                                status = companionServer?.status,
                                caption = "Send your .cindercast file on the same Wi-Fi. Your passphrase stays on this TV.",
                            )
                        }

                        if (entries.isEmpty()) {
                            Text(
                                "No local backups found. Select Send from phone / PC to upload a .cindercast file over Wi-Fi.",
                                style = Tokens.Body,
                                color = Tokens.TextSecondary,
                            )
                        } else {
                            LazyColumn(
                                Modifier.fillMaxWidth().heightIn(max = 200.dp),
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
                                            horizontalArrangement = Arrangement.spacedBy(Spacing.S2),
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
                                                entry.sourceLabel,
                                                style = Tokens.Body,
                                                color = Tokens.TextSecondary,
                                                maxLines = 1,
                                            )
                                            val formatted = formatDate(entry.modifiedMs)
                                            if (formatted.isNotEmpty()) {
                                                Text(
                                                    formatted,
                                                    style = Tokens.Body.copy(fontFeatureSettings = "tnum"),
                                                    color = Tokens.TextSecondary,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        selectedSafUri?.let { uri ->
                            Text(
                                "Selected file: ${uri.lastPathSegment ?: "document"}",
                                style = Tokens.Body,
                                color = Tokens.TextPrimary,
                            )
                        }
                    }

                    // Restore section 2: Mode & passphrase
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.S2)) {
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
                                Text("Restore mode", style = Tokens.Body, color = Tokens.TextSecondary, modifier = Modifier.width(260.dp))
                                Text(
                                    if (replaceExisting) "Replace all profiles & settings" else "Merge profiles into existing household",
                                    style = Tokens.BodyLarge,
                                    color = Tokens.TextPrimary,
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
                    }

                    Box(Modifier.fillMaxWidth().height(1.dp).background(Tokens.TextSecondary.copy(alpha = 0.14f)))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.S3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OsButton(
                            id = "backup-restore-run",
                            memory = memory,
                            text = if (busy) "Restoring…" else "Restore backup",
                            enabled = !busy,
                            primary = true,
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
                        QuietDialogButton(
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

@Composable
private fun CompanionTransferCard(
    status: CompanionStatus?,
    caption: String,
) {
    when (status) {
        is CompanionStatus.Running -> Column(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radii.Md))
                .background(Tokens.Surface2)
                .padding(Spacing.S3),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Open ${status.displayUrl}",
                    style = Tokens.BodyLarge,
                    color = Tokens.AccentPrimary,
                )
                Text(
                    "Code: ${status.pairingCode}",
                    style = Tokens.TitleMedium.copy(fontFeatureSettings = "tnum"),
                    color = Tokens.TextPrimary,
                )
            }
            Text(caption, style = Tokens.Body, color = Tokens.TextSecondary)
        }
        is CompanionStatus.PortBusy -> Text(status.message, style = Tokens.Body, color = Tokens.StatusWarning)
        is CompanionStatus.Failed -> Text(status.message, style = Tokens.Body, color = Tokens.StatusError)
        else -> Unit
    }
}

@Composable
private fun QuietDialogButton(
    id: String,
    memory: FocusMemory,
    text: String,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    OsFocusable(
        id = id,
        memory = memory,
        variant = FocusVariant.BUTTON,
        onSelect = { if (enabled) onSelect() },
    ) { focused ->
        Text(
            text,
            style = MaterialTheme.typography.titleMedium,
            color = when {
                !enabled -> Tokens.TextSecondary.copy(alpha = 0.45f)
                focused -> Tokens.TextPrimary
                else -> Tokens.TextSecondary
            },
            modifier = Modifier.padding(horizontal = Spacing.S3, vertical = Spacing.S2),
        )
    }
}

@Composable
private fun ModeSegment(
    id: String,
    memory: FocusMemory,
    label: String,
    active: Boolean,
    enabled: Boolean,
    onSelect: () -> Unit,
) {
    OsFocusable(
        id = id,
        memory = memory,
        variant = FocusVariant.BUTTON,
        onSelect = { if (enabled) onSelect() },
    ) { focused ->
        val bg = if (active) Modifier.background(Tokens.Surface1, RoundedCornerShape(6.dp)) else Modifier
        Text(
            label,
            style = Tokens.Body,
            color = when {
                !enabled -> Tokens.TextSecondary.copy(alpha = 0.45f)
                active || focused -> Tokens.TextPrimary
                else -> Tokens.TextSecondary
            },
            modifier = bg.padding(horizontal = Spacing.S2, vertical = Spacing.S1),
        )
    }
}

private fun formatDate(ms: Long): String {
    if (ms <= 0L) return ""
    return SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(ms))
}
