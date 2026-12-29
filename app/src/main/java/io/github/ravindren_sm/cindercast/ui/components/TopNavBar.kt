package io.github.ravindren_sm.cindercast.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.WeatherSnapshot
import io.github.ravindren_sm.cindercast.nav.Route
import io.github.ravindren_sm.cindercast.nav.tabFocusId
import io.github.ravindren_sm.cindercast.profiles.ProfileInfo
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.keepHorizontalFocus
import io.github.ravindren_sm.cindercast.ui.screens.PROFILE_COLORS
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens

/**
 * Top tab bar: Home, Live TV, TV Guide, Movies, Shows, Search, Favorites, Settings.
 * The active tab has an accent underline. Each tab's focus ID is [tabFocusId], which is also what
 * the back stack restores after a tab switch.
 */
@Composable
fun TopNavBar(
    activeTab: Route?,
    memory: FocusMemory,
    onSelectTab: (Route) -> Unit,
    modifier: Modifier = Modifier,
    tabs: List<Route> = Route.TABS,
    weather: WeatherSnapshot? = null,
    showClockWeather: Boolean = true,
    profile: ProfileInfo? = null,
    onSwitchProfile: (() -> Unit)? = null,
) {
    Row(
        modifier
            .fillMaxWidth()
            // Up from the page lands on the current tab, not on whichever tab sits nearest above the focused element
            // (the first Home tile is under Live TV, the top Settings row is centred under Favorites). Left and Right
            // stop at the ends of the bar.
            .keepHorizontalFocus(memory, activeTab?.let(::tabFocusId))
            // Each tab has S2 of inner padding, so shrink the bar's margin by that much to line the
            // tab text up with the page content at the safe-area edge.
            .padding(horizontal = Spacing.SafeHorizontal - Spacing.S2, vertical = Spacing.S2),
        horizontalArrangement = Arrangement.spacedBy(Spacing.S1),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (profile != null) {
            val avatarColor = PROFILE_COLORS[profile.colorIndex.mod(PROFILE_COLORS.size)]
            val initial = profile.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
            Column(
                modifier = Modifier.padding(end = Spacing.S2),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                horizontalAlignment = Alignment.Start,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.S1),
                ) {
                    Box(
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(avatarColor),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = initial,
                            style = Tokens.Body.copy(fontSize = 15.sp, lineHeight = 15.sp, fontWeight = FontWeight.Bold),
                            color = Tokens.TextPrimary,
                            maxLines = 1,
                        )
                    }
                    Text(
                        text = profile.name,
                        style = Tokens.Body,
                        color = Tokens.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (onSwitchProfile != null) {
                    OsFocusable(
                        id = NAV_SWITCH_PROFILE_ID,
                        memory = memory,
                        variant = FocusVariant.BUTTON,
                        onSelect = onSwitchProfile,
                    ) { focused ->
                        Text(
                            text = "Switch profile",
                            style = Tokens.Body.copy(fontSize = 18.sp, lineHeight = 20.sp),
                            color = if (focused) Tokens.TextPrimary else Tokens.TextSecondary,
                            maxLines = 1,
                            softWrap = false,
                            modifier = Modifier.padding(horizontal = Spacing.S1, vertical = 2.dp),
                        )
                    }
                }
            }
        }
        tabs.forEach { tab ->
            OsFocusable(
                id = tabFocusId(tab),
                memory = memory,
                variant = FocusVariant.TAB,
                onSelect = { onSelectTab(tab) },
            ) { focused ->
                Column(Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1)) {
                    Text(
                        tab.label,
                        style = MaterialTheme.typography.titleMedium,
                        color = if (focused || tab == activeTab) Tokens.TextPrimary else Tokens.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                    // Active-tab underline (accent), reserved space when inactive so tabs do not jump.
                    Box(
                        Modifier
                            .padding(top = 4.dp)
                            .height(3.dp)
                            .width(if (tab == activeTab) 48.dp else 0.dp)
                            .background(Tokens.AccentPrimary),
                    )
                }
            }
        }
        Spacer(Modifier.weight(1f))
        LogoMark(Modifier.padding(end = Spacing.S3))
        if (showClockWeather) {
            if (weather != null) {
                Row(
                    modifier = Modifier.padding(end = Spacing.S3),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.S1),
                ) {
                    OsWeatherIcon(weather.condition, tint = Tokens.TextSecondary, accentTint = Tokens.AccentPrimary, size = 24.dp, animate = false)
                    Text(weather.tempLabel, style = Tokens.BodyLarge, color = Tokens.TextSecondary, maxLines = 1, softWrap = false)
                }
            }
            Clock()
        }
    }
}

/** The time of day, refreshed on the minute. Uses the device's own 12 or 24 hour setting. */
@Composable
private fun Clock() {
    val context = androidx.compose.ui.platform.LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(60_000 - now % 60_000) } }
    val text = remember(now) { android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(now)) }
    Text(text, style = Tokens.BodyLarge, color = Tokens.TextSecondary, modifier = Modifier.padding(end = Spacing.S2))
}
