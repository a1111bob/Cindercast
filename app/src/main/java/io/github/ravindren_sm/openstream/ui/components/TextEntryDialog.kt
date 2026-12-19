package io.github.ravindren_sm.openstream.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import io.github.ravindren_sm.openstream.ui.focus.trapFocus
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.tv.material3.Text
import io.github.ravindren_sm.openstream.data.CompanionMode
import io.github.ravindren_sm.openstream.data.CompanionServer
import io.github.ravindren_sm.openstream.data.CompanionStatus
import io.github.ravindren_sm.openstream.ui.focus.FocusMemory
import io.github.ravindren_sm.openstream.ui.theme.Spacing
import io.github.ravindren_sm.openstream.ui.theme.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/** A small box with one text field, Save and Cancel (for a short value such as a key). The text is never logged. */
@Composable
fun TextEntryDialog(
    title: String,
    note: String,
    label: String,
    memory: FocusMemory,
    onSave: (String) -> Unit,
    onCancel: () -> Unit,
    companionMode: CompanionMode? = null,
    onCompanionSubmitted: ((String) -> Unit)? = null,
    companionPort: Int = CompanionServer.DEFAULT_PORT,
    onCompanionServerChange: ((CompanionServer?) -> Unit)? = null,
) {
    var text by remember { mutableStateOf("") }
    var shown by remember { mutableStateOf(false) }
    var companionServer by remember { mutableStateOf<CompanionServer?>(null) }
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current

    DisposableEffect(companionMode, lifecycleOwner, companionPort) {
        if (companionMode == null) {
            companionServer = null
            onCompanionServerChange?.invoke(null)
            return@DisposableEffect onDispose {}
        }
        var submitted = false
        lateinit var server: CompanionServer
        server = CompanionServer(
            mode = companionMode,
            port = companionPort,
            onTmdbAccepted = { key ->
                submitted = true
                scope.launch(Dispatchers.Main) {
                    text = key
                    server.stop()
                    (onCompanionSubmitted ?: onSave)(key)
                }
                Result.success(Unit)
            },
        )
        companionServer = server
        onCompanionServerChange?.invoke(server)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            server.start()
        }
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> if (!submitted) server.start()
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

    LaunchedEffect(Unit) { shown = true; withFrameNanos { }; memory.tryFocus("entry-field") }
    BackHandler { companionServer?.stop(); onCancel() }
    Box(Modifier.fillMaxSize().trapFocus().background(Tokens.BgCanvas.copy(alpha = 0.92f)), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = shown,
            enter = fadeIn(tween(180)) + scaleIn(initialScale = 0.96f, animationSpec = tween(180, easing = CubicBezierEasing(0.23f, 1f, 0.32f, 1f))),
        ) {
        Column(Modifier.width(900.dp).background(Tokens.Surface1).padding(Spacing.S3), verticalArrangement = Arrangement.spacedBy(Spacing.S2)) {
            Text(title, style = Tokens.TitleMedium, color = Tokens.TextPrimary)
            Text(note, style = Tokens.Body, color = Tokens.TextSecondary)
            when (val cs = companionServer?.status) {
                is CompanionStatus.Running -> Text(
                    "Or enter from your phone: ${cs.displayUrl} · Pairing code: ${cs.pairingCode}",
                    style = Tokens.Body,
                    color = Tokens.AccentPrimary,
                )
                is CompanionStatus.PortBusy -> Text(cs.message, style = Tokens.Body, color = Tokens.StatusWarning)
                else -> Unit
            }
            OsTextField(id = "entry-field", memory = memory, value = text, onValueChange = { text = it }, label = label, modifier = Modifier.width(840.dp), downId = "entry-save")
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S3)) {
                OsButton(id = "entry-save", memory = memory, text = "Save", enabled = text.isNotBlank(), onSelect = { companionServer?.stop(); onSave(text.trim()) })
                OsButton(id = "entry-cancel", memory = memory, text = "Cancel", onSelect = { companionServer?.stop(); onCancel() })
            }
        }
        }
    }
}
