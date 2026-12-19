package io.github.ravindren_sm.openstream.ui.screens

import android.net.Uri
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
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.ui.PlayerView
import androidx.tv.material3.Text
import io.github.ravindren_sm.openstream.data.CatchUpPlayback
import io.github.ravindren_sm.openstream.data.HistoryRecorder
import io.github.ravindren_sm.openstream.data.NoHistory
import io.github.ravindren_sm.openstream.data.PlayTarget
import io.github.ravindren_sm.openstream.data.PlaybackMessages
import io.github.ravindren_sm.openstream.data.PlaybackRecovery
import io.github.ravindren_sm.openstream.data.PlaybackSpeeds
import io.github.ravindren_sm.openstream.data.PosterUrl
import io.github.ravindren_sm.openstream.data.ResumePolicy
import io.github.ravindren_sm.openstream.data.ResumeStore
import io.github.ravindren_sm.openstream.data.SeekRamp
import io.github.ravindren_sm.openstream.data.SleepTimerController
import io.github.ravindren_sm.openstream.data.SleepTimerPreset
import io.github.ravindren_sm.openstream.data.StreamLink
import io.github.ravindren_sm.openstream.data.SubtitleMime
import io.github.ravindren_sm.openstream.data.TimeText
import io.github.ravindren_sm.openstream.data.TrackLabels
import io.github.ravindren_sm.openstream.data.TrackMatcher
import io.github.ravindren_sm.openstream.data.TrackPrefKey
import io.github.ravindren_sm.openstream.data.TrackPreferencesStore
import io.github.ravindren_sm.openstream.data.VodPlayback
import io.github.ravindren_sm.openstream.provider.PortalText
import io.github.ravindren_sm.openstream.ui.components.FocusVariant
import io.github.ravindren_sm.openstream.ui.components.LanguageSubtitlesOverlay
import io.github.ravindren_sm.openstream.ui.components.OsFocusable
import io.github.ravindren_sm.openstream.ui.components.SleepTimerOverlay
import io.github.ravindren_sm.openstream.ui.components.audioChoices
import io.github.ravindren_sm.openstream.ui.components.subtitleChoices
import io.github.ravindren_sm.openstream.ui.focus.FocusMemory
import io.github.ravindren_sm.openstream.ui.focus.trapFocus
import io.github.ravindren_sm.openstream.ui.theme.Radii
import io.github.ravindren_sm.openstream.ui.theme.Spacing
import io.github.ravindren_sm.openstream.ui.theme.Tokens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

const val VOD_SPEED_BADGE_TAG = "vod-speed-badge"
const val VOD_QUICK_BAR_TAG = "vod-quick-bar"
const val VOD_SPEED_BTN_ID = "vod-quick-speed"
const val VOD_SLEEP_BTN_ID = "vod-quick-sleep"
const val VOD_TRACKS_BTN_ID = "vod-quick-tracks"
const val VOD_QUICK_CLOSE_ID = "vod-quick-close"

private sealed interface VodPlaybackState {
    data object Resolving : VodPlaybackState
    data object Playing : VodPlaybackState
    data object Recovering : VodPlaybackState
    data object Ended : VodPlaybackState
    data class Failed(val message: String) : VodPlaybackState
}

private sealed interface UpNextState {
    data object Idle : UpNextState
    data object Prefetching : UpNextState
    data class Ready(val next: PlayTarget) : UpNextState
    data class Countdown(val next: PlayTarget, val secondsLeft: Int) : UpNextState
    data object None : UpNextState
}

private sealed interface VodOverlay {
    data object None : VodOverlay
    data object Tracks : VodOverlay
    data object SleepTimer : VodOverlay
    data object QuickBar : VodOverlay
}

private fun isUpNextVisible(
    playbackState: VodPlaybackState,
    upNext: UpNextState,
    duration: Long,
    position: Long,
): Boolean {
    if (upNext !is UpNextState.Ready && upNext !is UpNextState.Countdown) return false
    return playbackState is VodPlaybackState.Ended ||
        (playbackState is VodPlaybackState.Playing && duration > 0 && duration - position <= UP_NEXT_MILLIS)
}

private const val UP_NEXT_MILLIS = 30_000L          // "Up next" shows in the last 30 s
private const val PREFETCH_MILLIS = 150_000L       // the next episode is looked up in the last 2.5 minutes
private const val AUTO_NEXT_SECONDS = 8            // and starts this long after the end
private const val BIG_SEEK_MILLIS = 30_000L

/**
 * Full-screen movie, episode, and catch-up playback. Left and Right seek by 10 s (rewind and fast-forward
 * keys by 30 s), Down opens the playback speed / sleep timer quick bar, Key.S opens the sleep timer,
 * Menu opens audio & subtitles (persisted per series/movie), and Select or play/pause toggles pause.
 *
 * When [target.kind] is `"CATCHUP"`, stream links resolve via [catchUpPlayback] and resume/history
 * writes are skipped so catch-up streams never pollute Continue Watching.
 */
@androidx.annotation.OptIn(UnstableApi::class)
@Composable
fun VodPlayerScreen(
    target: PlayTarget?,
    playback: VodPlayback,
    resume: ResumeStore,
    memory: FocusMemory,
    portalUrl: String,
    history: HistoryRecorder = NoHistory,
    /** Finds and prepares the episode after the one playing (blocking; null if there is none). Set for episodes only. */
    findNext: ((PlayTarget) -> PlayTarget?)? = null,
    onPlayNext: (PlayTarget) -> Unit = {},
    /** Start the next episode by itself 8 s after the end (the Settings choice). */
    autoPlayNext: Boolean = true,
    modifier: Modifier = Modifier,
    catchUpPlayback: CatchUpPlayback? = null,
    trackPrefs: TrackPreferencesStore? = null,
    sleepTimer: SleepTimerController? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val player = remember { createStreamPlayer(context) }
    val recovery = remember { PlaybackRecovery() }
    // The pending automatic restart after a stream error, cancelled when the title changes or the viewer retries.
    val recoveryJob = remember { arrayOfNulls<Job>(1) }
    var tracks by remember { mutableStateOf(Tracks.EMPTY) }
    var vodOverlay by remember { mutableStateOf<VodOverlay>(VodOverlay.None) }
    var playbackState: VodPlaybackState by remember { mutableStateOf(VodPlaybackState.Resolving) }
    var buffering by remember { mutableStateOf(false) }
    var paused by remember { mutableStateOf(false) }
    var attempt by remember { mutableIntStateOf(0) }
    var overlayTick by remember { mutableIntStateOf(0) }
    var overlayVisible by remember { mutableStateOf(true) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var notice: String? by remember { mutableStateOf(null) }
    var resumeApplied by remember { mutableStateOf(false) }
    var speed by remember { mutableFloatStateOf(1.0f) }
    // The episode that follows: looked for near the end, offered in the last 30 s, started 8 s after the end.
    var upNextState: UpNextState by remember { mutableStateOf(UpNextState.Idle) }
    val id = target?.resumeKey
    // The title playing now. The player listener and the save-on-exit code below are set up once, when the player opens; the
    // next episode changes [target] without reopening the player, so they read this instead of the first title's values
    // (otherwise the next episode's position was saved under the previous episode's name).
    val playing by rememberUpdatedState(target)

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

    LaunchedEffect(speed) {
        player.setPlaybackSpeed(speed)
    }

    fun knownDuration(): Long = player.duration.takeIf { it > 0 } ?: 0L

    /** Saves the position, or forgets it when the title was watched to the end (skipped for CATCHUP). */
    fun savePosition() {
        val t = playing ?: return
        if (t.kind == CatchUpPlayback.KIND_CATCHUP) return
        val key = t.resumeKey
        if (playbackState !is VodPlaybackState.Playing && playbackState !is VodPlaybackState.Recovering) return
        val pos = player.currentPosition
        val dur = knownDuration()
        if (pos > 0) history.record(t, pos, dur)   // Home's Continue watching
        when {
            ResumePolicy.shouldSave(pos, dur) -> resume.put(key, pos)
            dur > 0 && pos > dur - ResumePolicy.NEAR_END_MILLIS -> resume.clear(key)
        }
    }

    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(state: Int) {
                buffering = state == Player.STATE_BUFFERING
                if (state == Player.STATE_READY) {
                    if (playbackState is VodPlaybackState.Recovering) playbackState = VodPlaybackState.Playing
                    if (!resumeApplied) {
                        resumeApplied = true
                        val t = playing
                        if (t != null && t.kind != CatchUpPlayback.KIND_CATCHUP) {
                            val start = ResumePolicy.startPosition(resume.get(t.resumeKey), knownDuration())
                            if (start > 0) { player.seekTo(start); notice = "Resumed at ${TimeText.format(start)}" }
                        }
                    }
                }
                if (state == Player.STATE_ENDED) {
                    playbackState = VodPlaybackState.Ended
                    val done = playing
                    if (done != null && done.kind != CatchUpPlayback.KIND_CATCHUP) {
                        resume.clear(done.resumeKey)
                        history.record(done, knownDuration(), knownDuration())   // finished: leaves Continue watching
                    }
                }
            }
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) { paused = !playWhenReady }
            override fun onTracksChanged(t: Tracks) { tracks = t }
            override fun onPlayerError(error: PlaybackException) {
                io.github.ravindren_sm.openstream.data.AppDiagnostics.log(
                    io.github.ravindren_sm.openstream.data.DiagCategory.PLAYBACK,
                    "vod error code=${error.errorCodeName}",
                )
                if (recovery.shouldRecover(error.errorCode)) {
                    // A momentary failure: pick up again from where it stopped, without the viewer doing anything.
                    playbackState = VodPlaybackState.Recovering
                    recoveryJob[0]?.cancel()
                    recoveryJob[0] = scope.launch { delay(PlaybackRecovery.RETRY_DELAY_MILLIS); player.prepare() }
                    return
                }
                val http = (error.cause as? HttpDataSource.InvalidResponseCodeException)?.responseCode
                playbackState = VodPlaybackState.Failed(PlaybackMessages.forError(error.errorCode, http))
            }
        }
        player.addListener(listener)
        onDispose { savePosition(); player.removeListener(listener); player.release() }
    }

    // Leaving the app: save, and stop the sound. The viewer presses Select to carry on.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, player) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) { savePosition(); player.pause() }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Apply per-series / per-movie audio & subtitle preference once per MediaItem when tracks first arrive.
    val trackKey = target?.let(TrackPrefKey::forTarget)
    var trackPrefApplied by remember(id, attempt) { mutableStateOf(false) }
    LaunchedEffect(tracks, trackKey, id, attempt) {
        if (trackPrefs != null && trackKey != null && !trackPrefApplied && tracks.groups.isNotEmpty()) {
            trackPrefApplied = true
            trackPrefs.get(trackKey)?.let { pref ->
                TrackMatcher.apply(player, tracks, pref)
            }
        }
    }

    LaunchedEffect(id, attempt) {   // id is the resume key
        recoveryJob[0]?.cancel(); recoveryJob[0] = null
        if (target == null) { playbackState = VodPlaybackState.Failed("This title is not available."); return@LaunchedEffect }
        upNextState = UpNextState.Idle
        playbackState = VodPlaybackState.Resolving
        resumeApplied = false
        recovery.reset()
        player.stop()
        val link = withContext(Dispatchers.IO) {
            if (target.kind == CatchUpPlayback.KIND_CATCHUP) {
                catchUpPlayback?.resolve(target) ?: StreamLink.Failed(CatchUpPlayback.UNAVAILABLE)
            } else {
                playback.resolve(target.file)
            }
        }
        when (link) {
            is StreamLink.Failed -> withContext(Dispatchers.Main.immediate) {
                playbackState = VodPlaybackState.Failed(link.message)
            }
            is StreamLink.Ok -> withContext(Dispatchers.Main.immediate) {
                // External subtitle files from the portal ride along with the stream; their addresses never leave memory.
                val subtitles = link.subtitles.mapNotNull { s ->
                    val url = PosterUrl.resolve(s.url, portalUrl) ?: return@mapNotNull null
                    MediaItem.SubtitleConfiguration.Builder(Uri.parse(url))
                        .setMimeType(SubtitleMime.forUrl(url))
                        .setLabel(s.language?.takeIf { it.length > 3 } ?: TrackLabels.languageName(s.language))
                        .setLanguage(s.language?.takeIf { it.length in 2..3 })
                        .build()
                }
                player.setMediaItem(MediaItem.Builder().setUri(link.url).setSubtitleConfigurations(subtitles).build())
                player.prepare()
                player.setPlaybackSpeed(speed)
                player.playWhenReady = true
                paused = false
                playbackState = VodPlaybackState.Playing
            }
        }
    }

    // Progress for the bar; the saved position every 5 s.
    LaunchedEffect(Unit) {
        while (true) { position = player.currentPosition.coerceAtLeast(0); duration = knownDuration(); delay(500) }
    }
    LaunchedEffect(playbackState) {
        if (playbackState is VodPlaybackState.Playing || playbackState is VodPlaybackState.Recovering) {
            while (true) { delay(5_000); savePosition() }
        }
    }

    // Look for the next episode once the last couple of minutes begin (a few portal requests), or at the end if not yet found.
    val isEnded = playbackState is VodPlaybackState.Ended
    val lookForNext = findNext != null && target?.kind == "EPISODE" && (isEnded || (duration > 0 && duration - position <= PREFETCH_MILLIS))
    LaunchedEffect(id, lookForNext) {
        val finder = findNext ?: return@LaunchedEffect
        val current = target ?: return@LaunchedEffect
        if (!lookForNext || upNextState !is UpNextState.Idle) return@LaunchedEffect
        upNextState = UpNextState.Prefetching
        val found = withContext(Dispatchers.IO) { finder(current) }
        upNextState = if (found != null) UpNextState.Ready(found) else UpNextState.None
    }
    val readyNext = when (val s = upNextState) {
        is UpNextState.Ready -> s.next
        is UpNextState.Countdown -> s.next
        else -> null
    }
    LaunchedEffect(isEnded, readyNext?.resumeKey) {
        val next = readyNext ?: return@LaunchedEffect
        if (!isEnded || !autoPlayNext) return@LaunchedEffect
        for (s in AUTO_NEXT_SECONDS downTo 1) {
            upNextState = UpNextState.Countdown(next, s)
            delay(1_000)
        }
        onPlayNext(next)
    }

    LaunchedEffect(overlayTick, paused) { overlayVisible = true; if (!paused) { delay(4_000); overlayVisible = false } }
    LaunchedEffect(notice) { if (notice != null) { delay(3_000); notice = null } }

    LaunchedEffect(playbackState is VodPlaybackState.Failed) {
        withFrameNanos { }
        memory.tryFocus(if (playbackState is VodPlaybackState.Failed) PLAYER_RETRY_ID else PLAYER_SURFACE_ID)
    }

    fun seekBy(delta: Long) {
        val dur = knownDuration()
        var seekTarget = (player.currentPosition + delta).coerceAtLeast(0)
        if (dur > 0) seekTarget = seekTarget.coerceAtMost((dur - 1_000).coerceAtLeast(0))
        player.seekTo(seekTarget)
    }

    // Back closes any overlay first and hands focus back to the player.
    fun closeOverlay() {
        vodOverlay = VodOverlay.None
        scope.launch { withFrameNanos { }; memory.tryFocus(PLAYER_SURFACE_ID) }
    }
    BackHandler(enabled = vodOverlay != VodOverlay.None) { closeOverlay() }

    val requester = remember { memory.requesterFor(PLAYER_SURFACE_ID) }
    DisposableEffect(Unit) { onDispose { memory.release(PLAYER_SURFACE_ID) } }

    Box(
        modifier
            .fillMaxSize()
            .background(Tokens.BgCanvas)
            .focusRequester(requester)
            .onFocusChanged { if (it.isFocused) memory.focusedId = PLAYER_SURFACE_ID }
            .focusable()
            .onKeyEvent { e ->
                if (vodOverlay != VodOverlay.None && e.key == Key.Back) {
                    if (e.type == KeyEventType.KeyUp) closeOverlay()
                    return@onKeyEvent true
                }
                if (e.type != KeyEventType.KeyDown) return@onKeyEvent false
                if (vodOverlay != VodOverlay.None) return@onKeyEvent false
                overlayTick++
                when (e.key) {
                    Key.Menu, Key.Captions, Key.L -> { vodOverlay = VodOverlay.Tracks; true }
                    Key.S -> { vodOverlay = VodOverlay.SleepTimer; true }
                    Key.DirectionDown -> { vodOverlay = VodOverlay.QuickBar; true }
                    Key.DirectionLeft -> { seekBy(-SeekRamp.stepMillis(e.nativeKeyEvent.repeatCount)); true }
                    Key.DirectionRight -> { seekBy(SeekRamp.stepMillis(e.nativeKeyEvent.repeatCount)); true }
                    Key.MediaRewind -> { seekBy(-BIG_SEEK_MILLIS); true }
                    Key.MediaFastForward -> { seekBy(BIG_SEEK_MILLIS); true }
                    Key.MediaPlayPause, Key.P, Key.DirectionCenter, Key.Enter, Key.NumPadEnter -> {
                        // With "Up next" showing, Select starts the next episode instead of pausing.
                        val upNext = readyNext
                        if (upNext != null && isUpNextVisible(playbackState, upNextState, duration, position)) onPlayNext(upNext)
                        else player.playWhenReady = !player.playWhenReady
                        true
                    }
                    Key.MediaPlay -> { player.playWhenReady = true; true }
                    Key.MediaPause -> { player.playWhenReady = false; true }
                    else -> false   // Back and everything else still reach the shell
                }
            },
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                PlayerView(ctx).apply {
                    useController = false
                    isFocusable = false
                    isFocusableInTouchMode = false
                    layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
                    this.player = player
                }
            },
            // Keep the screen on only while a title plays or is starting: paused, failed or finished, the screensaver may start.
            update = { view ->
                view.keepScreenOn = playbackState !is VodPlaybackState.Failed &&
                    playbackState !is VodPlaybackState.Ended && !paused
            },
        )

        val showOsd = overlayVisible && target != null && (playbackState is VodPlaybackState.Playing || playbackState is VodPlaybackState.Recovering || playbackState is VodPlaybackState.Ended)
        AnimatedVisibility(
            visible = showOsd,
            modifier = Modifier.align(Alignment.TopStart).padding(Spacing.SafeHorizontal, Spacing.SafeVertical),
            enter = fadeIn(tween(160)),
            exit = fadeOut(tween(160)),
        ) {
            target?.let { t ->
                Row(
                    horizontalArrangement = Arrangement.spacedBy(Spacing.S2),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        PortalText.decodeEntities(t.title), style = Tokens.TitleMedium, color = Tokens.TextPrimary, maxLines = 1,
                        modifier = Modifier.background(Tokens.BgCanvas.copy(alpha = 0.7f)).padding(Spacing.S2),
                    )
                    if (speed != 1.0f) {
                        Text(
                            PlaybackSpeeds.label(speed),
                            style = Tokens.Mono,
                            color = Tokens.AccentPrimary,
                            modifier = Modifier
                                .testTag(VOD_SPEED_BADGE_TAG)
                                .background(Tokens.BgCanvas.copy(alpha = 0.78f), RoundedCornerShape(Radii.Sm))
                                .padding(horizontal = Spacing.S2, vertical = Spacing.S1),
                        )
                    }
                    activeSleepTimer.formatRemaining()?.let { rem ->
                        Text(
                            "Sleep $rem",
                            style = Tokens.Mono,
                            color = Tokens.TextSecondary,
                            modifier = Modifier
                                .background(Tokens.BgCanvas.copy(alpha = 0.78f), RoundedCornerShape(Radii.Sm))
                                .padding(horizontal = Spacing.S2, vertical = Spacing.S1),
                        )
                    }
                }
            }
        }
        AnimatedVisibility(
            visible = showOsd && vodOverlay == VodOverlay.None,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = fadeIn(tween(160)) + slideInVertically(tween(160, easing = CubicBezierEasing(0.23f, 1f, 0.32f, 1f))) { it / 6 },
            exit = fadeOut(tween(160)) + slideOutVertically(tween(160, easing = CubicBezierEasing(0.23f, 1f, 0.32f, 1f))) { it / 6 },
        ) {
            ProgressBar(position, duration)
        }

        if (readyNext != null && isUpNextVisible(playbackState, upNextState, duration, position)) {
            val countdown = (upNextState as? UpNextState.Countdown)?.secondsLeft ?: 0
            Column(
                Modifier.align(Alignment.BottomEnd).padding(Spacing.SafeHorizontal, Spacing.SafeVertical + 96.dp)
                    .background(Tokens.BgCanvas.copy(alpha = 0.85f)).padding(Spacing.S2),
                verticalArrangement = Arrangement.spacedBy(Spacing.S1),
            ) {
                Text("Up next", style = Tokens.Body, color = Tokens.TextSecondary)
                Text(PortalText.decodeEntities(readyNext.subtitle ?: readyNext.title), style = Tokens.BodyLarge, color = Tokens.TextPrimary, maxLines = 1)
                Text(if (isEnded && countdown > 0 && autoPlayNext) "Starting in $countdown s · Back to stay out" else "OK to play now", style = Tokens.Body, color = Tokens.AccentPrimary)
            }
        }

        when (val state = playbackState) {
            VodPlaybackState.Resolving -> Status("Starting…")
            VodPlaybackState.Recovering -> Status(notice ?: "Recovering…")
            VodPlaybackState.Playing, VodPlaybackState.Ended -> when {
                notice != null -> Status(notice!!)
                paused -> Status("Paused")
                buffering -> Status("Buffering…")
            }
            is VodPlaybackState.Failed -> Column(
                Modifier.align(Alignment.Center).background(Tokens.BgCanvas.copy(alpha = 0.85f)).padding(Spacing.S3),
                verticalArrangement = Arrangement.spacedBy(Spacing.S2),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(state.message, style = Tokens.BodyLarge, color = Tokens.StatusError)
                OsFocusable(id = PLAYER_RETRY_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = { attempt++ }) { _ ->
                    Text("Select to try again", style = Tokens.BodyLarge, color = Tokens.TextPrimary,
                        modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1))
                }
                Text("Back returns to the title.", style = Tokens.Body, color = Tokens.TextSecondary)
            }
        }

        when (vodOverlay) {
            VodOverlay.None -> {}
            VodOverlay.Tracks -> LanguageSubtitlesOverlay(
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
                onOpenSleepTimer = { vodOverlay = VodOverlay.SleepTimer },
                sleepTimerLabel = activeSleepTimer.preset.label,
                speedLabel = PlaybackSpeeds.label(speed),
                onCycleSpeed = {
                    speed = PlaybackSpeeds.next(speed)
                    overlayTick++
                },
            )
            VodOverlay.SleepTimer -> SleepTimerOverlay(
                controller = activeSleepTimer,
                memory = memory,
                onClose = ::closeOverlay,
            )
            VodOverlay.QuickBar -> VodQuickBarOverlay(
                speed = speed,
                sleepLabel = activeSleepTimer.preset.label,
                memory = memory,
                onCycleSpeed = {
                    speed = PlaybackSpeeds.next(speed)
                    overlayTick++
                },
                onOpenSleepTimer = { vodOverlay = VodOverlay.SleepTimer },
                onOpenTracks = { vodOverlay = VodOverlay.Tracks },
                onClose = ::closeOverlay,
            )
        }
    }
}

@Composable
private fun VodQuickBarOverlay(
    speed: Float,
    sleepLabel: String,
    memory: FocusMemory,
    onCycleSpeed: () -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenTracks: () -> Unit,
    onClose: () -> Unit,
) {
    LaunchedEffect(Unit) {
        withFrameNanos { }
        memory.tryFocus(VOD_SPEED_BTN_ID)
    }

    Box(
        modifier = Modifier
            .testTag(VOD_QUICK_BAR_TAG)
            .fillMaxSize()
            .trapFocus()
            .onPreviewKeyEvent { e ->
                when {
                    e.key == Key.Back -> {
                        if (e.type == KeyEventType.KeyUp) onClose()
                        true
                    }
                    e.key == Key.DirectionUp -> {
                        if (e.type == KeyEventType.KeyDown) onClose()
                        true
                    }
                    else -> false
                }
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(Spacing.SafeHorizontal, Spacing.SafeVertical)
                .background(Tokens.Surface1.copy(alpha = 0.96f), RoundedCornerShape(Radii.Lg))
                .padding(Spacing.S2),
            horizontalArrangement = Arrangement.spacedBy(Spacing.S2, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            OsFocusable(id = VOD_SPEED_BTN_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = onCycleSpeed) { _ ->
                Text(
                    "Speed: ${PlaybackSpeeds.label(speed)}",
                    style = Tokens.BodyLarge,
                    color = if (speed != 1.0f) Tokens.AccentPrimary else Tokens.TextPrimary,
                    modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1),
                )
            }
            OsFocusable(id = VOD_SLEEP_BTN_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = onOpenSleepTimer) { _ ->
                Text(
                    "Sleep: $sleepLabel",
                    style = Tokens.BodyLarge,
                    color = Tokens.TextPrimary,
                    modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1),
                )
            }
            OsFocusable(id = VOD_TRACKS_BTN_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = onOpenTracks) { _ ->
                Text(
                    "Audio & Subtitles",
                    style = Tokens.BodyLarge,
                    color = Tokens.TextPrimary,
                    modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1),
                )
            }
            OsFocusable(id = VOD_QUICK_CLOSE_ID, memory = memory, variant = FocusVariant.BUTTON, onSelect = onClose) { _ ->
                Text(
                    "Done",
                    style = Tokens.BodyLarge,
                    color = Tokens.TextSecondary,
                    modifier = Modifier.padding(horizontal = Spacing.S2, vertical = Spacing.S1),
                )
            }
        }
    }
}

@Composable
private fun ProgressBar(position: Long, duration: Long, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().padding(Spacing.SafeHorizontal, Spacing.SafeVertical).background(Tokens.BgCanvas.copy(alpha = 0.7f)).padding(Spacing.S2),
        verticalArrangement = Arrangement.spacedBy(Spacing.S1),
    ) {
        // The position bar with a marker, so it is clear where in the title the viewer is (and where a skip will land).
        androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(20.dp)) {
            val fraction = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
            Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(8.dp).background(Tokens.Surface3)) {
                Box(Modifier.fillMaxHeight().fillMaxWidth(fraction).background(Tokens.AccentPrimary))
            }
            Box(
                Modifier.align(Alignment.CenterStart).offset(x = (maxWidth * fraction - 10.dp).coerceAtLeast(0.dp)).size(20.dp)
                    .background(Tokens.TextPrimary, androidx.compose.foundation.shape.CircleShape),
            )
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(TimeText.format(position), style = Tokens.Mono, color = Tokens.TextPrimary)
            Text("Left / Right: skip · Down: speed & timer · Menu: audio & subtitles", style = Tokens.Body, color = Tokens.TextSecondary)
            Text(if (duration > 0) "-" + TimeText.format((duration - position).coerceAtLeast(0)) + "  of  " + TimeText.format(duration) else "", style = Tokens.Mono, color = Tokens.TextSecondary)
        }
    }
}

@Composable
private fun BoxScope.Status(text: String) {
    Text(
        text, style = Tokens.BodyLarge, color = Tokens.TextPrimary,
        modifier = Modifier.align(Alignment.Center).background(Tokens.BgCanvas.copy(alpha = 0.7f)).padding(Spacing.S2),
    )
}
