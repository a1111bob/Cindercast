package io.github.ravindren_sm.cindercast.ui.components

import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.ClockWeatherPlacement
import io.github.ravindren_sm.cindercast.data.NavLayout
import io.github.ravindren_sm.cindercast.data.WeatherSnapshot
import io.github.ravindren_sm.cindercast.nav.Route
import io.github.ravindren_sm.cindercast.nav.tabFocusId
import io.github.ravindren_sm.cindercast.profiles.ProfileInfo
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.screens.PROFILE_COLORS
import io.github.ravindren_sm.cindercast.ui.theme.Radii
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import kotlinx.coroutines.delay

const val LEFT_NAV_RAIL_TAG = "left-nav-rail"
const val NAV_SWITCH_PROFILE_ID = "nav-switch-profile"

private val RailEasing = CubicBezierEasing(0.23f, 1f, 0.32f, 1f)

/**
 * Vertical left navigation rail built for high-mounted living-room TVs: large 30 dp icons sit at
 * seated eye level instead of along the ceiling edge. Auto-expands on focus (Option A / C) or stays
 * permanently expanded (Option B). Focus IDs reuse [tabFocusId] so NavStack and tests stay unchanged.
 */
@Composable
fun LeftNavRail(
    activeTab: Route?,
    layout: NavLayout,
    clockWeatherPlacement: ClockWeatherPlacement,
    weather: WeatherSnapshot?,
    memory: FocusMemory,
    onSelectTab: (Route) -> Unit,
    modifier: Modifier = Modifier,
    tabs: List<Route> = Route.TABS,
    onExpandedChange: (Boolean) -> Unit = {},
    profile: ProfileInfo? = null,
    onSwitchProfile: (() -> Unit)? = null,
) {
    var railHasFocus by remember { mutableStateOf(false) }
    val expanded = layout == NavLayout.LEFT_RAIL_EXPANDED || railHasFocus
    LaunchedEffect(expanded) { onExpandedChange(expanded) }
    val railWidth by animateDpAsState(
        targetValue = if (expanded) 316.dp else 108.dp,
        animationSpec = tween(durationMillis = 180, easing = RailEasing),
        label = "railWidth",
    )
    val topWeight = if (layout == NavLayout.LEFT_RAIL_MANTLE) 1.4f else 1f
    val bottomWeight = if (layout == NavLayout.LEFT_RAIL_MANTLE) 0.6f else 1f

    Column(
        modifier = modifier
            .testTag(LEFT_NAV_RAIL_TAG)
            .width(railWidth)
            .fillMaxHeight()
            .background(Tokens.Surface1.copy(alpha = 0.94f))
            // Subtle right-edge hairline gives the rail calm glass separation without API 31+ blur cost.
            .drawBehind {
                drawLine(
                    color = Color.White.copy(alpha = 0.08f),
                    start = Offset(size.width, 0f),
                    end = Offset(size.width, size.height),
                    strokeWidth = 1f,
                )
            }
            .clipToBounds()
            .onFocusChanged { railHasFocus = it.hasFocus }
            .focusProperties {
                onEnter = {
                    if (requestedFocusDirection == FocusDirection.Left) {
                        activeTab?.let { memory.tryFocus(tabFocusId(it)) }
                    }
                }
                onExit = {
                    if (requestedFocusDirection == FocusDirection.Up ||
                        requestedFocusDirection == FocusDirection.Down ||
                        requestedFocusDirection == FocusDirection.Left
                    ) {
                        cancelFocusChange()
                    }
                }
            }
            .focusGroup()
            .padding(horizontal = Spacing.S2, vertical = Spacing.SafeVertical),
        horizontalAlignment = if (expanded) Alignment.Start else Alignment.CenterHorizontally,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = if (expanded) Spacing.S1 else 0.dp),
            contentAlignment = if (expanded) Alignment.CenterStart else Alignment.Center,
        ) {
            LogoMark(size = 44.dp, withName = expanded)
        }

        if (profile != null) {
            Spacer(Modifier.height(Spacing.S2))
            ProfileRailBlock(
                profile = profile,
                expanded = expanded,
                memory = memory,
                onSwitchProfile = onSwitchProfile,
            )
        }

        Spacer(Modifier.weight(topWeight))

        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalAlignment = if (expanded) Alignment.Start else Alignment.CenterHorizontally,
        ) {
            tabs.forEach { tab ->
                val isActive = tab == activeTab
                OsFocusable(
                    id = tabFocusId(tab),
                    memory = memory,
                    variant = FocusVariant.TAB,
                    onSelect = { onSelectTab(tab) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = tab.label },
                ) { focused ->
                    val pillBg = if (isActive && !focused) Tokens.Surface2.copy(alpha = 0.85f) else Color.Transparent
                    val iconTint = when {
                        isActive -> Tokens.AccentPrimary
                        focused -> Tokens.TextPrimary
                        else -> Tokens.TextSecondary
                    }
                    val labelColor = if (focused || isActive) Tokens.TextPrimary else Tokens.TextSecondary
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(66.dp)
                            .background(pillBg, RoundedCornerShape(Radii.Sm))
                            .padding(horizontal = if (expanded) Spacing.S2 else 0.dp),
                        horizontalArrangement = if (expanded) Arrangement.spacedBy(Spacing.S2) else Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OsNavIcon(route = tab, tint = iconTint, size = 38.dp, filled = isActive)
                        if (expanded) {
                            Text(
                                text = tab.label,
                                style = Tokens.TitleMedium,
                                color = labelColor,
                                maxLines = 1,
                                softWrap = false,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.weight(bottomWeight))

        if (clockWeatherPlacement == ClockWeatherPlacement.RAIL_BOTTOM) {
            ClockWeatherRailFooter(weather = weather, expanded = expanded)
        }
    }
}

@Composable
private fun ProfileRailBlock(
    profile: ProfileInfo,
    expanded: Boolean,
    memory: FocusMemory,
    onSwitchProfile: (() -> Unit)?,
) {
    val avatarColor = PROFILE_COLORS[profile.colorIndex.mod(PROFILE_COLORS.size)]
    val initial = profile.name.trim().firstOrNull()?.uppercaseChar()?.toString() ?: "?"
    if (expanded) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.S1),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.S1),
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(avatarColor),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = initial,
                        style = Tokens.Body.copy(fontSize = 18.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold),
                        color = Tokens.TextPrimary,
                        maxLines = 1,
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = profile.name,
                        style = Tokens.BodyLarge,
                        color = Tokens.TextPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (profile.isKids) {
                        Text(
                            text = "Kids",
                            style = Tokens.Body.copy(fontSize = 18.sp, lineHeight = 20.sp),
                            color = Tokens.TextSecondary,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (onSwitchProfile != null) {
                OsFocusable(
                    id = NAV_SWITCH_PROFILE_ID,
                    memory = memory,
                    variant = FocusVariant.BUTTON,
                    onSelect = onSwitchProfile,
                    modifier = Modifier.fillMaxWidth(),
                ) { focused ->
                    Text(
                        text = "Switch profile",
                        style = Tokens.Body.copy(fontSize = 20.sp, lineHeight = 24.sp),
                        color = if (focused) Tokens.TextPrimary else Tokens.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = Spacing.S2, vertical = 6.dp),
                    )
                }
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(avatarColor),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = initial,
                    style = Tokens.Body.copy(fontSize = 18.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold),
                    color = Tokens.TextPrimary,
                    maxLines = 1,
                )
            }
            Text(
                text = profile.name,
                style = Tokens.Body.copy(fontSize = 16.sp, lineHeight = 20.sp),
                color = Tokens.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (onSwitchProfile != null) {
                OsFocusable(
                    id = NAV_SWITCH_PROFILE_ID,
                    memory = memory,
                    variant = FocusVariant.BUTTON,
                    onSelect = onSwitchProfile,
                ) { focused ->
                    Text(
                        text = "Switch",
                        style = Tokens.Body.copy(fontSize = 15.sp, lineHeight = 18.sp),
                        color = if (focused) Tokens.TextPrimary else Tokens.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ClockWeatherRailFooter(weather: WeatherSnapshot?, expanded: Boolean) {
    val timeText = rememberFormattedTime()
    if (expanded) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.S1),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(timeText, style = Tokens.BodyLarge.copy(fontFeatureSettings = "tnum"), color = Tokens.TextPrimary, maxLines = 1, softWrap = false)
            if (weather != null) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.S1),
                ) {
                    OsWeatherIcon(weather.condition, tint = Tokens.TextSecondary, accentTint = Tokens.AccentPrimary, size = 28.dp, animate = false)
                    Text(
                        weather.tempLabel,
                        style = Tokens.Body.copy(fontFeatureSettings = "tnum"),
                        color = Tokens.TextPrimary,
                        maxLines = 1,
                        softWrap = false,
                    )
                    Text(
                        weather.conditionLabel,
                        style = Tokens.Body,
                        color = Tokens.TextSecondary,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    } else {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            if (weather != null) {
                OsWeatherIcon(weather.condition, tint = Tokens.TextSecondary, accentTint = Tokens.AccentPrimary, size = 24.dp, animate = false)
                Text(weather.tempLabel, style = Tokens.Body.copy(fontFeatureSettings = "tnum"), color = Tokens.TextPrimary, maxLines = 1, softWrap = false)
            }
            Text(timeText.substringBefore(" "), style = Tokens.Body.copy(fontFeatureSettings = "tnum"), color = Tokens.TextSecondary, maxLines = 1, softWrap = false)
        }
    }
}

/** Quiet, non-focusable weather and clock cluster for the top-right edge (Option A). */
@Composable
fun ClockWeatherTopRight(weather: WeatherSnapshot?, modifier: Modifier = Modifier) {
    val timeText = rememberFormattedTime()
    Row(
        modifier = modifier
            .background(Tokens.BgCanvas.copy(alpha = 0.76f), RoundedCornerShape(Radii.Md))
            .border(BorderStroke(1.dp, Color.White.copy(alpha = 0.08f)), RoundedCornerShape(Radii.Md))
            .padding(horizontal = Spacing.S2, vertical = Spacing.S1),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.S3),
    ) {
        if (weather != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.S1),
            ) {
                OsWeatherIcon(weather.condition, tint = Tokens.TextSecondary, accentTint = Tokens.AccentPrimary, size = 26.dp, animate = false)
                Text(
                    "${weather.tempLabel}  ${weather.conditionLabel}",
                    style = Tokens.Body,
                    color = Tokens.TextPrimary,
                    maxLines = 1,
                    softWrap = false,
                )
            }
        }
        Text(timeText, style = Tokens.BodyLarge, color = Tokens.TextSecondary, maxLines = 1, softWrap = false)
    }
}

@Composable
internal fun rememberFormattedTime(): String {
    val context = LocalContext.current
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(60_000L - now % 60_000L)
        }
    }
    return remember(now) { android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(now)) }
}
