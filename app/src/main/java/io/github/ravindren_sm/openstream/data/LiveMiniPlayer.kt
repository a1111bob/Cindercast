package io.github.ravindren_sm.openstream.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.exoplayer.ExoPlayer
import io.github.ravindren_sm.openstream.nav.Route
import io.github.ravindren_sm.openstream.provider.LiveChannel

/**
 * Minimal player lifecycle handle so [LiveMiniPlayerController] can drive playback and release
 * resources in unit tests without constructing an Android [ExoPlayer].
 */
interface MiniPlayerHandle {
    fun play()
    fun pause()
    fun setMuted(muted: Boolean)
    fun release()
}

/** [MiniPlayerHandle] backed by a live Media3 [ExoPlayer] instance. */
class ExoPlayerMiniHandle(val player: ExoPlayer) : MiniPlayerHandle {
    override fun play() { player.playWhenReady = true }
    override fun pause() { player.playWhenReady = false }
    override fun setMuted(muted: Boolean) { player.volume = if (muted) 0f else 1f }
    override fun release() { player.release() }
}

/** Ownership payload handed back when expanding from [CornerMiniPlayer] to [LivePlayerScreen]. */
class ClaimedMiniPlayer(
    val channel: LiveChannel,
    val sourceChannels: List<LiveChannel>,
    val sourceIndex: Int,
    /** In-memory stream URL only; never logged or persisted. */
    val streamUrl: String?,
    val player: ExoPlayer?,
    val handle: MiniPlayerHandle?,
    val isPaused: Boolean,
) {
    override fun toString(): String = "ClaimedMiniPlayer(channel=${channel.id}, index=$sourceIndex, paused=$isPaused)"
}

/**
 * Coordinates the single active live stream across full-screen [LivePlayerScreen] and the
 * [CornerMiniPlayer] overlay so minimizing or re-expanding hands off the running [ExoPlayer]
 * without redundant `create_link` portal calls.
 *
 * Enforces the single-connection and memory invariants by releasing immediately on [stop],
 * navigation into [Route.VOD_PLAYER] or [Route.MULTI_VIEW], lifecycle `ON_STOP`, or a portal
 * configuration change (`portalEpoch`). [streamUrl] stays strictly in memory and is omitted
 * from [toString].
 */
class LiveMiniPlayerController {
    var activeChannel: LiveChannel? by mutableStateOf(null)
        private set
    var sourceChannels: List<LiveChannel> by mutableStateOf(emptyList())
        private set
    var sourceIndex: Int by mutableIntStateOf(-1)
        private set
    var streamUrl: String? by mutableStateOf(null)
        private set
    var isPaused: Boolean by mutableStateOf(false)
        private set
    var portalEpoch: Int by mutableIntStateOf(0)
        private set

    val isActive: Boolean get() = activeChannel != null

    var player: ExoPlayer? = null
        private set
    private var handle: MiniPlayerHandle? = null

    /**
     * Activates or updates the corner mini-player with an already-playing [ExoPlayer] (or a
     * test [handle]), avoiding a second stream resolution. Any previously retained distinct
     * player handle is released first.
     */
    fun startOrUpdate(
        channel: LiveChannel,
        channels: List<LiveChannel>,
        index: Int,
        streamUrl: String?,
        player: ExoPlayer? = null,
        handle: MiniPlayerHandle? = player?.let(::ExoPlayerMiniHandle),
        paused: Boolean = false,
    ) {
        val prev = this.handle
        if (prev != null && prev !== handle && (player == null || this.player !== player)) {
            prev.release()
        }
        this.activeChannel = channel
        this.sourceChannels = channels
        this.sourceIndex = index
        this.streamUrl = streamUrl
        this.isPaused = paused
        this.player = player
        this.handle = handle
        handle?.setMuted(false)
        if (paused) handle?.pause() else handle?.play()
    }

    /**
     * Transfers ownership of the running player back to [LivePlayerScreen] when expanding to full
     * screen, clearing mini-player overlay state without releasing the [ExoPlayer].
     *
     * Returns `null` if [channelId] is null, the mini-player is inactive, or neither the active
     * channel (including a fallback/version feed) nor the originating source slot matches [channelId].
     */
    fun claimForFullScreen(channelId: String? = null): ClaimedMiniPlayer? {
        if (channelId == null) return null
        val ch = activeChannel ?: return null
        val sourceId = sourceChannels.getOrNull(sourceIndex)?.id
        if (ch.id != channelId && sourceId != channelId) return null
        val claimed = ClaimedMiniPlayer(
            channel = ch,
            sourceChannels = sourceChannels,
            sourceIndex = sourceIndex,
            streamUrl = streamUrl,
            player = player,
            handle = handle,
            isPaused = isPaused,
        )
        clearFieldsOnly()
        return claimed
    }

    fun togglePause() {
        if (!isActive) return
        setPaused(!isPaused)
    }

    @JvmName("applyPaused")
    fun setPaused(paused: Boolean) {
        if (!isActive) return
        isPaused = paused
        if (paused) handle?.pause() else handle?.play()
    }

    /** Stops playback, releases the retained player immediately, and clears all mini-player state. */
    fun stop() {
        handle?.release()
        clearFieldsOnly()
    }

    /** Releases immediately when navigating into another player screen ([Route.VOD_PLAYER], [Route.MULTI_VIEW]). */
    fun onRouteChanged(route: Route) {
        if (route == Route.VOD_PLAYER || route == Route.MULTI_VIEW) {
            stop()
        }
    }

    /** Releases immediately when the app leaves the foreground (`Lifecycle.Event.ON_STOP`). */
    fun onLifecycleStop() {
        stop()
    }

    /** Releases immediately when the configured portal changes. */
    fun onPortalEpochChanged(epoch: Int) {
        if (epoch != portalEpoch) {
            portalEpoch = epoch
            stop()
        }
    }

    private fun clearFieldsOnly() {
        handle = null
        player = null
        activeChannel = null
        sourceChannels = emptyList()
        sourceIndex = -1
        streamUrl = null
        isPaused = false
    }

    override fun toString(): String =
        "LiveMiniPlayerController(active=$isActive, channel=${activeChannel?.id}, index=$sourceIndex, paused=$isPaused)"
}
