package io.github.ravindren_sm.cindercast.ui.screens

import android.content.Context
import android.view.ViewGroup
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaLibraryInfo
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.AppDiagnostics
import io.github.ravindren_sm.cindercast.data.ChannelVersions
import io.github.ravindren_sm.cindercast.data.DiagCategory
import io.github.ravindren_sm.cindercast.data.FreezeAction
import io.github.ravindren_sm.cindercast.data.GuideLoader
import io.github.ravindren_sm.cindercast.data.HistoryRecorder
import io.github.ravindren_sm.cindercast.data.LiveInfo
import io.github.ravindren_sm.cindercast.data.LiveMiniPlayerController
import io.github.ravindren_sm.cindercast.data.LivePlayback
import io.github.ravindren_sm.cindercast.data.LiveShift
import io.github.ravindren_sm.cindercast.data.LiveZapper
import io.github.ravindren_sm.cindercast.data.MiniListWindow
import io.github.ravindren_sm.cindercast.data.NoHistory
import io.github.ravindren_sm.cindercast.data.PagedChannels
import io.github.ravindren_sm.cindercast.data.PlaybackMessages
import io.github.ravindren_sm.cindercast.data.PlaybackRecovery
import io.github.ravindren_sm.cindercast.data.PlayerHooks
import io.github.ravindren_sm.cindercast.data.ReserveHold
import io.github.ravindren_sm.cindercast.data.ResumePolicy
import io.github.ravindren_sm.cindercast.data.SleepTimerController
import io.github.ravindren_sm.cindercast.data.SleepTimerPreset
import io.github.ravindren_sm.cindercast.data.StreamFallbackController
import io.github.ravindren_sm.cindercast.data.StreamHealthRegistry
import io.github.ravindren_sm.cindercast.data.StreamLink
import io.github.ravindren_sm.cindercast.data.TrackMatcher
import io.github.ravindren_sm.cindercast.data.TrackPrefKey
import io.github.ravindren_sm.cindercast.data.TrackPreferencesStore
import io.github.ravindren_sm.cindercast.data.VideoFreezeWatchdog
import io.github.ravindren_sm.cindercast.data.VideoZoomMode
import io.github.ravindren_sm.cindercast.data.ZapResult
import io.github.ravindren_sm.cindercast.provider.EpgProgramme
import io.github.ravindren_sm.cindercast.provider.LiveChannel
import io.github.ravindren_sm.cindercast.provider.PortalText
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.Color
import io.github.ravindren_sm.cindercast.ui.components.OsAudioWaveIcon
import io.github.ravindren_sm.cindercast.ui.components.FocusVariant
import io.github.ravindren_sm.cindercast.ui.components.LanguageSubtitlesOverlay
import io.github.ravindren_sm.cindercast.ui.components.LiveInfoBanner
import io.github.ravindren_sm.cindercast.ui.components.MINI_CURSOR_LAST_CHANNEL
import io.github.ravindren_sm.cindercast.ui.components.MiniChannelList
import io.github.ravindren_sm.cindercast.ui.components.OsFocusable
import io.github.ravindren_sm.cindercast.ui.components.QualityPicker
import io.github.ravindren_sm.cindercast.ui.components.SleepTimerOverlay
import io.github.ravindren_sm.cindercast.ui.components.audioChoices
import io.github.ravindren_sm.cindercast.ui.components.subtitleChoices
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.theme.Spacing
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient

/** Focus ids of the player screen. The surface holds focus while playing; the retry button on an error. */
const val PLAYER_SURFACE_ID = "player-surface"
const val PLAYER_RETRY_ID = "player-retry"
const val LIVE_DIM_OVERLAY_TAG = "live-dim-overlay"

/**
 * One HTTP client for every player, so opening and closing players does not leave idle connection pools and threads behind.
 * Built on first use, after the debug app has filled [PlayerHooks.networkInterceptors] (none in release).
 */
private val streamClient: OkHttpClient by lazy {
    OkHttpClient.Builder()
        .apply { PlayerHooks.networkInterceptors.forEach { addNetworkInterceptor(it) } }
        .build()
}

/** The player's own HTTP identity, on the shared client, with the debug hooks attached (none in release). */
@androidx.annotation.OptIn(UnstableApi::class)
internal fun createStreamPlayer(context: Context, preview: Boolean = false, tunneling: Boolean = !preview): ExoPlayer {
    val client = streamClient
    val dataSource = OkHttpDataSource.Factory(client).setUserAgent("AndroidXMedia3/${MediaLibraryInfo.VERSION}")
    // Hardware-accelerated decode tuned for Fire TV Stick 4K 2nd Gen (MT8696D / Fire OS 8 API 30):
    // - Async MediaCodec queueing on API 30+ offloads buffer queueing off the playback thread (smoother zapping on Cortex-A55).
    // - Decoder fallback keeps software decode as a safety net if a hardware codec rejects a stream.
    val renderers = DefaultRenderersFactory(context)
        .setEnableDecoderFallback(true)
        .apply {
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.R) {
                forceEnableMediaCodecAsynchronousQueueing()
            }
        }
    // Live IPTV disables tunneled playback to prevent MediaTek MT8696D OMX decoder wedges on dirty live PTS/ad-splice
    // discontinuities, while full-screen VOD keeps tunneling enabled. Preview / 2-up Multi-view players stay non-tunneled
    // and cap adaptive renditions at 960x540 so two simultaneous panes never contend for one tunnel.
    val trackSelector = androidx.media3.exoplayer.trackselection.DefaultTrackSelector(context).apply {
        parameters = buildUponParameters()
            .setTunnelingEnabled(tunneling)
            .apply { if (preview) setMaxVideoSize(960, 540) }
            .build()
    }
    val audioAttributes = androidx.media3.common.AudioAttributes.Builder()
        .setUsage(androidx.media3.common.C.USAGE_MEDIA)
        .setContentType(androidx.media3.common.C.AUDIO_CONTENT_TYPE_MOVIE)
        .build()
    // Up to 50 s or 40 MB ahead (Media3's default is 50 s with no byte cap). Bytes decide before time, so the cap holds for
    // high-bitrate streams. 40 MB is about a minute of a 5 Mbps channel and fits easily: the app's Java heap limit on the
    // target stick is 192 MB, of which it uses about 50 MB, and the health log has never shown the system low on memory. Films
    // and episodes fill it; a live channel can only buffer what the provider's playlist holds (about 22 s), see
    // [steadyLiveItem]. The earlier cap (14 MB) was less than one live window of a 5.5 Mbps channel.
    // A preview inset gets a much smaller buffer (it plays muted in a small box and is dropped as soon as focus moves on).
    val load = androidx.media3.exoplayer.DefaultLoadControl.Builder()
        .apply { if (preview) setBufferDurationsMs(2_500, 6_000, 1_000, 2_000) else setBufferDurationsMs(15_000, 50_000, 2_500, 5_000) }
        .setTargetBufferBytes(if (preview) 4 * 1024 * 1024 else 40 * 1024 * 1024)
        .setPrioritizeTimeOverSizeThresholds(false)
        .build()
    return ExoPlayer.Builder(context, renderers)
        .setTrackSelector(trackSelector)
        .setAudioAttributes(audioAttributes, !preview)
        .setLoadControl(load)
        .setMediaSourceFactory(DefaultMediaSourceFactory(context).setDataSourceFactory(dataSource))
        .build()
        .also { p ->
            if (!preview) {
                p.videoChangeFrameRateStrategy = androidx.media3.common.C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS
            }
            PlayerHooks.newAnalyticsListeners().forEach { p.addAnalyticsListener(it) }
        }
}

/**
 * A live channel's media item in "steady" mode: play from the oldest part of the provider's live window instead of near its
 * newest end, never faster than normal, and slightly slower (down to [STEADY_LIVE_MIN_SPEED]) while closer to the newest end
 * than that.
 */
internal fun steadyLiveItem(url: String): MediaItem = MediaItem.Builder()
    .setUri(url)
    .setLiveConfiguration(
        MediaItem.LiveConfiguration.Builder()
            .setTargetOffsetMs(STEADY_LIVE_TARGET_OFFSET_MS)
            .setMinPlaybackSpeed(STEADY_LIVE_MIN_SPEED)
            .setMaxPlaybackSpeed(1f)
            .build(),
    )
    .build()

/** Larger than any live window, so Media3 clamps it to the window's start (see [steadyLiveItem]). */
internal const val STEADY_LIVE_TARGET_OFFSET_MS = 60 * 60_000L

/** The slowest a live channel plays to keep its reserve: 5 % slower, hard to notice, with the pitch kept. */
internal const val STEADY_LIVE_MIN_SPEED = 0.95f

private sealed interface LivePlaybackState {
    data object Resolving : LivePlaybackState
    data class HoldingReserve(val secondsLeft: Long) : LivePlaybackState
    data object Playing : LivePlaybackState
    data object Recovering : LivePlaybackState
    data class Failed(val message: String) : LivePlaybackState
}

private sealed interface PlayerOverlay {
    data object None : PlayerOverlay
    data object MiniList : PlayerOverlay
    data object Tracks : PlayerOverlay
    data object Quality : PlayerOverlay
    data object SleepTimer : PlayerOverlay
}

/**
 * Full-screen live playback. Resolves the channel with create_link (or takes over an already-running
 * [miniPlayer] stream without a redundant portal request), plays it, applies saved per-channel audio
 * and subtitle preferences, automatically falls back across alternate feeds on errors or stalls, and
 * supports minimizing to the corner mini-player, opening 2-up multi-view, or setting a sleep timer.
 *
 * The stream address stays in this function's memory: it is never logged, shown or saved.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun LivePlayerScreen(
    channels: PagedChannels,
    startIndex: Int,
    playback: LivePlayback,
    memory: FocusMemory,
    onChannelChanged: (Int) -> Unit,
    /** Where the banner reads the programme now and next; without it the banner is just the number and name. */
    guide: GuideLoader? = null,
    /** The other quality versions of a channel (blocking; null when the channel list cannot be read). */
    findVersions: ((LiveChannel) -> List<LiveChannel>?)? = null,
    modifier: Modifier = Modifier,
    miniPlayer: LiveMiniPlayerController? = null,
    onMinimizeToMiniPlayer: (() -> Unit)? = null,
    onOpenMultiView: ((LiveChannel) -> Unit)? = null,
    trackPrefs: TrackPreferencesStore? = null,
    healthRegistry: StreamHealthRegistry? = null,
    fallbackCandidates: List<LiveChannel> = emptyList(),
    sameEventFallback: Boolean = false,
    sleepTimer: SleepTimerController? = null,
    isFavorite: ((LiveChannel) -> Boolean)? = null,
    onToggleFavorite: ((LiveChannel) -> Unit)? = null,
    history: HistoryRecorder = NoHistory,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val zapper = remember(channels) { LiveZapper(channels) }
    val zapLock = remember { Mutex() }
    var index by remember { mutableIntStateOf(startIndex) }
    var previousIndex by remember { mutableIntStateOf(-1) }
    var zoomMode by remember { mutableStateOf(VideoZoomMode.FIT) }
    val baseChannel = channels.items.getOrNull(index)
    // Claim an existing mini-player ExoPlayer for this channel without a second create_link call.
    val claimed = remember {
        val targetId = channels.items.getOrNull(startIndex)?.id
        val restored = targetId?.let { miniPlayer?.claimForFullScreen(it) }
        if (restored == null && miniPlayer?.isActive == true) {
            miniPlayer.stop()
        }
        restored
    }
    // Another quality version of the listed channel, chosen in the quality list or by automatic fallback; changing channel drops it.
    var version: LiveChannel? by remember { mutableStateOf(null) }
    var fallbackChannel: LiveChannel? by remember { mutableStateOf(claimed?.channel?.takeIf { it.id != baseChannel?.id }) }
    val channel: LiveChannel? = version ?: fallbackChannel ?: baseChannel
    var versions: List<LiveChannel>? by remember { mutableStateOf(null) }
    var versionsFailed by remember { mutableStateOf(false) }

    var pendingClaimedRestore by remember { mutableStateOf(claimed != null) }
    var currentStreamUrl by remember { mutableStateOf(claimed?.streamUrl) }
    var handedOffToMini by remember { mutableStateOf(false) }

    // Automatic alternate-stream fallback controller scoped to the current baseChannel (or all feeds of the same game when sameEventFallback is true).
    var retryGeneration by remember { mutableIntStateOf(0) }
    val scopedFallbackCandidates = remember(baseChannel?.id, baseChannel?.name, fallbackCandidates, sameEventFallback) {
        val base = baseChannel ?: return@remember emptyList()
        if (sameEventFallback && fallbackCandidates.any { it.id == base.id }) {
            fallbackCandidates
        } else {
            val baseKey = ChannelVersions.key(base.name)
            fallbackCandidates.filter { cand ->
                if (baseKey.isNotEmpty()) {
                    ChannelVersions.key(cand.name) == baseKey
                } else {
                    cand.id == base.id
                }
            }
        }
    }
    val effectiveHealth = remember(healthRegistry) { healthRegistry ?: StreamHealthRegistry() }
    val fallbackController = remember(baseChannel?.id, scopedFallbackCandidates, effectiveHealth, retryGeneration) {
        val pool = (listOfNotNull(baseChannel) + scopedFallbackCandidates).distinctBy { it.id }
        StreamFallbackController(pool, effectiveHealth).also { ctrl ->
            baseChannel?.id?.let(ctrl::setCurrent)
        }
    }
    var fallbackLookedUpVersions by remember(baseChannel?.id, retryGeneration) { mutableStateOf(false) }

    // Channels watched with "Fewer stalls" (see ReserveHold), remembered on this device.
    val stablePrefs = remember { context.getSharedPreferences("player", Context.MODE_PRIVATE) }
    var stableIds by remember { mutableStateOf(stablePrefs.getStringSet("fewer_stalls", emptySet()).orEmpty().toSet()) }
    var zapped by remember { mutableStateOf(false) }
    var typed by remember { mutableStateOf("") }
    var notice: String? by remember { mutableStateOf(null) }
    val player = remember { claimed?.player ?: createStreamPlayer(context, tunneling = false) }
    val recovery = remember { PlaybackRecovery() }
    val freezeWatchdog = remember { VideoFreezeWatchdog() }
    // The pending automatic restart after a stream error, cancelled when the channel changes or the viewer retries, so a
    // restart meant for the old stream never lands on the new one.
    val recoveryJob = remember { arrayOfNulls<Job>(1) }
    var tracks by remember { mutableStateOf(claimed?.player?.currentTracks ?: Tracks.EMPTY) }
    var playbackState: LivePlaybackState by remember { mutableStateOf(if (claimed != null) LivePlaybackState.Playing else LivePlaybackState.Resolving) }
    var buffering by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    /** This stream has shown a picture; a missing piece of it is then no reason to call the channel unavailable. */
    var hadPlayed by remember { mutableStateOf(claimed != null) }
    var rejoinNeedsReauth by remember(channel?.id) { mutableStateOf(false) }
    var overlayTick by remember { mutableIntStateOf(0) }
    var overlayVisible by remember { mutableStateOf(true) }
    var paused by remember { mutableStateOf(claimed?.isPaused ?: false) }
    var audioOnlyDim by remember { mutableStateOf(false) }
    // Mutually exclusive overlays (mini channel list, audio/subtitles, quality picker, sleep timer).
    var overlay: PlayerOverlay by remember { mutableStateOf(PlayerOverlay.None) }
    // The row Select would switch to in the mini channel list (kept by the surface, not by focus).
    var miniCursor by remember { mutableIntStateOf(startIndex) }
    // The playing channel's guide for the banner, tagged with its channel so a late answer for the previous one is not shown.
    var guideData: Pair<String, List<EpgProgramme>>? by remember { mutableStateOf(null) }
    var nowSec by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { delay(15_000); nowSec = System.currentTimeMillis() / 1000 } }
    // How far behind the live edge playback is (null when the stream is not live or the value is not known).
    var behindLive: Long? by remember { mutableStateOf(null) }
    LaunchedEffect(player) {
        while (true) {
            val offset = player.currentLiveOffset
            behindLive = if (player.isCurrentMediaItemLive && offset != androidx.media3.common.C.TIME_UNSET) offset else null
            delay(500)
        }
    }

    val activeSleepTimer = sleepTimer ?: remember { SleepTimerController() }
    LaunchedEffect(activeSleepTimer, activeSleepTimer.preset) {
        if (activeSleepTimer.preset == SleepTimerPreset.OFF) return@LaunchedEffect
        while (activeSleepTimer.preset != SleepTimerPreset.OFF) {
            delay(1_000L)
            if (activeSleepTimer.tick(1_000L)) {
                player.playWhenReady = false
                paused = true
                notice = SleepTimerController.STOPPED_MESSAGE
                break
            }
        }
    }

    fun triggerFallback(failed: LiveChannel, failureMessage: String) {
        effectiveHealth.markFailed(failed.id)
        val directNext = fallbackController.advanceOnFailure(failed.id)
        if (directNext != null) {
            notice = "Switched to ${PortalText.decodeEntities(directNext.name)}"
            version = null
            fallbackChannel = directNext
            return
        }
        val lookup = findVersions
        val base = baseChannel
        if (lookup != null && !fallbackLookedUpVersions && base != null) {
            fallbackLookedUpVersions = true
            scope.launch {
                val found = withContext(Dispatchers.IO) { lookup(base) }
                if (channel?.id != failed.id) return@launch
                if (!found.isNullOrEmpty()) {
                    fallbackController.addCandidates(found)
                    val next = fallbackController.advanceOnFailure(failed.id)
                    if (next != null) {
                        notice = "Switched to ${PortalText.decodeEntities(next.name)}"
                        version = null
                        fallbackChannel = next
                        return@launch
                    }
                }
                playbackState = LivePlaybackState.Failed(failureMessage)
            }
            return
        }
        playbackState = LivePlaybackState.Failed(failureMessage)
    }

    fun minimizeToMiniPlayer() {
        val ch = channel ?: return
        val controller = miniPlayer ?: return
        val onMinimize = onMinimizeToMiniPlayer ?: return
        handedOffToMini = true
        controller.startOrUpdate(
            channel = ch,
            channels = channels.items,
            index = index,
            streamUrl = currentStreamUrl,
            player = player,
            paused = paused,
        )
        onMinimize()
    }

    /** Pause, rewind and skip within what the stream keeps. A live stream that keeps no history cannot be moved. */
    fun shift(delta: Long) {
        if (!player.isCurrentMediaItemSeekable) { notice = "This channel cannot be rewound"; return }
        if (delta > 0 && LiveShift.reachesLive(behindLive, delta)) { player.seekToDefaultPosition(); return }
        player.seekTo((player.currentPosition + delta).coerceAtLeast(0))
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    hadPlayed = true
                    channel?.id?.let(effectiveHealth::markHealthy)
                    if (playbackState is LivePlaybackState.Recovering) {
                        playbackState = LivePlaybackState.Playing
                    }
                }
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                paused = !playWhenReady
                if (playWhenReady && playbackState is LivePlaybackState.HoldingReserve) {
                    playbackState = LivePlaybackState.Playing
                }
            }
            override fun onTracksChanged(t: Tracks) { tracks = t }
            override fun onPlayerError(error: PlaybackException) {
                io.github.ravindren_sm.cindercast.data.AppDiagnostics.log(
                    io.github.ravindren_sm.cindercast.data.DiagCategory.PLAYBACK,
                    "live error code=${error.errorCodeName}",
                )
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    // A live window moved past the playhead (for example after a long pause): rejoin live.
                    player.seekToDefaultPosition(); player.prepare(); return
                }
                val http = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                if (recovery.shouldRejoin(http, hadPlayed)) {
                    // The live window moved past the playhead, or the link ran out: ask for a new one and go on at the live edge.
                    rejoinNeedsReauth = (http == 401 || http == 403)
                    playbackState = LivePlaybackState.Recovering
                    attempt++
                    return
                }
                if (!StreamFallbackController.isTerminalHttpStatus(http) && recovery.shouldRecover(error.errorCode)) {
                    // A momentary failure: rejoin the live edge without the viewer doing anything.
                    playbackState = LivePlaybackState.Recovering
                    recoveryJob[0]?.cancel()
                    recoveryJob[0] = scope.launch { delay(PlaybackRecovery.RETRY_DELAY_MILLIS); player.seekToDefaultPosition(); player.prepare() }
                    return
                }
                val failed = channel
                val msg = PlaybackMessages.forError(error.errorCode, http)
                if (failed != null) {
                    triggerFallback(failed, msg)
                } else {
                    playbackState = LivePlaybackState.Failed(msg)
                }
            }
        }
        player.addListener(listener)
        onDispose {
            player.removeListener(listener)
            if (!handedOffToMini) {
                player.release()
            }
        }
    }

    // Leaving the app (Home, screensaver): stop playing, so audio does not carry on behind the launcher.
    // Coming back: rejoin the live edge. Ignored until a stream is actually playing or handed off.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> if (!handedOffToMini) player.pause()
                Lifecycle.Event.ON_START -> if (!handedOffToMini && playbackState !is LivePlaybackState.Resolving && playbackState !is LivePlaybackState.Failed) {
                    player.seekToDefaultPosition(); player.prepare(); player.play()
                }
                else -> {}
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Stall detection: if playWhenReady == true and STATE_BUFFERING makes zero position progress for STALL_TIMEOUT_MS,
    // mark feed unhealthy and advance to an alternate feed when available.
    LaunchedEffect(player, channel?.id, playbackState, buffering, paused) {
        val ch = channel ?: return@LaunchedEffect
        if (playbackState !is LivePlaybackState.Playing || !buffering || paused) return@LaunchedEffect
        var lastPos = player.currentPosition
        var stalledMs = 0L
        while (playbackState is LivePlaybackState.Playing && buffering && !paused) {
            delay(1_000L)
            val pos = player.currentPosition
            if (pos != lastPos) {
                lastPos = pos
                stalledMs = 0L
            } else {
                stalledMs += 1_000L
                if (stalledMs >= StreamFallbackController.STALL_TIMEOUT_MS) {
                    triggerFallback(ch, "Playback stalled.")
                    break
                }
            }
        }
    }

    // Video-freeze watchdog: catches a wedged decoder where audio position advances while rendered video frames stay flat.
    LaunchedEffect(player, channel?.id, playbackState, buffering, paused, tracks) {
        val ch = channel ?: return@LaunchedEffect
        val hasVideo = tracks.isTypeSelected(C.TRACK_TYPE_VIDEO)
        if (playbackState !is LivePlaybackState.Playing || buffering || paused || !hasVideo) {
            freezeWatchdog.resetProgress()
            return@LaunchedEffect
        }
        freezeWatchdog.resetProgress()
        while (playbackState is LivePlaybackState.Playing && !buffering && !paused) {
            delay(1_000L)
            val counters = player.videoDecoderCounters
            counters?.ensureUpdated()
            val rendered = counters?.renderedOutputBufferCount?.toLong() ?: -1L
            when (freezeWatchdog.sample(rendered, player.currentPosition, android.os.SystemClock.elapsedRealtime())) {
                FreezeAction.NONE -> {}
                FreezeAction.RECOVER -> {
                    AppDiagnostics.log(DiagCategory.PLAYBACK, "live video freeze recover")
                    notice = "Video froze — refreshing stream…"
                    playbackState = LivePlaybackState.Recovering
                    player.stop()
                    val url = currentStreamUrl
                    if (url != null) {
                        player.setMediaItem(steadyLiveItem(url))
                        player.prepare()
                        player.playWhenReady = true
                    } else {
                        attempt++
                    }
                    break
                }
                FreezeAction.FALLBACK -> {
                    AppDiagnostics.log(DiagCategory.PLAYBACK, "live video freeze fallback")
                    triggerFallback(ch, "Video froze on this feed.")
                    break
                }
            }
        }
    }

    // Apply per-channel audio & subtitle preference once per media item when tracks first arrive.
    val trackKey = channel?.let(TrackPrefKey::channelKey)
    var trackPrefApplied by remember(channel?.id, attempt) { mutableStateOf(false) }
    LaunchedEffect(tracks, trackKey, channel?.id, attempt) {
        if (trackPrefs != null && trackKey != null && !trackPrefApplied && tracks.groups.isNotEmpty()) {
            trackPrefApplied = true
            val pref = trackPrefs.get(trackKey)
            if (pref != null) {
                TrackMatcher.apply(player, tracks, pref)
            } else {
                player.trackSelectionParameters = player.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                    .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                    .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
                    .build()
            }
        }
    }

    // Resolve and start; runs again on every retry (skipped when restoring a running mini-player stream).
    LaunchedEffect(channel?.id, attempt) {
        recoveryJob[0]?.cancel(); recoveryJob[0] = null
        if (channel == null) { playbackState = LivePlaybackState.Failed("This channel is not available."); return@LaunchedEffect }
        if (pendingClaimedRestore && claimed != null && channel.id == claimed.channel.id && attempt == 0 && claimed.player?.playerError == null) {
            pendingClaimedRestore = false
            playbackState = LivePlaybackState.Playing
            paused = claimed.isPaused
            PlayerHooks.onChannel("${channel.number} ${channel.name}")
            return@LaunchedEffect
        }
        pendingClaimedRestore = false
        playbackState = LivePlaybackState.Resolving
        recovery.reset()
        freezeWatchdog.resetForNewStream()
        player.stop()
        hadPlayed = false
        currentStreamUrl = null
        // Reset video overrides and, when the new channel has no saved preference, clear any prior channel's track overrides/subtitle disable state.
        val savedPref = if (trackPrefs != null && trackKey != null) trackPrefs.get(trackKey) else null
        val paramsBuilder = player.trackSelectionParameters.buildUpon()
            .clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        if (savedPref == null) {
            paramsBuilder
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
                .clearOverridesOfType(C.TRACK_TYPE_TEXT)
                .clearOverridesOfType(C.TRACK_TYPE_AUDIO)
        }
        player.trackSelectionParameters = paramsBuilder.build()
        PlayerHooks.onChannel("${channel.number} ${channel.name}")
        if (zapped) { zapped = false; delay(350) }   // a held key moves on before this runs (the effect restarts), so only the last channel resolves
        val forceReauth = rejoinNeedsReauth
        rejoinNeedsReauth = false
        when (val link = withContext(Dispatchers.IO) { playback.resolve(channel, forceReauth = forceReauth) }) {
            is StreamLink.Failed -> withContext(Dispatchers.Main.immediate) { triggerFallback(channel, link.message) }
            is StreamLink.Ok -> withContext(Dispatchers.Main.immediate) {
                currentStreamUrl = link.url
                player.setMediaItem(steadyLiveItem(link.url))
                player.prepare()
                val hold = channel.id in stableIds
                player.playWhenReady = !hold
                if (hold) {
                    // Pressing Play starts at once; a change of channel cancels this with the effect.
                    val from = android.os.SystemClock.elapsedRealtime()
                    playbackState = LivePlaybackState.HoldingReserve(ReserveHold.secondsLeft(player.totalBufferedDuration, 0L))
                    while (!player.playWhenReady && playbackState is LivePlaybackState.HoldingReserve) {
                        val waited = android.os.SystemClock.elapsedRealtime() - from
                        if (ReserveHold.ready(player.totalBufferedDuration, waited)) {
                            PlayerHooks.onChannel("fewer stalls: started with ${player.totalBufferedDuration / 1000} s in hand after ${waited / 1000} s")
                            player.playWhenReady = true
                        } else {
                            playbackState = LivePlaybackState.HoldingReserve(ReserveHold.secondsLeft(player.totalBufferedDuration, waited))
                        }
                        delay(500)
                    }
                    if (playbackState is LivePlaybackState.HoldingReserve) playbackState = LivePlaybackState.Playing
                } else {
                    playbackState = LivePlaybackState.Playing
                }
            }
        }
    }

    // Channel overlay: shown on start and on any key press, hidden after 4 s.
    LaunchedEffect(overlayTick) { overlayVisible = true; delay(4_000); overlayVisible = false }

    // The banner's guide: read when the channel changes or the overlay comes back (the loader keeps it ten minutes, so this is
    // usually free). The pause lets the stream request go first, and means a held zap key asks for no guide on the channels it
    // passes. A channel without a guide, or a failed read, leaves the banner at number and name.
    LaunchedEffect(channel?.id, overlayVisible) {
        if (guide == null || channel == null || !overlayVisible) return@LaunchedEffect
        if (guideData?.first != channel.id) delay(700)
        val list = withContext(Dispatchers.IO) { guide.load(channel) }
        guideData = if (list != null) channel.id to list else guideData?.takeIf { it.first == channel.id }
    }

    // Record Live TV channels in Home's Continue watching after 15 s of steady playback (avoids zap clutter).
    var liveRecordedForId by remember(channel?.id) { mutableStateOf<String?>(null) }
    var liveRecordedProg by remember(channel?.id) { mutableStateOf<String?>(null) }
    val currentProgName = remember(channel?.id, guideData, nowSec) {
        val ch = channel ?: return@remember null
        LiveInfo.nowNext(guideData?.takeIf { it.first == ch.id }?.second, ch.name, nowSec)?.now?.name
    }
    LaunchedEffect(channel?.id, playbackState is LivePlaybackState.Playing, hadPlayed, paused) {
        val ch = channel ?: return@LaunchedEffect
        if (playbackState !is LivePlaybackState.Playing || !hadPlayed || paused || liveRecordedForId == ch.id) return@LaunchedEffect
        delay(ResumePolicy.MIN_MILLIS)
        if (playbackState is LivePlaybackState.Playing && !paused) {
            history.recordLive(ch, currentProgName)
            liveRecordedForId = ch.id
            liveRecordedProg = currentProgName
        }
    }
    LaunchedEffect(channel?.id, liveRecordedForId, currentProgName) {
        val ch = channel ?: return@LaunchedEffect
        if (liveRecordedForId == ch.id && currentProgName != null && currentProgName != liveRecordedProg) {
            liveRecordedProg = currentProgName
            history.recordLive(ch, currentProgName)
        }
    }

    fun go(i: Int) {
        if (i != index && index in channels.items.indices) previousIndex = index
        zapped = true; version = null; fallbackChannel = null; index = i; overlayTick++; onChannelChanged(i)
    }

    fun recallLastChannel() {
        val prev = previousIndex
        if (prev in channels.items.indices && prev != index) go(prev)
    }

    fun openQuality() {
        val c = channel ?: return
        versions = null; versionsFailed = false; overlay = PlayerOverlay.Quality
        if (findVersions == null) { versions = listOf(c); return }
        scope.launch {
            val found = withContext(Dispatchers.IO) { findVersions(c) }
            if (channel?.id != c.id) return@launch
            versions = found; versionsFailed = found == null
        }
    }

    fun zap(forward: Boolean) {
        scope.launch {
            zapLock.withLock {
                when (val r = withContext(Dispatchers.IO) { if (forward) zapper.next(index) else zapper.previous(index) }) {
                    is ZapResult.To -> go(r.index)
                    ZapResult.AtEnd -> notice = if (forward) "Last channel" else "First channel"
                    ZapResult.NotFound -> {}
                }
            }
        }
    }

    fun commitTyped() {
        val number = typed
        typed = ""
        if (number.isEmpty()) return
        scope.launch {
            zapLock.withLock {
                when (val r = withContext(Dispatchers.IO) { zapper.byNumber(number) }) {
                    is ZapResult.To -> go(r.index)
                    else -> notice = "No channel $number"
                }
            }
        }
    }

    fun closeMini() { overlay = PlayerOverlay.None }
    fun openMini() { miniCursor = index; overlay = PlayerOverlay.MiniList }

    /** Moves the mini list's cursor one channel (fetching the next page at the end of what is loaded). */
    fun moveMini(forward: Boolean) {
        scope.launch {
            zapLock.withLock {
                val r = withContext(Dispatchers.IO) { if (forward) zapper.next(miniCursor) else zapper.previous(miniCursor) }
                if (r is ZapResult.To) miniCursor = r.index
            }
        }
    }

    fun selectMini() {
        val target = miniCursor
        closeMini()
        if (target == MINI_CURSOR_LAST_CHANNEL) recallLastChannel()
        else if (target != index) go(target)
    }

    // Typed digits go to that channel after a 2 s pause (each digit restarts the wait).
    LaunchedEffect(typed) { if (typed.isNotEmpty()) { delay(2_000); commitTyped() } }
    // Messages ("Last channel", "No channel 123") fade after a moment.
    LaunchedEffect(notice) { if (notice != null) { delay(2_500); notice = null } }

    // Focus: the surface while playing (so keys reach it), the retry button on an error.
    LaunchedEffect(playbackState is LivePlaybackState.Failed) {
        if (playbackState is LivePlaybackState.Failed) audioOnlyDim = false
        withFrameNanos { }
        memory.tryFocus(if (playbackState is LivePlaybackState.Failed) PLAYER_RETRY_ID else PLAYER_SURFACE_ID)
    }

    // Back closes any open overlay first (handing focus back to the player for the drawers) before leaving the screen.
    fun closeOverlay() {
        val wasDrawer = overlay is PlayerOverlay.Tracks || overlay is PlayerOverlay.Quality || overlay is PlayerOverlay.SleepTimer
        overlay = PlayerOverlay.None
        if (wasDrawer) scope.launch { withFrameNanos { }; memory.tryFocus(PLAYER_SURFACE_ID) }
    }
    BackHandler(enabled = overlay != PlayerOverlay.None || audioOnlyDim) {
        if (overlay != PlayerOverlay.None) closeOverlay() else audioOnlyDim = false
    }

    val requester = remember { memory.requesterFor(PLAYER_SURFACE_ID) }
    DisposableEffect(Unit) { memory.retain(PLAYER_SURFACE_ID, requester); onDispose { memory.release(PLAYER_SURFACE_ID) } }

    Box(
        modifier
            .testTag(PLAYER_SURFACE_ID)
            .fillMaxSize()
            .background(Tokens.BgCanvas)
            .focusRequester(requester)
            .onFocusChanged { if (it.isFocused) memory.focusedId = PLAYER_SURFACE_ID }
            .focusable()
            .onKeyEvent { e ->
                // While a drawer is open it owns the keys. Back closes it here (on key release, consuming both events)
                // so it works wherever focus is; the system Back handler above stays as a fallback.
                when (overlay) {
                    PlayerOverlay.Quality, PlayerOverlay.Tracks, PlayerOverlay.SleepTimer -> {
                        if (e.key == Key.Back) { if (e.type == KeyEventType.KeyUp) closeOverlay(); return@onKeyEvent true }
                        return@onKeyEvent false
                    }
                    PlayerOverlay.MiniList -> {
                        // The mini channel list owns the arrow and Select keys while it is open: the player keeps playing and nothing zaps.
                        // Only the media keys (play, pause, rewind, skip) still reach the player.
                        if (!isMediaKey(e.key)) {
                            if (e.key == Key.Back) { if (e.type == KeyEventType.KeyUp) closeMini(); return@onKeyEvent true }
                            if (e.type != KeyEventType.KeyDown) return@onKeyEvent isMiniKey(e.key)
                            overlayTick++
                            when (e.key) {
                                Key.DirectionUp -> {
                                    val hasLast = previousIndex in channels.items.indices && previousIndex != index
                                    if (miniCursor == 0 && hasLast) miniCursor = MINI_CURSOR_LAST_CHANNEL
                                    else if (miniCursor != MINI_CURSOR_LAST_CHANNEL) moveMini(forward = false)
                                }
                                Key.DirectionDown -> {
                                    if (miniCursor == MINI_CURSOR_LAST_CHANNEL) miniCursor = 0
                                    else moveMini(forward = true)
                                }
                                Key.DirectionLeft -> {
                                    closeMini()
                                    recallLastChannel()
                                }
                                Key.DirectionRight -> closeMini()
                                Key.Enter, Key.NumPadEnter, Key.DirectionCenter -> selectMini()
                                else -> {}
                            }
                            return@onKeyEvent isMiniKey(e.key)
                        }
                        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    }
                    PlayerOverlay.None -> {
                        if (audioOnlyDim) {
                            when (e.key) {
                                Key.Back -> { if (e.type == KeyEventType.KeyUp) audioOnlyDim = false; return@onKeyEvent true }
                                Key.Enter, Key.NumPadEnter, Key.DirectionCenter, Key.D -> {
                                    if (e.type == KeyEventType.KeyDown) audioOnlyDim = false
                                    return@onKeyEvent true
                                }
                                Key.DirectionUp, Key.ChannelUp, Key.RightBracket -> {
                                    if (e.type == KeyEventType.KeyDown) zap(forward = true)
                                    return@onKeyEvent true
                                }
                                Key.DirectionDown, Key.ChannelDown, Key.LeftBracket -> {
                                    if (e.type == KeyEventType.KeyDown) zap(forward = false)
                                    return@onKeyEvent true
                                }
                                Key.MediaPlayPause, Key.P -> {
                                    if (e.type == KeyEventType.KeyDown) player.playWhenReady = !player.playWhenReady
                                    return@onKeyEvent true
                                }
                                Key.MediaPlay -> { if (e.type == KeyEventType.KeyDown) player.playWhenReady = true; return@onKeyEvent true }
                                Key.MediaPause -> { if (e.type == KeyEventType.KeyDown) player.playWhenReady = false; return@onKeyEvent true }
                                else -> return@onKeyEvent true
                            }
                        }
                        if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                    }
                }
                overlayTick++
                val digit = digitOf(e.key)
                when {
                    e.key == Key.Menu || e.key == Key.Captions || e.key == Key.L -> { overlay = PlayerOverlay.Tracks; true }
                    e.key == Key.D -> { audioOnlyDim = true; true }
                    e.key == Key.S -> { overlay = PlayerOverlay.SleepTimer; true }
                    e.key == Key.M && onOpenMultiView != null && channel != null -> { onOpenMultiView(channel); true }
                    (e.key == Key.N || e.nativeKeyEvent.keyCode == android.view.KeyEvent.KEYCODE_WINDOW) && miniPlayer != null && onMinimizeToMiniPlayer != null && channel != null -> {
                        minimizeToMiniPlayer(); true
                    }
                    digit != null -> { if (typed.length < 5) typed += digit; true }
                    e.key == Key.DirectionUp || e.key == Key.ChannelUp || e.key == Key.RightBracket -> { zap(forward = true); true }
                    e.key == Key.DirectionDown || e.key == Key.ChannelDown || e.key == Key.LeftBracket -> { zap(forward = false); true }
                    typed.isNotEmpty() && (e.key == Key.Enter || e.key == Key.NumPadEnter || e.key == Key.DirectionCenter) -> { commitTyped(); true }
                    // Left opens the channel list. Right opens quality & stalls.
                    e.key == Key.DirectionLeft -> { openMini(); true }
                    e.key == Key.DirectionRight -> { openQuality(); true }
                    e.key == Key.MediaRewind -> { shift(-30_000); true }
                    e.key == Key.MediaFastForward -> { shift(30_000); true }
                    e.key == Key.MediaPrevious || e.key == Key.B -> {
                        if (previousIndex in channels.items.indices && previousIndex != index) recallLastChannel()
                        true
                    }
                    e.key == Key.MediaPlayPause || e.key == Key.P || e.key == Key.Enter || e.key == Key.NumPadEnter || e.key == Key.DirectionCenter -> { player.playWhenReady = !player.playWhenReady; true }
                    e.key == Key.MediaPlay -> { player.playWhenReady = true; true }
                    e.key == Key.MediaPause -> { player.playWhenReady = false; true }
                    else -> false   // Back and everything else still reach the shell
                }
            },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    // Whether the screen stays on is set in update below (this window only; no device setting changes).
                    isFocusable = false
                    isFocusableInTouchMode = false
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    this.player = player
                }
            },
            // Keep the screen on only while a stream plays or is starting (or holding a reserve): when paused or failed,
            // the Fire TV's screensaver may start as usual, so a forgotten pause cannot keep the TV lit all night.
            update = { view ->
                view.keepScreenOn = playbackState is LivePlaybackState.HoldingReserve ||
                    (playbackState !is LivePlaybackState.Failed && !paused)
                view.resizeMode = when (zoomMode) {
                    VideoZoomMode.FIT -> AspectRatioFrameLayout.RESIZE_MODE_FIT
                    VideoZoomMode.ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                    VideoZoomMode.FILL -> AspectRatioFrameLayout.RESIZE_MODE_FILL
                }
            },
        )

        // Top left: the key hints, and under them where playback is relative to live (shown while paused, or for a moment after any key).
        if ((overlayVisible || paused) && channel != null && overlay == PlayerOverlay.None) {
            Column(Modifier.align(Alignment.TopStart).padding(Spacing.SafeHorizontal, Spacing.SafeVertical)) {
                if (overlayVisible) Text(
                    if (sameEventFallback) {
                        "Left: game feeds  ·  Right: quality & stalls  ·  Up / Down: change channel  ·  Menu: tracks, timer & views"
                    } else {
                        "Left: channels  ·  Right: quality & stalls  ·  Up / Down: change channel  ·  Menu: tracks, timer & views"
                    },
                    style = Tokens.Body, color = Tokens.TextSecondary,
                    modifier = Modifier.background(Tokens.BgCanvas.copy(alpha = 0.7f)).padding(Spacing.S1),
                )
                val isHolding = playbackState is LivePlaybackState.HoldingReserve
                if (playbackState is LivePlaybackState.Playing || isHolding || playbackState is LivePlaybackState.Recovering) {
                    val label = LiveShift.label(behindLive, windowMillis = player.duration.takeIf { player.isCurrentMediaItemLive && it != androidx.media3.common.C.TIME_UNSET && it > 0 })
                    val showPaused = paused && !isHolding
                    val sleepNote = activeSleepTimer.formatRemaining()?.let { "Sleep $it" }
                    val text = listOfNotNull(
                        if (showPaused) "Paused" else null,
                        label.takeIf { it.isNotEmpty() },
                        if (zoomMode != VideoZoomMode.FIT) zoomMode.label else null,
                        sleepNote,
                    ).joinToString(" · ")
                    if (text.isNotEmpty()) Text(
                        text, style = Tokens.BodyLarge, color = if (showPaused || label.startsWith("-")) Tokens.StatusWarning else Tokens.StatusSuccess,
                        modifier = Modifier.padding(top = Spacing.S1).background(Tokens.BgCanvas.copy(alpha = 0.7f)).padding(Spacing.S1),
                    )
                }
            }
        }

        // Bottom: the info banner. Missing guide data degrades to number and name.
        val showBanner = overlayVisible && channel != null && overlay == PlayerOverlay.None
        AnimatedVisibility(
            visible = showBanner,
            modifier = Modifier.align(Alignment.BottomCenter).padding(Spacing.SafeHorizontal, Spacing.SafeVertical),
            enter = fadeIn(tween(160)) + slideInVertically(tween(160, easing = CubicBezierEasing(0.23f, 1f, 0.32f, 1f))) { it / 6 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(160, easing = CubicBezierEasing(0.23f, 1f, 0.32f, 1f))) { it / 6 },
        ) {
            channel?.let { ch -> LiveInfoBanner(ch, guideData?.takeIf { it.first == ch.id }?.second, nowSec) }
        }

        if (typed.isNotEmpty()) {
            Text(
                "Channel $typed", style = Tokens.TitleMedium, color = Tokens.AccentPrimary,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(Spacing.SafeHorizontal, Spacing.SafeVertical)
                    .background(Tokens.BgCanvas.copy(alpha = 0.7f))
                    .padding(Spacing.S2),
            )
        }

        when (val state = playbackState) {
            LivePlaybackState.Resolving -> StatusText(notice ?: "Starting channel…", lifted = showBanner)
            is LivePlaybackState.HoldingReserve -> StatusText("Building a reserve: starting in about ${state.secondsLeft} s. Press Play to start now.", lifted = showBanner)
            LivePlaybackState.Recovering -> StatusText(notice ?: "Recovering…", lifted = showBanner)
            LivePlaybackState.Playing -> if (notice != null) StatusText(notice!!, lifted = showBanner) else if (buffering) StatusText("Buffering…", lifted = showBanner)
            is LivePlaybackState.Failed -> Column(
                Modifier.align(Alignment.Center).background(Tokens.BgCanvas.copy(alpha = 0.85f)).padding(Spacing.S3),
                verticalArrangement = Arrangement.spacedBy(Spacing.S2),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(state.message, style = Tokens.BodyLarge, color = Tokens.StatusError)
                OsFocusable(
                    id = PLAYER_RETRY_ID,
                    memory = memory,
                    variant = FocusVariant.BUTTON,
                    onSelect = {
                        fallbackChannel = null
                        retryGeneration++
                        attempt++
                    },
                ) { _ ->
                    Text("Select to try again", style = Tokens.BodyLarge, color = Tokens.TextPrimary,
                        modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1))
                }
                Text("Back returns to the channel list.", style = Tokens.Body, color = Tokens.TextSecondary)
            }
        }

        when (overlay) {
            PlayerOverlay.None -> {}
            PlayerOverlay.MiniList -> MiniChannelList(
                channels.items, miniCursor, index, MiniListWindow.range(channels.items.size, miniCursor.coerceAtLeast(0)),
                Modifier.align(Alignment.CenterStart).padding(start = Spacing.SafeHorizontal),
                lastChannel = previousIndex.takeIf { it in channels.items.indices && it != index }?.let { channels.items[it] },
            )
            PlayerOverlay.Quality -> if (channel != null) {
                QualityPicker(
                    player, tracks, channel, versions, versionsFailed, memory,
                    fewerStalls = channel.id in stableIds,
                    onFewerStalls = { on ->
                        stableIds = if (on) stableIds + channel.id else stableIds - channel.id
                        stablePrefs.edit().putStringSet("fewer_stalls", stableIds).apply()
                        attempt++   // restart the channel so the choice takes effect now
                    },
                    onChannel = { zapped = true; version = it; overlayTick++ }, onClose = ::closeOverlay,
                )
            }
            PlayerOverlay.Tracks -> LanguageSubtitlesOverlay(
                audio = audioChoices(player, tracks) { lang, label ->
                    if (trackPrefs != null && trackKey != null) {
                        trackPrefs.saveAudio(trackKey, lang, label)
                    }
                },
                subtitles = subtitleChoices(player, tracks) { lang, label, disabled ->
                    if (trackPrefs != null && trackKey != null) {
                        trackPrefs.saveSubtitle(trackKey, lang, label, disabled)
                    }
                },
                memory = memory,
                onDone = ::closeOverlay,
                onOpenSleepTimer = { overlay = PlayerOverlay.SleepTimer },
                sleepTimerLabel = activeSleepTimer.preset.label,
                zoomLabel = zoomMode.label,
                onCycleZoom = {
                    zoomMode = zoomMode.next()
                    overlayTick++
                },
                isFavorite = channel?.let { isFavorite?.invoke(it) } ?: false,
                onToggleFavorite = if (channel != null && onToggleFavorite != null) ({
                    val was = isFavorite?.invoke(channel) ?: false
                    onToggleFavorite(channel)
                    notice = if (was) "Removed from favorites" else "Added to favorites"
                }) else null,
                onMinimizeToMiniPlayer = if (miniPlayer != null && onMinimizeToMiniPlayer != null && channel != null) ({
                    closeOverlay()
                    minimizeToMiniPlayer()
                }) else null,
                onOpenMultiView = if (onOpenMultiView != null && channel != null) ({
                    closeOverlay()
                    onOpenMultiView(channel)
                }) else null,
                onDimScreen = {
                    closeOverlay()
                    audioOnlyDim = true
                },
            )
            PlayerOverlay.SleepTimer -> SleepTimerOverlay(
                controller = activeSleepTimer,
                memory = memory,
                onClose = ::closeOverlay,
            )
        }

        if (audioOnlyDim && overlay == PlayerOverlay.None) {
            var driftStep by remember { mutableIntStateOf(0) }
            LaunchedEffect(Unit) {
                while (true) {
                    delay(60_000L)
                    driftStep = (driftStep + 1) % 4
                }
            }
            val driftX = when (driftStep) { 1 -> 14.dp; 2 -> (-10).dp; 3 -> 8.dp; else -> 0.dp }
            val driftY = when (driftStep) { 1 -> (-10).dp; 2 -> 12.dp; 3 -> 6.dp; else -> 0.dp }
            Box(
                modifier = Modifier
                    .testTag(LIVE_DIM_OVERLAY_TAG)
                    .fillMaxSize()
                    .background(Color(0xFF050505)),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier.offset(x = driftX, y = driftY),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(Spacing.S2),
                ) {
                    Text(
                        channel?.let { PortalText.decodeEntities(it.name) }.orEmpty(),
                        style = Tokens.TitleMedium,
                        color = Color(0xFF9C968E),
                        maxLines = 1,
                    )
                    currentProgName?.let { prog ->
                        Text(
                            PortalText.decodeEntities(prog),
                            style = Tokens.BodyLarge,
                            color = Color(0xFF78736C),
                            maxLines = 1,
                        )
                    }
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.S2),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            if (paused) "Paused" else "Live audio",
                            style = Tokens.Body,
                            color = Color(0xFF78736C),
                        )
                        Text(
                            "Screen dimmed",
                            style = Tokens.Body,
                            color = Color(0xFF605B55),
                        )
                    }
                    OsAudioWaveIcon(tint = Color(0xFF8C857B), size = 34.dp)
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Spacing.S3),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Select to restore picture",
                            style = Tokens.Body,
                            color = Color(0xFF605B55),
                        )
                        Text(
                            "Up / Down changes channel",
                            style = Tokens.Body,
                            color = Color(0xFF605B55),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun androidx.compose.foundation.layout.BoxScope.StatusText(text: String, lifted: Boolean = false) {
    // Lifted above the info banner when that is showing.
    Text(
        text, style = Tokens.BodyLarge, color = Tokens.TextPrimary,
        modifier = Modifier.align(Alignment.BottomCenter).padding(start = Spacing.S4, end = Spacing.S4, top = Spacing.S4, bottom = if (lifted) 260.dp else Spacing.S4)
            .background(Tokens.BgCanvas.copy(alpha = 0.7f)).padding(Spacing.S2),
    )
}

/** Keys the player still handles while the mini channel list is open. */
private fun isMediaKey(key: Key): Boolean =
    key == Key.MediaPlayPause || key == Key.MediaPlay || key == Key.MediaPause || key == Key.MediaRewind || key == Key.MediaFastForward

/** Keys the mini channel list takes (and so keeps from the player's zapping, digits and drawer). */
private fun isMiniKey(key: Key): Boolean =
    key == Key.DirectionUp || key == Key.DirectionDown || key == Key.DirectionLeft || key == Key.DirectionRight ||
        key == Key.Enter || key == Key.NumPadEnter || key == Key.DirectionCenter ||
        key == Key.ChannelUp || key == Key.ChannelDown || key == Key.Menu || key == Key.Captions || key == Key.L || digitOf(key) != null

/** The digit a key stands for (main row or number pad), or null. */
private fun digitOf(key: Key): Char? = when (key) {
    Key.Zero, Key.NumPad0 -> '0'; Key.One, Key.NumPad1 -> '1'; Key.Two, Key.NumPad2 -> '2'
    Key.Three, Key.NumPad3 -> '3'; Key.Four, Key.NumPad4 -> '4'; Key.Five, Key.NumPad5 -> '5'
    Key.Six, Key.NumPad6 -> '6'; Key.Seven, Key.NumPad7 -> '7'; Key.Eight, Key.NumPad8 -> '8'
    Key.Nine, Key.NumPad9 -> '9'
    else -> null
}
