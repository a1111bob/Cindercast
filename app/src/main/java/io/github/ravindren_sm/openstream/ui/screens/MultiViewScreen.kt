package io.github.ravindren_sm.openstream.ui.screens

import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import io.github.ravindren_sm.openstream.data.ChannelNames
import io.github.ravindren_sm.openstream.data.LivePlayback
import io.github.ravindren_sm.openstream.data.MultiViewPane
import io.github.ravindren_sm.openstream.data.MultiViewState
import io.github.ravindren_sm.openstream.data.StreamLink
import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.PortalText
import io.github.ravindren_sm.openstream.ui.components.FocusVariant
import io.github.ravindren_sm.openstream.ui.components.OsFocusable
import io.github.ravindren_sm.openstream.ui.focus.FocusMemory
import io.github.ravindren_sm.openstream.ui.focus.trapFocus
import io.github.ravindren_sm.openstream.ui.theme.Radii
import io.github.ravindren_sm.openstream.ui.theme.Spacing
import io.github.ravindren_sm.openstream.ui.theme.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val MULTIVIEW_SURFACE_ID = "multiview-surface"
const val MULTIVIEW_PANE_LEFT_TAG = "multiview-pane-left"
const val MULTIVIEW_PANE_RIGHT_TAG = "multiview-pane-right"
const val MULTIVIEW_AUDIO_LEFT_TAG = "multiview-audio-left"
const val MULTIVIEW_AUDIO_RIGHT_TAG = "multiview-audio-right"
const val MULTIVIEW_PICKER_TAG = "multiview-picker"
private const val MULTIVIEW_PICKER_CLOSE_ID = "multiview-picker-close"
private fun pickerRowId(index: Int) = "multiview-pick-$index"

/**
 * Strictly 2-up split-screen Multi-view (`LEFT` and `RIGHT` panes, never 4-up).
 *
 * - Both panes use `createStreamPlayer(context, preview = true)` (4 MB buffer cap) so Fire TV
 *   stays well within its 192 MB Java heap limit.
 * - D-pad Left/Right switches audio focus (`volume = 1f` on the active pane, `0f` on the inactive pane).
 * - D-pad Up/Down zaps the active pane's channel within [channels].
 * - Select / Menu opens an in-screen channel picker to assign/swap the active pane's channel.
 */
@OptIn(UnstableApi::class)
@Composable
fun MultiViewScreen(
    initialLeft: LiveChannel,
    channels: List<LiveChannel>,
    playback: LivePlayback,
    memory: FocusMemory,
    initialRight: LiveChannel? = null,
    state: MultiViewState = remember(initialLeft.id, initialRight?.id) { MultiViewState(initialLeft, initialRight) },
    onBack: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val leftPlayer = remember { createStreamPlayer(context, preview = true) }
    val rightPlayer = remember { createStreamPlayer(context, preview = true) }
    var leftError by remember { mutableStateOf<String?>(null) }
    var rightError by remember { mutableStateOf<String?>(null) }
    var pickerOpen by remember { mutableStateOf(false) }

    // Audio routing: active pane gets 1f, inactive pane gets 0f.
    LaunchedEffect(state.activeAudio) {
        leftPlayer.volume = state.volumeFor(MultiViewPane.LEFT)
        rightPlayer.volume = state.volumeFor(MultiViewPane.RIGHT)
    }

    // Release both capped players on exit.
    DisposableEffect(leftPlayer, rightPlayer) {
        val leftListener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                leftError = "Stream unavailable"
            }
        }
        val rightListener = object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                rightError = "Stream unavailable"
            }
        }
        leftPlayer.addListener(leftListener)
        rightPlayer.addListener(rightListener)
        onDispose {
            leftPlayer.removeListener(leftListener)
            rightPlayer.removeListener(rightListener)
            leftPlayer.release()
            rightPlayer.release()
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, leftPlayer, rightPlayer) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> {
                    leftPlayer.pause()
                    rightPlayer.pause()
                }
                Lifecycle.Event.ON_START -> {
                    if (leftError == null) leftPlayer.play()
                    if (state.rightChannel != null && rightError == null) rightPlayer.play()
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Resolve and play LEFT pane channel.
    LaunchedEffect(state.leftChannel.id) {
        leftError = null
        leftPlayer.stop()
        leftPlayer.clearMediaItems()
        when (val link = withContext(Dispatchers.IO) { playback.resolve(state.leftChannel) }) {
            is StreamLink.Failed -> withContext(Dispatchers.Main.immediate) { leftError = link.message }
            is StreamLink.Ok -> withContext(Dispatchers.Main.immediate) {
                leftPlayer.setMediaItem(steadyLiveItem(link.url))
                leftPlayer.prepare()
                leftPlayer.volume = state.volumeFor(MultiViewPane.LEFT)
                leftPlayer.playWhenReady = true
            }
        }
    }

    // Resolve and play RIGHT pane channel.
    LaunchedEffect(state.rightChannel?.id) {
        val ch = state.rightChannel
        rightError = null
        rightPlayer.stop()
        rightPlayer.clearMediaItems()
        if (ch == null) return@LaunchedEffect
        when (val link = withContext(Dispatchers.IO) { playback.resolve(ch) }) {
            is StreamLink.Failed -> withContext(Dispatchers.Main.immediate) { rightError = link.message }
            is StreamLink.Ok -> withContext(Dispatchers.Main.immediate) {
                rightPlayer.setMediaItem(steadyLiveItem(link.url))
                rightPlayer.prepare()
                rightPlayer.volume = state.volumeFor(MultiViewPane.RIGHT)
                rightPlayer.playWhenReady = true
            }
        }
    }

    fun closePicker() {
        pickerOpen = false
        scope.launch {
            withFrameNanos { }
            memory.tryFocus(MULTIVIEW_SURFACE_ID)
        }
    }

    LaunchedEffect(Unit) {
        withFrameNanos { }
        memory.tryFocus(MULTIVIEW_SURFACE_ID)
    }

    BackHandler(enabled = pickerOpen || onBack != null) {
        if (pickerOpen) closePicker() else onBack?.invoke()
    }

    val requester = remember { memory.requesterFor(MULTIVIEW_SURFACE_ID) }
    DisposableEffect(Unit) { onDispose { memory.release(MULTIVIEW_SURFACE_ID) } }

    val pickerChannels = remember(channels, state.leftChannel, state.rightChannel) {
        channels.ifEmpty { listOfNotNull(state.leftChannel, state.rightChannel).distinctBy { it.id } }
    }

    Box(
        modifier
            .fillMaxSize()
            .background(Tokens.BgCanvas)
            .focusRequester(requester)
            .onFocusChanged { if (it.isFocused) memory.focusedId = MULTIVIEW_SURFACE_ID }
            .focusable()
            .onKeyEvent { e ->
                if (pickerOpen) {
                    if (e.key == Key.Back) {
                        if (e.type == KeyEventType.KeyUp) closePicker()
                        return@onKeyEvent true
                    }
                    return@onKeyEvent false
                }
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                when (e.key) {
                    Key.DirectionLeft -> { state.switchAudio(MultiViewPane.LEFT); true }
                    Key.DirectionRight -> { state.switchAudio(MultiViewPane.RIGHT); true }
                    Key.DirectionUp, Key.ChannelUp -> { state.zapActive(pickerChannels, forward = true); true }
                    Key.DirectionDown, Key.ChannelDown -> { state.zapActive(pickerChannels, forward = false); true }
                    Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.Menu -> { pickerOpen = true; true }
                    Key.S -> { state.swapPanes(); true }
                    else -> false
                }
            },
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = Spacing.SafeHorizontal, vertical = Spacing.SafeVertical),
            verticalArrangement = Arrangement.spacedBy(Spacing.S2),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Multi-view (2-up)", style = Tokens.TitleMedium, color = Tokens.TextPrimary)
                Text(
                    "Left / Right: switch audio  ·  Up / Down: zap  ·  Select / Menu: pick channel",
                    style = Tokens.Body,
                    color = Tokens.TextSecondary,
                )
            }

            Row(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(Spacing.S2),
            ) {
                MultiViewPaneBox(
                    pane = MultiViewPane.LEFT,
                    channel = state.leftChannel,
                    player = leftPlayer,
                    audioActive = state.activeAudio == MultiViewPane.LEFT,
                    error = leftError,
                    paneTag = MULTIVIEW_PANE_LEFT_TAG,
                    audioTag = MULTIVIEW_AUDIO_LEFT_TAG,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                MultiViewPaneBox(
                    pane = MultiViewPane.RIGHT,
                    channel = state.rightChannel,
                    player = rightPlayer,
                    audioActive = state.activeAudio == MultiViewPane.RIGHT,
                    error = rightError,
                    paneTag = MULTIVIEW_PANE_RIGHT_TAG,
                    audioTag = MULTIVIEW_AUDIO_RIGHT_TAG,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
            }
        }

        if (pickerOpen) {
            MultiViewChannelPicker(
                pane = state.activeAudio,
                channels = pickerChannels,
                currentChannelId = state.channelFor(state.activeAudio)?.id,
                memory = memory,
                onPick = { picked ->
                    state.setChannel(state.activeAudio, picked)
                    closePicker()
                },
                onSwap = if (state.rightChannel != null) ({ state.swapPanes(); closePicker() }) else null,
                onClose = ::closePicker,
            )
        }
    }
}

@Composable
private fun MultiViewPaneBox(
    pane: MultiViewPane,
    channel: LiveChannel?,
    player: ExoPlayer,
    audioActive: Boolean,
    error: String?,
    paneTag: String,
    audioTag: String,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(Radii.Md)
    val borderColor = if (audioActive) Tokens.AccentPrimary else Tokens.Surface3
    val borderWidth = if (audioActive) 3.dp else 1.dp

    Box(
        modifier
            .testTag(paneTag)
            .clip(shape)
            .background(Tokens.Surface1)
            .border(BorderStroke(borderWidth, borderColor), shape),
    ) {
        if (channel != null) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        keepScreenOn = true
                        isFocusable = false
                        isFocusableInTouchMode = false
                        layoutParams = ViewGroup.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT,
                        )
                        this.player = player
                    }
                },
            )
        }

        // Top overlay bar: pane title + AUDIO / MUTED badge.
        Row(
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .background(Tokens.BgCanvas.copy(alpha = 0.78f))
                .padding(horizontal = Spacing.S2, vertical = Spacing.S1),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            val label = channel?.let {
                val parsed = ChannelNames.parse(PortalText.decodeEntities(it.name))
                if (it.number.isNotBlank()) "${it.number}  ${parsed.display}" else parsed.display
            } ?: "${if (pane == MultiViewPane.LEFT) "Left" else "Right"} pane · Empty"
            Text(
                text = label,
                style = Tokens.BodyLarge,
                color = Tokens.TextPrimary,
                maxLines = 1,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = if (audioActive) "AUDIO" else "MUTED",
                style = Tokens.Mono,
                color = if (audioActive) Tokens.AccentPrimary else Tokens.TextSecondary,
                modifier = Modifier
                    .testTag(audioTag)
                    .background(Tokens.Surface2, RoundedCornerShape(Radii.Sm))
                    .padding(horizontal = Spacing.S1, vertical = 2.dp),
            )
        }

        if (channel == null) {
            Text(
                text = "Select this pane and press OK or Menu to choose a channel",
                style = Tokens.Body,
                color = Tokens.TextSecondary,
                modifier = Modifier.align(Alignment.Center).padding(Spacing.S3),
            )
        } else if (error != null) {
            Text(
                text = error,
                style = Tokens.BodyLarge,
                color = Tokens.StatusError,
                modifier = Modifier
                    .align(Alignment.Center)
                    .background(Tokens.BgCanvas.copy(alpha = 0.85f))
                    .padding(Spacing.S2),
            )
        }
    }
}

@Composable
private fun MultiViewChannelPicker(
    pane: MultiViewPane,
    channels: List<LiveChannel>,
    currentChannelId: String?,
    memory: FocusMemory,
    onPick: (LiveChannel) -> Unit,
    onSwap: (() -> Unit)?,
    onClose: () -> Unit,
) {
    LaunchedEffect(Unit) {
        withFrameNanos { }
        val activeIdx = channels.indexOfFirst { it.id == currentChannelId }.takeIf { it >= 0 }
        memory.tryFocusFirst(activeIdx?.let(::pickerRowId), pickerRowId(0), MULTIVIEW_PICKER_CLOSE_ID)
    }

    val shape = RoundedCornerShape(Radii.Lg)
    Box(
        modifier = Modifier
            .testTag(MULTIVIEW_PICKER_TAG)
            .fillMaxSize()
            .background(Tokens.BgCanvas.copy(alpha = 0.72f))
            .trapFocus()
            .onPreviewKeyEvent { e ->
                if (e.key == Key.Back) {
                    if (e.type == KeyEventType.KeyUp) onClose()
                    true
                } else {
                    false
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .width(680.dp)
                .height(640.dp)
                .background(Tokens.Surface1, shape)
                .border(BorderStroke(2.dp, Tokens.Surface3), shape)
                .padding(Spacing.S3),
            verticalArrangement = Arrangement.spacedBy(Spacing.S2),
        ) {
            Text(
                text = "Choose channel for ${if (pane == MultiViewPane.LEFT) "Left" else "Right"} pane",
                style = Tokens.TitleMedium,
                color = Tokens.TextPrimary,
            )
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Spacing.S1),
            ) {
                itemsIndexed(channels, key = { idx, c -> "${c.id}-$idx" }) { index, channel ->
                    val selected = channel.id == currentChannelId
                    OsFocusable(
                        id = pickerRowId(index),
                        memory = memory,
                        variant = FocusVariant.ROW,
                        modifier = Modifier.fillMaxWidth(),
                        onSelect = { onPick(channel) },
                    ) { _ ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.S2, vertical = Spacing.S1 + 2.dp),
                            horizontalArrangement = Arrangement.spacedBy(Spacing.S2),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = if (selected) "✔" else " ",
                                style = Tokens.BodyLarge,
                                color = Tokens.AccentPrimary,
                                modifier = Modifier.width(32.dp),
                            )
                            if (channel.number.isNotBlank()) {
                                Text(
                                    text = channel.number,
                                    style = Tokens.Mono,
                                    color = Tokens.TextSecondary,
                                    modifier = Modifier.width(84.dp),
                                )
                            }
                            Text(
                                text = PortalText.decodeEntities(channel.name),
                                style = Tokens.BodyLarge,
                                color = if (selected) Tokens.AccentPrimary else Tokens.TextPrimary,
                                maxLines = 1,
                                modifier = Modifier.weight(1f),
                            )
                        }
                    }
                }
                if (channels.isEmpty()) {
                    item {
                        Text("No channels available", style = Tokens.Body, color = Tokens.TextSecondary)
                    }
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(Spacing.S2)) {
                onSwap?.let { swap ->
                    OsFocusable(
                        id = "multiview-picker-swap",
                        memory = memory,
                        variant = FocusVariant.BUTTON,
                        onSelect = swap,
                    ) { _ ->
                        Text(
                            text = "Swap panes",
                            style = Tokens.BodyLarge,
                            color = Tokens.TextPrimary,
                            modifier = Modifier.padding(horizontal = Spacing.S3, vertical = Spacing.S1),
                        )
                    }
                }
                OsFocusable(
                    id = MULTIVIEW_PICKER_CLOSE_ID,
                    memory = memory,
                    variant = FocusVariant.BUTTON,
                    onSelect = onClose,
                ) { _ ->
                    Text(
                        text = "Close",
                        style = Tokens.BodyLarge,
                        color = Tokens.TextPrimary,
                        modifier = Modifier.padding(horizontal = Spacing.S3, vertical = Spacing.S1),
                    )
                }
            }
        }
    }
}
