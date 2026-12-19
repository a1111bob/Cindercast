package io.github.ravindren_sm.openstream.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.openstream.data.SleepTimerController
import io.github.ravindren_sm.openstream.data.SleepTimerPreset
import io.github.ravindren_sm.openstream.ui.focus.FocusMemory
import io.github.ravindren_sm.openstream.ui.focus.trapFocus
import io.github.ravindren_sm.openstream.ui.theme.Radii
import io.github.ravindren_sm.openstream.ui.theme.Spacing
import io.github.ravindren_sm.openstream.ui.theme.Tokens

fun sleepTimerRowId(preset: SleepTimerPreset): String = "sleep-${preset.name.lowercase()}"
const val SLEEP_TIMER_CLOSE_ID = "sleep-close"
const val SLEEP_TIMER_OVERLAY_TAG = "sleep-timer-overlay"

/**
 * Quick overlay toggle for the 30 / 60 / 90-minute sleep timer shared across Live TV and VOD playback.
 */
@Composable
fun SleepTimerOverlay(
    controller: SleepTimerController,
    memory: FocusMemory,
    onClose: () -> Unit,
    modifier: Modifier = Modifier,
) {
    LaunchedEffect(Unit) {
        withFrameNanos { }
        memory.tryFocusFirst(sleepTimerRowId(controller.preset), SLEEP_TIMER_CLOSE_ID)
    }

    val shape = RoundedCornerShape(Radii.Lg)
    Box(
        modifier
            .testTag(SLEEP_TIMER_OVERLAY_TAG)
            .fillMaxSize()
            .background(Tokens.BgCanvas.copy(alpha = 0.70f))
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
                .width(520.dp)
                .background(Tokens.Surface1, shape)
                .border(BorderStroke(2.dp, Tokens.Surface3), shape)
                .padding(Spacing.S3),
            verticalArrangement = Arrangement.spacedBy(Spacing.S2),
        ) {
            Text("Sleep timer", style = Tokens.TitleMedium, color = Tokens.TextPrimary)
            controller.formatRemaining()?.let { rem ->
                Text(
                    "Playback will stop in $rem",
                    style = Tokens.Body,
                    color = Tokens.AccentPrimary,
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.S1)) {
                for (preset in SleepTimerPreset.entries) {
                    val selected = controller.preset == preset
                    OsFocusable(
                        id = sleepTimerRowId(preset),
                        memory = memory,
                        variant = FocusVariant.ROW,
                        modifier = Modifier.fillMaxWidth(),
                        onSelect = {
                            controller.select(preset)
                            onClose()
                        },
                    ) { _ ->
                        Row(
                            Modifier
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
                            Text(
                                text = preset.label,
                                style = Tokens.BodyLarge,
                                color = if (selected) Tokens.AccentPrimary else Tokens.TextPrimary,
                            )
                        }
                    }
                }
            }
            OsFocusable(
                id = SLEEP_TIMER_CLOSE_ID,
                memory = memory,
                variant = FocusVariant.BUTTON,
                onSelect = onClose,
            ) { _ ->
                Text(
                    text = "Done",
                    style = Tokens.TitleMedium,
                    color = Tokens.TextPrimary,
                    modifier = Modifier.padding(horizontal = Spacing.S4, vertical = Spacing.S1),
                )
            }
        }
    }
}
