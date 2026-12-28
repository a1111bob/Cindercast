package io.github.ravindren_sm.cindercast.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.zIndex
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.layout.LocalPinnableContainer
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.neverSkipARow
import io.github.ravindren_sm.cindercast.ui.theme.FocusStyle
import io.github.ravindren_sm.cindercast.ui.theme.Radii
import io.github.ravindren_sm.cindercast.ui.theme.Tokens

/** Visual treatment when focused (variants from the prototype's TvFocusable). */
enum class FocusVariant { CARD, ROW, BUTTON, TAB }

private val FocusEaseOut = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)
private val FocusScaleSpec = tween<Float>(120, easing = FocusEaseOut)
private val TabShape: Shape = RoundedCornerShape(Radii.Sm)
private val DefaultShape: Shape = RoundedCornerShape(Radii.Md)

/**
 * The one focusable building block. Gives every element the same focus behavior:
 * - a stable [id] registered in [memory] so Back can restore focus to exactly this element;
 * - a 3 dp high-contrast ring (and, for cards, a slight scale-up) when focused;
 * - Enter / D-pad center runs [onSelect] (clickable handles the TV remote's select key).
 *
 * [content] receives whether the element is focused, so callers can restyle their content.
 */
@Composable
fun OsFocusable(
    id: String,
    memory: FocusMemory,
    modifier: Modifier = Modifier,
    variant: FocusVariant = FocusVariant.CARD,
    onSelect: () -> Unit = {},
    /** For composites (such as a text field with two modes) that register one requester for several nodes. */
    ownedRequester: FocusRequester? = null,
    /** Told whenever this element gains or loses focus (for a screen that shows something about the focused row). */
    onFocusChange: (Boolean) -> Unit = {},
    content: @Composable (focused: Boolean) -> Unit,
) {
    var focused by remember { mutableStateOf(false) }
    val requester = ownedRequester ?: remember(id) { memory.requesterFor(id) }
    if (ownedRequester == null) DisposableEffect(id) { memory.retain(id, requester); onDispose { memory.release(id) } }

    val inLazyList = LocalPinnableContainer.current != null   // set by lazy lists around each of their items
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val usesScaleAnimation = variant == FocusVariant.CARD || pressed
    val targetScale = when {
        pressed -> 0.97f
        focused && variant == FocusVariant.CARD -> FocusStyle.CardScale
        else -> 1f
    }
    // Read animated scale inside graphicsLayer (draw phase) so focus transitions cause zero recompositions of content.
    val scaleState = if (usesScaleAnimation) {
        animateFloatAsState(targetScale, animationSpec = FocusScaleSpec, label = "focusScale")
    } else null
    val shape = if (variant == FocusVariant.TAB) TabShape else DefaultShape
    val focusRingColor = Tokens.FocusRing
    val focusRingStroke = remember(focusRingColor) { BorderStroke(FocusStyle.RingWidth, focusRingColor) }
    // Subtle hairline edge on resting cards creates clean tvOS-style separation on dark canvases (API 25+ friendly).
    val restingCardStroke = remember { BorderStroke(1.dp, Color.White.copy(alpha = 0.06f)) }
    val background = when {
        focused -> Tokens.Surface3
        variant == FocusVariant.ROW || variant == FocusVariant.CARD -> Tokens.Surface1
        else -> Color.Transparent
    }

    Box(
        modifier
            .testTag(id)                       // exposed as a resource id (see MainActivity) so UI tests and the TV crawler see stable ids
            .neverSkipARow(id, memory, inLazyList)
            .focusRequester(requester)
            .onFocusChanged { state ->
                if (focused != state.isFocused) {
                    focused = state.isFocused
                    onFocusChange(state.isFocused)
                }
                if (state.isFocused) memory.focusedId = id
            }
            .zIndex(if (focused) 1f else 0f)   // drawn above its neighbours while scaled up, so they do not cover its edges
            .then(
                if (scaleState != null) {
                    Modifier.graphicsLayer {
                        val s = scaleState.value
                        scaleX = s
                        scaleY = s
                    }
                } else Modifier,
            )
            .background(background, shape)
            .then(
                when {
                    focused -> Modifier.border(focusRingStroke, shape)
                    variant == FocusVariant.CARD -> Modifier.border(restingCardStroke, shape)
                    else -> Modifier
                },
            )
            .clickable(interactionSource = interactionSource, indication = null, role = if (variant == FocusVariant.TAB) Role.Tab else Role.Button, onClick = onSelect),
    ) { content(focused) }
}
