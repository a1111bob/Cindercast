package io.github.ravindren_sm.openstream.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.openstream.data.SportsReminderLogic
import io.github.ravindren_sm.openstream.profiles.db.SportsReminderEntity
import io.github.ravindren_sm.openstream.ui.focus.FocusMemory
import io.github.ravindren_sm.openstream.ui.focus.keepHorizontalFocus
import io.github.ravindren_sm.openstream.ui.focus.trapFocus
import io.github.ravindren_sm.openstream.ui.theme.Radii
import io.github.ravindren_sm.openstream.ui.theme.Spacing
import io.github.ravindren_sm.openstream.ui.theme.Tokens

const val REMINDER_SWITCH_ID = "reminder-toast-switch"
const val REMINDER_DISMISS_ID = "reminder-toast-dismiss"

/**
 * Focusable on-screen toast shown when a scheduled sports/programme reminder becomes due.
 * Focus defaults to "Switch" so pressing Select immediately tunes to the channel; "Dismiss" clears it.
 */
@Composable
fun ReminderToastOverlay(
    reminder: SportsReminderEntity?,
    memory: FocusMemory,
    onSwitch: (SportsReminderEntity) -> Unit,
    onDismiss: (SportsReminderEntity) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (reminder == null) return
    BackHandler { onDismiss(reminder) }
    LaunchedEffect(reminder.reminderId) {
        withFrameNanos { }
        memory.tryFocus(REMINDER_SWITCH_ID)
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .trapFocus()
            .padding(horizontal = Spacing.SafeHorizontal, vertical = Spacing.SafeVertical),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Column(
            modifier = Modifier
                .widthIn(min = 640.dp, max = 1040.dp)
                .background(Tokens.Surface1.copy(alpha = 0.96f), RoundedCornerShape(Radii.Lg))
                .border(2.dp, Tokens.AccentPrimary, RoundedCornerShape(Radii.Lg))
                .padding(horizontal = Spacing.S3, vertical = Spacing.S2),
            verticalArrangement = Arrangement.spacedBy(Spacing.S1),
        ) {
            Text(
                SportsReminderLogic.toastMessage(reminder),
                style = Tokens.BodyLarge,
                color = Tokens.TextPrimary,
                maxLines = 2,
            )
            Text(
                SportsReminderLogic.subtitleMessage(reminder),
                style = Tokens.Body,
                color = Tokens.TextSecondary,
                maxLines = 1,
            )
            Row(
                modifier = Modifier.keepHorizontalFocus(memory, REMINDER_SWITCH_ID),
                horizontalArrangement = Arrangement.spacedBy(Spacing.S2),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OsButton(
                    id = REMINDER_SWITCH_ID,
                    memory = memory,
                    text = "Switch",
                    onSelect = { onSwitch(reminder) },
                )
                OsButton(
                    id = REMINDER_DISMISS_ID,
                    memory = memory,
                    text = "Dismiss",
                    onSelect = { onDismiss(reminder) },
                )
            }
        }
    }
}
