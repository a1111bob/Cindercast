package io.github.ravindren_sm.cindercast.ui.components

import io.github.ravindren_sm.cindercast.data.LiveRejoin
import android.view.ViewGroup
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.LiveMiniPlayerController
import io.github.ravindren_sm.cindercast.provider.PortalText
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.focusLayer
import io.github.ravindren_sm.cindercast.ui.theme.Radii
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens

const val MINI_PLAYER_BOX_TAG = "corner-mini-player"
const val MINI_PLAYER_EXPAND_ID = "mini-player-expand"
const val MINI_PLAYER_CLOSE_ID = "mini-player-close"

/**
 * 16:9 corner mini-player overlay (`352.dp x 198.dp`) displaying the running live stream from
 * [LiveMiniPlayerController] while browsing Live TV or TV Guide.
 *
 * Focus isolation: [Full screen] and [Close] live inside a [focusGroup] that rejects geometric
 * D-pad moves (`Up`/`Down`/`Left`/`Right`/`Next`/`Previous`) from outside so browsing the nav bar,
 * channel list, or guide grid never accidentally lands inside the corner overlay. Callers enter it
 * explicitly via `memory.tryFocus(MINI_PLAYER_EXPAND_ID)`, and `Back` or `Left` on the first button
 * returns focus via [onExitFocus].
 */
@OptIn(UnstableApi::class)
@Composable
fun CornerMiniPlayer(
    controller: LiveMiniPlayerController,
    memory: FocusMemory,
    onExpand: () -> Unit,
    onClose: () -> Unit = { controller.stop() },
    onExitFocus: (() -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val channel = controller.activeChannel ?: return
    val shape = RoundedCornerShape(Radii.Md)
    var playerViewRef by remember { mutableStateOf<PlayerView?>(null) }
    var groupHasFocus by remember { mutableStateOf(false) }

    DisposableEffect(controller.player) {
        val rejoin = controller.player?.let { p -> LiveRejoin(p).also(p::addListener) }
        onDispose { rejoin?.stop() }
    }

    DisposableEffect(Unit) {
        onDispose {
            // Detach view without releasing controller.player (controller owns the player lifecycle).
            playerViewRef?.player = null
            playerViewRef = null
        }
    }

    Box(
        modifier
            .testTag(MINI_PLAYER_BOX_TAG)
            .size(width = 352.dp, height = 198.dp)
            .clip(shape)
            .background(Tokens.Surface1)
            .border(BorderStroke(2.dp, Tokens.AccentPrimary), shape),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    keepScreenOn = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT,
                    )
                    player = controller.player
                    playerViewRef = this
                }
            },
            update = { view ->
                if (view.player !== controller.player) {
                    view.player = controller.player
                }
            },
        )

        // Top channel label over subtle scrim.
        val title = buildString {
            if (channel.number.isNotBlank()) {
                append(channel.number)
                append(" ")
            }
            append(PortalText.decodeEntities(channel.name))
        }
        Text(
            text = title,
            style = Tokens.Body,
            color = Tokens.TextPrimary,
            maxLines = 1,
            modifier = Modifier
                .align(Alignment.TopStart)
                .fillMaxWidth()
                .background(Tokens.BgCanvas.copy(alpha = 0.72f))
                .padding(horizontal = Spacing.S1, vertical = 4.dp),
        )

        // Explicit-entry focusGroup for Full screen and Close actions.
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Tokens.BgCanvas.copy(alpha = 0.80f))
                .padding(horizontal = Spacing.S1, vertical = 6.dp)
                .focusLayer()
                .onFocusChanged { groupHasFocus = it.hasFocus }
                .focusProperties {
                    onEnter = {
                        val d = requestedFocusDirection
                        if (!groupHasFocus && (
                                d == FocusDirection.Up ||
                                    d == FocusDirection.Down ||
                                    d == FocusDirection.Left ||
                                    d == FocusDirection.Right ||
                                    d == FocusDirection.Next ||
                                    d == FocusDirection.Previous
                                )
                        ) {
                            cancelFocusChange()
                        }
                    }
                }
                .onPreviewKeyEvent { e ->
                    when {
                        e.key == Key.DirectionLeft && memory.focusedId == MINI_PLAYER_EXPAND_ID && onExitFocus != null -> {
                            if (e.type == KeyEventType.KeyDown) onExitFocus()
                            true
                        }
                        else -> false
                    }
                }
                .focusGroup(),
            horizontalArrangement = Arrangement.spacedBy(Spacing.S1, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OsFocusable(
                id = MINI_PLAYER_EXPAND_ID,
                memory = memory,
                variant = FocusVariant.BUTTON,
                onSelect = onExpand,
            ) { _ ->
                Text(
                    text = "Full screen",
                    style = Tokens.Body,
                    color = Tokens.TextPrimary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
            OsFocusable(
                id = MINI_PLAYER_CLOSE_ID,
                memory = memory,
                variant = FocusVariant.BUTTON,
                onSelect = onClose,
            ) { _ ->
                Text(
                    text = "Close",
                    style = Tokens.Body,
                    color = Tokens.TextPrimary,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}
