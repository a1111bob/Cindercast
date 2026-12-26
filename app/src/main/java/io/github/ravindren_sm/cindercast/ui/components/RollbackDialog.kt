package io.github.ravindren_sm.cindercast.ui.components

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.DownloadResult
import io.github.ravindren_sm.cindercast.data.InstallLaunchResult
import io.github.ravindren_sm.cindercast.data.PreviousReleasesResult
import io.github.ravindren_sm.cindercast.data.RollbackStorage
import io.github.ravindren_sm.cindercast.data.SavedRollbackApk
import io.github.ravindren_sm.cindercast.data.UpdateChecker
import io.github.ravindren_sm.cindercast.data.UpdateInfo
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.trapFocus
import io.github.ravindren_sm.cindercast.ui.theme.Radii
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

const val ROLLBACK_DIALOG_TAG = "rollback-dialog"
fun rollbackVersionFocusId(i: Int) = "rollback-ver-$i"
const val ROLLBACK_BACKUP_ID = "rollback-step-backup"
const val ROLLBACK_DOWNLOAD_ID = "rollback-step-download"
const val ROLLBACK_UNINSTALL_ID = "rollback-step-uninstall"
const val ROLLBACK_CLOSE_ID = "rollback-close"

private data class RollbackCandidate(
    val version: String,
    val releaseUrl: String,
    val remote: UpdateInfo?,
    val isLastKnownGood: Boolean,
)

/**
 * Guided TV dialog to revert to an earlier signed release of Cindercast.
 * Because Android blocks in-place APK downgrades, this walks the viewer through:
 * 1) Backing up encrypted data to Downloads/Cindercast
 * 2) Saving and SHA-256-verifying the older APK in Downloads/Cindercast
 * 3) Opening Fire OS uninstall confirmation
 */
@Composable
fun RollbackDialog(
    currentVersion: String,
    lastKnownGoodVersion: String?,
    backupCompleted: Boolean,
    memory: FocusMemory,
    updateChecker: UpdateChecker,
    rollbackStorage: RollbackStorage,
    cacheDir: File,
    onOpenBackup: () -> Unit,
    onUninstall: () -> InstallLaunchResult,
    onClose: () -> Unit,
) {
    var shown by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var candidates by remember { mutableStateOf<List<RollbackCandidate>>(emptyList()) }
    var selectedIndex by remember { mutableIntStateOf(0) }
    var savedApk by remember { mutableStateOf<SavedRollbackApk?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var downloadMessage by remember { mutableStateOf<String?>(null) }
    var confirmUninstall by remember { mutableStateOf(false) }
    var uninstallMessage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val selected = candidates.getOrNull(selectedIndex)

    fun sameVersion(a: String, b: String): Boolean = UpdateChecker.compareVersions(a, b) == 0

    LaunchedEffect(Unit) {
        shown = true
        val fetched = withContext(Dispatchers.IO) {
            val remoteResult = updateChecker.listPreviousReleases()
            val localSaved = lastKnownGoodVersion?.let { rollbackStorage.findSavedApk(it) }
            val list = mutableListOf<RollbackCandidate>()
            var err: String? = null
            when (remoteResult) {
                is PreviousReleasesResult.Ready -> {
                    remoteResult.releases.forEach { info ->
                        val isGood = lastKnownGoodVersion != null && sameVersion(info.version, lastKnownGoodVersion)
                        list.add(RollbackCandidate(info.version, info.releaseUrl, info, isGood))
                    }
                }
                is PreviousReleasesResult.Failed -> err = remoteResult.message
            }
            if (lastKnownGoodVersion != null && localSaved != null && list.none { it.isLastKnownGood }) {
                list.add(
                    0,
                    RollbackCandidate(
                        version = lastKnownGoodVersion,
                        releaseUrl = UpdateChecker.RELEASES_URL,
                        remote = null,
                        isLastKnownGood = true,
                    ),
                )
            } else {
                val goodIdx = list.indexOfFirst { it.isLastKnownGood }
                if (goodIdx > 0) {
                    list.add(0, list.removeAt(goodIdx))
                }
            }
            Triple(list.toList(), err, localSaved)
        }
        candidates = fetched.first
        loadError = fetched.second
        selectedIndex = 0
        loading = false
        withFrameNanos { }
        memory.tryFocus(if (candidates.isNotEmpty()) rollbackVersionFocusId(0) else ROLLBACK_BACKUP_ID)
    }

    LaunchedEffect(selected?.version) {
        val ver = selected?.version ?: run {
            savedApk = null
            return@LaunchedEffect
        }
        confirmUninstall = false
        uninstallMessage = null
        downloadMessage = null
        savedApk = withContext(Dispatchers.IO) { rollbackStorage.findSavedApk(ver) }
    }

    BackHandler(enabled = !downloading) { onClose() }

    Box(
        Modifier
            .testTag(ROLLBACK_DIALOG_TAG)
            .fillMaxSize()
            .trapFocus(memory)
            .background(Tokens.BgCanvas.copy(alpha = 0.92f)),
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
                modifier = Modifier
                    .width(960.dp)
                    .background(Tokens.Surface1, RoundedCornerShape(Radii.Md))
                    .padding(Spacing.S4)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(Spacing.S2),
            ) {
                Text("Revert to previous version", style = Tokens.TitleLarge, color = Tokens.TextPrimary)
                Text(
                    "Fire TV blocks downgrading in place. Back up your data, save the older APK, then uninstall and reinstall it.",
                    style = Tokens.Body,
                    color = Tokens.TextSecondary,
                )
                Text(
                    "Only want the classic top bar? Change Style preset in Settings > Appearance without uninstalling.",
                    style = Tokens.Body,
                    color = Tokens.AccentPrimary,
                )

                Text(
                    "Installed version $currentVersion",
                    style = Tokens.Body.copy(fontFeatureSettings = "tnum"),
                    color = Tokens.TextSecondary,
                )

                if (loading) {
                    Text("Checking earlier signed releases on GitHub…", style = Tokens.Body, color = Tokens.TextSecondary)
                } else if (candidates.isEmpty()) {
                    Text(
                        loadError ?: "No earlier signed releases were found.",
                        style = Tokens.Body,
                        color = Tokens.StatusWarning,
                    )
                } else {
                    Text("Choose version", style = Tokens.TitleMedium, color = Tokens.TextPrimary)
                    Column(verticalArrangement = Arrangement.spacedBy(Spacing.S1)) {
                        candidates.forEachIndexed { idx, candidate ->
                            val isSelected = idx == selectedIndex
                            OsFocusable(
                                id = rollbackVersionFocusId(idx),
                                memory = memory,
                                variant = FocusVariant.ROW,
                                modifier = Modifier.fillMaxWidth(),
                                onSelect = { if (!downloading) selectedIndex = idx },
                            ) { _ ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(if (isSelected) Tokens.Surface2 else Tokens.BgCanvas.copy(alpha = 0.35f), RoundedCornerShape(Radii.Sm))
                                        .padding(horizontal = Spacing.S2, vertical = Spacing.S1 + 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(Spacing.S2),
                                ) {
                                    Text(
                                        candidate.version,
                                        style = Tokens.BodyLarge.copy(fontFeatureSettings = "tnum"),
                                        color = Tokens.TextPrimary,
                                        maxLines = 1,
                                    )
                                    if (candidate.isLastKnownGood) {
                                        Text(
                                            "Last known good",
                                            style = Tokens.Body,
                                            color = Tokens.AccentPrimary,
                                            maxLines = 1,
                                            modifier = Modifier
                                                .background(Tokens.BgCanvas.copy(alpha = 0.72f), RoundedCornerShape(Radii.Sm))
                                                .padding(horizontal = 8.dp, vertical = 2.dp),
                                        )
                                    }
                                    Box(Modifier.weight(1f))
                                    if (isSelected) {
                                        Text("Selected", style = Tokens.Body, color = Tokens.AccentPrimary, maxLines = 1)
                                    }
                                }
                            }
                        }
                    }
                    if (loadError != null) {
                        Text(loadError!!, style = Tokens.Body, color = Tokens.StatusWarning)
                    }
                }

                // Step 1: Back up data
                OsFocusable(
                    id = ROLLBACK_BACKUP_ID,
                    memory = memory,
                    variant = FocusVariant.ROW,
                    modifier = Modifier.fillMaxWidth(),
                    onSelect = { if (!downloading) onOpenBackup() },
                ) { _ ->
                    RollbackStepRow(
                        title = "1. Back up your data",
                        value = if (backupCompleted) {
                            "Saved this session"
                        } else {
                            "Saves portal, profiles and favorites to Downloads/Cindercast"
                        },
                        action = if (backupCompleted) "Back up again" else "Back up…",
                        enabled = !downloading,
                    )
                }

                // Step 2: Save & verify rollback APK
                val canDownload = selected?.remote?.apkUrl != null && !downloading
                val downloadValue = when {
                    downloading -> downloadMessage ?: "Downloading rollback APK…"
                    downloadMessage != null -> downloadMessage!!
                    savedApk != null -> savedApk!!.displayPath
                    selected?.remote?.apkUrl != null -> "Download and verify SHA-256 into Downloads/Cindercast"
                    else -> "Select a version to save"
                }
                val downloadAction = when {
                    downloading -> "Downloading…"
                    savedApk != null -> "Saved"
                    else -> "Download & verify"
                }
                OsFocusable(
                    id = ROLLBACK_DOWNLOAD_ID,
                    memory = memory,
                    variant = FocusVariant.ROW,
                    modifier = Modifier.fillMaxWidth(),
                    onSelect = {
                        val target = selected ?: return@OsFocusable
                        val remote = target.remote ?: return@OsFocusable
                        if (downloading || remote.apkUrl == null) return@OsFocusable
                        downloading = true
                        downloadMessage = "Starting download…"
                        scope.launch {
                            val destDir = File(cacheDir, "updates")
                            var lastPct = -1L
                            val result = withContext(Dispatchers.IO) {
                                updateChecker.downloadApk(remote, destDir) { read, total ->
                                    val pct = if (total > 0L) (read * 100L / total).coerceIn(0L, 100L) else -1L
                                    if (pct != lastPct && (pct < 0 || pct % 10L == 0L || pct == 100L)) {
                                        lastPct = pct
                                        val msg = if (pct >= 0L) "Downloading ($pct%)…" else "Downloading…"
                                        scope.launch(Dispatchers.Main) { downloadMessage = msg }
                                    }
                                }
                            }
                            when (result) {
                                is DownloadResult.Failed -> {
                                    downloadMessage = result.message
                                }
                                is DownloadResult.Ready -> {
                                    val persisted = withContext(Dispatchers.IO) {
                                        rollbackStorage.saveApkFile(result.file, target.version)
                                    }
                                    persisted.fold(
                                        onSuccess = { saved ->
                                            savedApk = saved
                                            downloadMessage = "Verified and saved to ${saved.displayPath}"
                                        },
                                        onFailure = { err ->
                                            downloadMessage = err.message ?: "Could not save rollback APK."
                                        },
                                    )
                                }
                            }
                            downloading = false
                        }
                    },
                ) { _ ->
                    RollbackStepRow(
                        title = "2. Save rollback APK",
                        value = downloadValue,
                        action = downloadAction,
                        enabled = canDownload,
                    )
                }

                // Step 3: Uninstall current version
                val uninstallEnabled = !downloading && savedApk != null
                val uninstallValue = when {
                    uninstallMessage != null -> uninstallMessage!!
                    confirmUninstall && !backupCompleted -> "No backup saved yet. Press Select again to uninstall anyway"
                    confirmUninstall -> "Press Select again to open uninstall confirmation"
                    savedApk != null -> "Then install ${savedApk!!.fileName} and restore your backup"
                    else -> "Save the rollback APK first"
                }
                val uninstallAction = if (confirmUninstall) "Confirm uninstall" else "Uninstall"
                OsFocusable(
                    id = ROLLBACK_UNINSTALL_ID,
                    memory = memory,
                    variant = FocusVariant.ROW,
                    modifier = Modifier.fillMaxWidth(),
                    onSelect = {
                        if (!uninstallEnabled) return@OsFocusable
                        if (!confirmUninstall) {
                            confirmUninstall = true
                            uninstallMessage = null
                        } else {
                            confirmUninstall = false
                            when (val res = onUninstall()) {
                                is InstallLaunchResult.Failed -> uninstallMessage = res.message
                                else -> uninstallMessage = "Opening uninstall confirmation…"
                            }
                        }
                    },
                ) { _ ->
                    RollbackStepRow(
                        title = "3. Uninstall current version",
                        value = uninstallValue,
                        action = uninstallAction,
                        enabled = uninstallEnabled,
                    )
                }

                if (selected != null) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Tokens.BgCanvas.copy(alpha = 0.5f), RoundedCornerShape(Radii.Sm))
                            .padding(Spacing.S2),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        savedApk?.let { saved ->
                            Text(
                                "Saved file: ${saved.displayPath}",
                                style = Tokens.Mono,
                                color = Tokens.TextPrimary,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            selected.releaseUrl,
                            style = Tokens.Mono,
                            color = Tokens.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = Spacing.S1),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OsFocusable(
                        id = ROLLBACK_CLOSE_ID,
                        memory = memory,
                        variant = FocusVariant.ROW,
                        onSelect = { if (!downloading) onClose() },
                    ) { _ ->
                        Text(
                            "Close",
                            style = Tokens.BodyLarge,
                            color = if (downloading) Tokens.TextSecondary else Tokens.AccentPrimary,
                            modifier = Modifier.padding(horizontal = Spacing.S3, vertical = Spacing.S1),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RollbackStepRow(
    title: String,
    value: String,
    action: String,
    enabled: Boolean,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.S2, vertical = Spacing.S1 + 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.S2),
    ) {
        Text(
            title,
            style = Tokens.BodyLarge,
            color = if (enabled) Tokens.TextPrimary else Tokens.TextSecondary,
            maxLines = 1,
            modifier = Modifier.width(300.dp),
        )
        Text(
            value,
            style = Tokens.Body,
            color = Tokens.TextSecondary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Text(
            action,
            style = Tokens.Body,
            color = if (enabled) Tokens.AccentPrimary else Tokens.TextSecondary.copy(alpha = 0.5f),
            maxLines = 1,
        )
    }
}
