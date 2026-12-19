package io.github.ravindren_sm.openstream.data

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.LiveChannel
import io.github.ravindren_sm.openstream.provider.LiveGenre
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlin.coroutines.coroutineContext

/** Which kind of pass [GamesSearch] is running or paused in. */
enum class ScanMode { BACKGROUND, PROGRESSIVE, EXTENDED }

/** Explicit state machine for [GamesSearch] background and on-request passes. */
sealed interface GamesScanState {
    /** No pass is active. [extended] stays true once an extended pass has finished, until a new [GamesSearch.refresh] begins. */
    data class Idle(val extended: Boolean = false) : GamesScanState
    data class Scanning(val mode: ScanMode, val checked: Int, val queued: Int, val current: String) : GamesScanState
    data class Paused(val mode: ScanMode, val checked: Int, val queued: Int) : GamesScanState
}

/**
 * Finds games of the [League]s (NFL, college football, soccer, cricket, Formula 1) on live channels, in one pass. The portal has no bulk guide (get_epg_info answers empty), so each channel's short guide
 * is asked for on its own (about a third of a second, through [GuideLoader]). A full pass over the likely channels takes a few
 * minutes, so the app runs it in the background (see the shell: never while something is playing) and keeps the answer:
 *
 * - A pass ([refresh]) reads, most likely channels first: channels whose name says NFL (the portal's name search) and every
 *   channel in a group named for the NFL; every channel in the other leagues' own groups (see [Leagues.isLeagueGroup]; a group
 *   whose first 8 channels have no guide at all is dropped, see [DeadGroupGuard]); the sports groups named for the US carriers (ESPN+, Paramount+, Peacock, DAZN);
 *   the network channels (FOX, CBS, NBC, ABC, ESPN, TSN...) in the US, local and English groups and in the other sports groups.
 * - A pass can be cancelled (playback started) and resumed: channels already read in this pass are not read again.
 * - The listings shown stay those of the last finished pass until the next one finishes, so the list does not empty and refill.
 *   On the very first pass (nothing saved yet) results appear as they are found.
 * - [extended] adds every other sports group on request ("Check more channels").
 * - Listings are saved ([encode] / [decode]) so a restart shows them at once; [current] drops ended programmes and marks the
 *   ones now on as live.
 *
 * Copies of one channel that differ only by quality ("4K", "HD", "RAW") are read once. Compose state; [refresh] blocks on portal
 * calls, so call it from a background coroutine.
 */
class GamesSearch(
    private val catalog: LiveCatalog,
    private val loader: GuideLoader,
    private val nowSec: () -> Long = { System.currentTimeMillis() / 1000 },
    /** Called with the encoded listings after each finished pass (the shell writes them to the app's private storage). */
    private val save: (String) -> Unit = {},
) {
    /** The listings to show: the last finished pass (or, on a first pass, what has been found so far). */
    var listings: List<SportsLogic.NflListing> by mutableStateOf(emptyList())
        private set
    /** Current state of the scan pass (idle, actively scanning, or paused after cancellation). */
    var scanState: GamesScanState by mutableStateOf(GamesScanState.Idle())
        private set
    /** When the last pass finished (epoch milliseconds), or 0 if none has. */
    var finishedAt: Long by mutableLongStateOf(0L)
        private set

    val checked: Int
        get() = when (val s = scanState) {
            is GamesScanState.Scanning -> s.checked
            is GamesScanState.Paused -> s.checked
            is GamesScanState.Idle -> 0
        }
    val queued: Int
        get() = when (val s = scanState) {
            is GamesScanState.Scanning -> s.queued
            is GamesScanState.Paused -> s.queued
            is GamesScanState.Idle -> 0
        }
    /** What is being read now, for the status line ("SPORTS | ESPN+"); empty when no pass is running. */
    val current: String
        get() = (scanState as? GamesScanState.Scanning)?.current.orEmpty()
    /** True while a pass is under way (it may be paused, for example during playback). */
    val running: Boolean
        get() = scanState !is GamesScanState.Idle
    /** True once the extended stage (every other sports group) has run or is running. */
    val extended: Boolean
        get() = when (val s = scanState) {
            is GamesScanState.Idle -> s.extended
            is GamesScanState.Scanning -> s.mode == ScanMode.EXTENDED
            is GamesScanState.Paused -> s.mode == ScanMode.EXTENDED
        }

    /** One pass at a time: the background refresh and "Check more channels" never run together. */
    private val lock = Mutex()
    private val seenKeys = HashSet<String>()
    private val groupChannels = HashMap<String, List<LiveChannel>>()
    private var found: List<SportsLogic.NflListing> = emptyList()

    /**
     * True when results should appear as they are found: on the very first pass, and on a pass that started when nothing
     * saved was still on (the last finished pass is so old that every programme in it has ended). Keeping such a list until the
     * pass finishes would show an empty page for minutes; a run once showed a five-day-old, all-ended list as "no games".
     */
    val progressive: Boolean
        get() = when (val s = scanState) {
            is GamesScanState.Scanning -> s.mode == ScanMode.PROGRESSIVE
            is GamesScanState.Paused -> s.mode == ScanMode.PROGRESSIVE
            is GamesScanState.Idle -> false
        }

    /** Time for a new pass: none has finished, or the last one is older than [everyMillis]. */
    fun due(everyMillis: Long = REFRESH_MILLIS, nowMillis: Long = System.currentTimeMillis()) = finishedAt == 0L || nowMillis - finishedAt >= everyMillis

    /** True when the saved results are no use (none yet, or every programme in them has ended): the screen says so. */
    fun stale(now: Long = nowSec()): Boolean = finishedAt == 0L || current(now).isEmpty()

    /** The listings at [now]: ended programmes dropped, the ones on now marked live. */
    fun current(now: Long = nowSec()): List<SportsLogic.NflListing> = SportsLogic.order(
        listings.filter { (it.programme?.stopSec ?: Long.MAX_VALUE) > now }
            .map { l -> SportsLogic.NflListing(l.channel, l.programme, live = (l.programme?.startSec ?: 0L) <= now, game = l.game, league = l.league) },
    )

    /** Shows listings saved by an earlier run of the app (see [decode]); ignored once a pass has produced results. */
    fun restore(saved: List<SportsLogic.NflListing>, savedAt: Long) {
        if (listings.isEmpty() && finishedAt == 0L && saved.isNotEmpty()) { listings = saved; finishedAt = savedAt }
    }

    /** Runs (or resumes) a pass over the likely channels. Cancellable between channels; a cancelled pass resumes where it stopped. */
    suspend fun refresh(genres: List<LiveGenre>) = lock.withLock {
        val state = scanState
        // Two callers can queue on the lock (the background loop, and Sports opened before any result): the second one finds
        // a pass that has just finished and does nothing.
        if (state is GamesScanState.Idle && finishedAt != 0L && System.currentTimeMillis() - finishedAt < 60_000) return@withLock
        val (mode, startChecked, startQueued) = when (state) {
            is GamesScanState.Paused -> Triple(state.mode, state.checked, state.queued)
            is GamesScanState.Scanning -> Triple(state.mode, state.checked, state.queued)
            is GamesScanState.Idle -> {
                seenKeys.clear(); groupChannels.clear(); found = emptyList()
                val nextMode = if (finishedAt == 0L || current().isEmpty()) ScanMode.PROGRESSIVE else ScanMode.BACKGROUND
                if (nextMode == ScanMode.PROGRESSIVE) listings = emptyList()
                Triple(nextMode, 0, 0)
            }
        }
        scanState = GamesScanState.Scanning(mode, startChecked, startQueued, "channels named NFL")
        try {
            checkAll(searchByName("NFL"))
            for (g in genres.filter { SportsLogic.isNflChannel(it.title) }) scanGroup(g, networksOnly = false)
            for (g in genres.filter { Leagues.isLeagueGroup(it.title) && !SportsLogic.isNflChannel(it.title) }) scanGroup(g, networksOnly = false)
            for (g in genres.filter { Leagues.scan(it.title) == SportsLogic.NflScan.ALL_CHANNELS && isCarrierGroup(it.title) && !Leagues.isLeagueGroup(it.title) }) scanGroup(g, networksOnly = false)
            for (g in genres.filter { Leagues.scan(it.title) == SportsLogic.NflScan.NETWORKS_ONLY }) scanGroup(g, networksOnly = true)
            // The network channels (ESPN, FOX Sports, CBS Sports, NFL Network...) of the general sports groups, such as one plainly
            // called "SPORTS"; the rest of those groups waits for [extend].
            for (g in otherSportsGroups(genres)) scanGroup(g, networksOnly = true)
            finish(extended = mode == ScanMode.EXTENDED)
        } catch (e: CancellationException) {
            pauseCurrentScan()
            throw e
        }
    }

    /** Reads every other sports group too (slower; on request). Adds to the current listings. */
    suspend fun extend(genres: List<LiveGenre>) = lock.withLock {
        val (startChecked, startQueued) = when (val s = scanState) {
            is GamesScanState.Paused -> if (s.mode == ScanMode.EXTENDED) s.checked to s.queued else 0 to 0
            is GamesScanState.Scanning -> s.checked to s.queued
            is GamesScanState.Idle -> 0 to 0
        }
        found = listings
        scanState = GamesScanState.Scanning(ScanMode.EXTENDED, startChecked, startQueued, "")
        try {
            for (g in otherSportsGroups(genres)) scanGroup(g, networksOnly = false)
            finish(extended = true)
        } catch (e: CancellationException) {
            pauseCurrentScan()
            throw e
        }
    }

    private fun finish(extended: Boolean) {
        listings = SportsLogic.order(found)
        scanState = GamesScanState.Idle(extended = extended)
        finishedAt = System.currentTimeMillis()
        save(encode(listings, finishedAt))
    }

    private fun pauseCurrentScan() {
        val s = scanState
        if (s is GamesScanState.Scanning) {
            scanState = GamesScanState.Paused(s.mode, s.checked, s.queued)
        }
    }

    private fun updateScanning(transform: (GamesScanState.Scanning) -> GamesScanState.Scanning) {
        val s = scanState
        if (s is GamesScanState.Scanning) scanState = transform(s)
    }

    private fun otherSportsGroups(genres: List<LiveGenre>) =
        genres.filter { Leagues.scan(it.title) == SportsLogic.NflScan.ALL_CHANNELS && !isCarrierGroup(it.title) && !Leagues.isLeagueGroup(it.title) && !SportsLogic.isNflChannel(it.title) }

    private fun isCarrierGroup(title: String) = SportsLogic.isNetworkChannel(title) || title.uppercase().let { t -> listOf("ESPN", "PARAMOUNT", "PEACOCK", "DAZN", "PRIME", "NETFLIX").any { it in t } }

    private fun searchByName(query: String): List<LiveChannel> {
        val out = ArrayList<LiveChannel>()
        var page = 1
        while (page <= 5) {
            val r = catalog.search(query, page)
            if (r !is CatalogResult.Ok) break
            out += r.value.items
            if (!r.value.hasMore(out.size)) break
            page++
        }
        return out.filter { SportsLogic.isNflChannel(it.name) }
    }

    private suspend fun scanGroup(g: LiveGenre, networksOnly: Boolean) {
        updateScanning { it.copy(current = g.title) }
        val channels = groupChannels[g.id] ?: run {
            val list = ArrayList<LiveChannel>()
            var page = 1
            while (page <= 40) {
                coroutineContext.ensureActive()
                when (val r = catalog.channels(g.id, page)) {
                    is CatalogResult.Ok -> { list += r.value.items; if (!r.value.hasMore(list.size) || r.value.items.isEmpty()) break }
                    is CatalogResult.Failed -> break
                }
                page++
            }
            list.also { groupChannels[g.id] = it }
        }
        checkAll(if (networksOnly) channels.filter { SportsLogic.isNetworkChannel(it.name) } else channels, DeadGroupGuard())
    }

    private suspend fun checkAll(channels: List<LiveChannel>, guard: DeadGroupGuard? = null) {
        // Keys are claimed only once a channel has been read, so a pass cancelled mid-group reads the rest when it resumes.
        val fresh = channels.filter { SportsLogic.channelKey(it.name) !in seenKeys }.distinctBy { SportsLogic.channelKey(it.name) }
        updateScanning { it.copy(queued = it.queued + fresh.size) }
        for (ch in fresh) {
            coroutineContext.ensureActive()
            val programmes = loader.load(ch)
            seenKeys += SportsLogic.channelKey(ch.name)
            updateScanning { it.copy(checked = it.checked + 1) }
            if (programmes != null) {
                val hits = Leagues.listings(ch, programmes, nowSec())
                if (hits.isNotEmpty()) {
                    found = SportsLogic.order(found + hits)
                    if (progressive || extended) listings = found
                }
            }
            // A group with no guide at all (numbered event slots) is not worth the rest of its channels.
            if (guard != null && guard.feed(programmes, ch.name)) break
        }
    }

    companion object {
        /** How old the last finished pass may be before a new one runs (the guides reach only a few hours ahead). */
        const val REFRESH_MILLIS = 60 * 60_000L

        private val json = Json { ignoreUnknownKeys = true }

        /** The listings of one league. */
        fun forLeague(list: List<SportsLogic.NflListing>, league: League): List<SportsLogic.NflListing> = Leagues.forLeague(list, league)

        /**
         * The listings as JSON for the app's private storage: channel id, number, name and play command (needed to play it; the
         * same command the saved title index keeps), and the programme's title, times and whether it is a game.
         */
        fun encode(listings: List<SportsLogic.NflListing>, savedAt: Long): String = buildJsonObject {
            put("savedAt", savedAt)
            put("listings", buildJsonArray {
                listings.forEach { l ->
                    add(buildJsonObject {
                        put("id", l.channel.id); put("number", l.channel.number); put("name", l.channel.name); l.channel.cmd?.let { put("cmd", it) }
                        put("game", l.game); put("league", l.league.name)
                        l.programme?.let { p -> put("title", p.name); put("start", p.startSec); put("stop", p.stopSec) }
                    })
                }
            })
        }.toString()

        /** Reads [encode]'s output; an unreadable file gives nothing. */
        fun decode(text: String): Pair<List<SportsLogic.NflListing>, Long> = try {
            val root = json.parseToJsonElement(text) as JsonObject
            val savedAt = (root["savedAt"] as? JsonPrimitive)?.longOrNull ?: 0L
            val list = (root["listings"] as? JsonArray).orEmpty().mapNotNull { e ->
                val o = e as? JsonObject ?: return@mapNotNull null
                fun s(k: String) = (o[k] as? JsonPrimitive)?.contentOrNull
                fun n(k: String) = (o[k] as? JsonPrimitive)?.longOrNull
                val id = s("id") ?: return@mapNotNull null
                val ch = LiveChannel(id, s("number").orEmpty(), s("name").orEmpty(), s("cmd"))
                val title = s("title"); val start = n("start"); val stop = n("stop")
                val p = if (title != null && start != null && stop != null) EpgProgramme(title, null, null, start, stop) else null
                // Files from before the leagues have no "league": those are NFL. An unknown name (a newer file) drops the listing.
                val league = s("league")?.let { n -> League.entries.firstOrNull { it.name == n } ?: return@mapNotNull null } ?: League.NFL
                SportsLogic.NflListing(ch, p, live = false, game = (o["game"] as? JsonPrimitive)?.booleanOrNull == true, league = league)
            }
            list to savedAt
        } catch (_: Exception) { emptyList<SportsLogic.NflListing>() to 0L }
    }
}
