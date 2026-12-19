package io.github.ravindren_sm.openstream.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.openstream.data.AppDiagnostics
import io.github.ravindren_sm.openstream.ui.focus.FocusMemory
import io.github.ravindren_sm.openstream.ui.focus.trapFocus
import io.github.ravindren_sm.openstream.ui.theme.Radii
import io.github.ravindren_sm.openstream.ui.theme.Spacing
import io.github.ravindren_sm.openstream.ui.theme.Tokens

private const val DIAG_CLOSE_ID = "diag-close"
private const val DIAG_CLEAR_ID = "diag-clear"

/**
 * In-app viewer for local, redacted diagnostics (ring buffer + last captured crash + memory summary).
 * Zero network activity; nothing leaves the device.
 */
@Composable
fun DiagnosticsDialog(
    memory: FocusMemory,
    returnFocusId: String?,
    onClose: () -> Unit,
) {
    val filesDir = LocalContext.current.filesDir
    var lines by remember { mutableStateOf(AppDiagnostics.formattedLines()) }
    var lastCrash by remember { mutableStateOf(AppDiagnostics.readLastCrash(filesDir)) }

    val rt = Runtime.getRuntime()
    val usedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
    val maxMb = rt.maxMemory() / (1024 * 1024)
    val memorySummary = "java=$usedMb/$maxMb MB · posters=${PosterLoader.cacheBytes() / 1024} KB · threads=${Thread.activeCount()}"

    fun close() {
        onClose()
        returnFocusId?.let(memory::tryFocus)
    }

    BackHandler { close() }
    LaunchedEffect(Unit) { memory.tryFocus(DIAG_CLOSE_ID) }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Tokens.BgCanvas.copy(alpha = 0.9f))
            .trapFocus(),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 680.dp, max = 960.dp)
                .heightIn(max = 600.dp)
                .clip(RoundedCornerShape(Radii.Lg))
                .background(Tokens.Surface1)
                .padding(Spacing.S4),
            verticalArrangement = Arrangement.spacedBy(Spacing.S2),
        ) {
            Text("Diagnostics", style = Tokens.TitleLarge, color = Tokens.TextPrimary)
            Text(
                "Stored locally on this device only (URLs, MACs, and tokens redacted).",
                style = Tokens.Body,
                color = Tokens.TextSecondary,
            )
            Text(memorySummary, style = Tokens.Body, color = Tokens.AccentPrimary)

            lastCrash?.let { crash ->
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(Radii.Sm))
                        .background(Tokens.SurfaceEmpty)
                        .padding(Spacing.S2),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text("Last crash", style = Tokens.TitleMedium, color = Tokens.StatusError)
                    Text(crash, style = Tokens.Body, color = Tokens.TextSecondary, maxLines = 6)
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .heightIn(min = 120.dp, max = 320.dp)
                    .clip(RoundedCornerShape(Radii.Sm))
                    .background(Tokens.SurfaceEmpty)
                    .padding(Spacing.S2),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (lines.isEmpty()) {
                    item {
                        Text("No events recorded yet.", style = Tokens.Body, color = Tokens.TextSecondary)
                    }
                } else {
                    items(lines) { line ->
                        Text(line, style = Tokens.Body, color = Tokens.TextPrimary, maxLines = 2)
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S2)) {
                OsFocusable(
                    id = DIAG_CLOSE_ID,
                    memory = memory,
                    variant = FocusVariant.BUTTON,
                    onSelect = ::close,
                ) { _ ->
                    Text(
                        "Close",
                        style = Tokens.Body,
                        color = Tokens.TextPrimary,
                        modifier = Modifier.padding(horizontal = Spacing.S3, vertical = Spacing.S1),
                    )
                }
                OsFocusable(
                    id = DIAG_CLEAR_ID,
                    memory = memory,
                    variant = FocusVariant.BUTTON,
                    onSelect = {
                        AppDiagnostics.clear()
                        AppDiagnostics.clearLastCrash(filesDir)
                        lines = emptyList()
                        lastCrash = null
                    },
                ) { _ ->
                    Text(
                        "Clear logs",
                        style = Tokens.Body,
                        color = Tokens.TextSecondary,
                        modifier = Modifier.padding(horizontal = Spacing.S3, vertical = Spacing.S1),
                    )
                }
            }
        }
    }
}
