package io.github.ravindren_sm.cindercast.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.WeatherSnapshot
import io.github.ravindren_sm.cindercast.ui.theme.Radii
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

const val AMBIENT_IDLE_TAG = "ambient-idle-overlay"

/**
 * Calm living-room idle weather and clock screen shown on Home after inactivity.
 * Gentle weather icon animation runs ONLY here (never behind scrolling lists or video).
 * Any remote key dismisses it immediately.
 */
@Composable
fun AmbientIdleOverlay(
    weather: WeatherSnapshot?,
    liveHint: String?,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(60_000L - nowMs % 60_000L)
        }
    }
    val timeText = remember(nowMs) { android.text.format.DateFormat.getTimeFormat(context).format(Date(nowMs)) }
    val dateText = remember(nowMs) { SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(Date(nowMs)) }

    Box(
        modifier = modifier
            .testTag(AMBIENT_IDLE_TAG)
            .fillMaxSize()
            .background(Color(0xFF0E0D0C))
            .padding(horizontal = 96.dp, vertical = 64.dp),
    ) {
        LogoMark(
            modifier = Modifier.align(Alignment.TopStart),
            size = 28.dp,
            withName = true,
        )

        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(96.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(Spacing.S1)) {
                Text(
                    text = timeText,
                    style = Tokens.Display.copy(fontSize = 84.sp, lineHeight = 92.sp, fontWeight = FontWeight.Normal, fontFeatureSettings = "tnum"),
                    color = Tokens.TextPrimary,
                    maxLines = 1,
                )
                Text(
                    text = dateText,
                    style = Tokens.TitleMedium,
                    color = Tokens.TextSecondary,
                    maxLines = 1,
                )
            }

            if (weather != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.S3),
                ) {
                    OsWeatherIcon(
                        condition = weather.condition,
                        tint = Tokens.TextSecondary,
                        accentTint = Tokens.AccentPrimary,
                        size = 84.dp,
                        animate = true,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = weather.tempLabel,
                            style = Tokens.Display.copy(fontSize = 72.sp, lineHeight = 80.sp, fontWeight = FontWeight.Normal),
                            color = Tokens.TextPrimary,
                            maxLines = 1,
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(Spacing.S2),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = weather.conditionLabel,
                                style = Tokens.BodyLarge,
                                color = Tokens.TextSecondary,
                                maxLines = 1,
                            )
                            Text(
                                text = "Feels like ${weather.feelsLike}°",
                                style = Tokens.BodyLarge.copy(fontFeatureSettings = "tnum"),
                                color = Tokens.TextSecondary.copy(alpha = 0.8f),
                                maxLines = 1,
                            )
                        }
                        if (weather.locationLabel.isNotBlank()) {
                            Text(
                                text = weather.locationLabel,
                                style = Tokens.Body,
                                color = Tokens.TextSecondary.copy(alpha = 0.8f),
                                maxLines = 1,
                            )
                        }
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(Spacing.S1)) {
                    Text(
                        text = "Live weather ready",
                        style = Tokens.TitleMedium,
                        color = Tokens.TextPrimary,
                    )
                    Text(
                        text = "Set city in Settings → Appearance for live weather",
                        style = Tokens.Body,
                        color = Tokens.TextSecondary,
                    )
                }
            }
        }

        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .background(Tokens.Surface1.copy(alpha = 0.85f), RoundedCornerShape(Radii.Lg))
                .padding(horizontal = Spacing.S4, vertical = Spacing.S2),
            horizontalArrangement = Arrangement.spacedBy(Spacing.S3),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (!liveHint.isNullOrBlank()) {
                Text(liveHint, style = Tokens.Body, color = Tokens.TextPrimary, maxLines = 1)
            }
            Text("Press any key to browse", style = Tokens.Body, color = Tokens.TextSecondary, maxLines = 1)
        }
    }
}
