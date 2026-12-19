package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.EpgProgramme
import io.github.ravindren_sm.openstream.provider.LiveChannel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.concurrent.ConcurrentHashMap

/** What is on a channel now and next, from a list of its programmes. Plain Kotlin, tested without Android. */
object GuideLogic {
    class NowNext(val now: EpgProgramme?, val next: EpgProgramme?)

    fun nowAndNext(programmes: List<EpgProgramme>, nowSec: Long): NowNext {
        val ordered = programmes.sortedBy { it.startSec }
        val now = ordered.lastOrNull { it.startSec <= nowSec && nowSec < it.stopSec }
        val next = ordered.firstOrNull { it.startSec >= (now?.stopSec ?: nowSec) && it.startSec > nowSec - 1 && it !== now }
        return NowNext(now, next)
    }

    /** 0 to 1: how far through the programme [nowSec] is. */
    fun progress(p: EpgProgramme, nowSec: Long): Float = ((nowSec - p.startSec).toFloat() / p.durationSec.coerceAtLeast(1)).coerceIn(0f, 1f)
}

/**
 * Reads a channel's short guide from the portal (one request each, about a quarter of a second) and keeps it for
 * [ttlMillis]. Also supports date-aware `get_simple_data_table` loading/caching for past days on `tv_archive` channels.
 * Blocking: call off the main thread. A channel with no guide is remembered too, so it is not asked again.
 */
class GuideLoader(
    private val session: PortalSession,
    private val ttlMillis: Long = 10 * 60_000,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val maxGuideEntries: Int = MAX_GUIDE_ENTRIES,
    private val maxArchiveEntries: Int = MAX_ARCHIVE_ENTRIES,
) {
    private class Entry(val channel: LiveChannel, val programmes: List<EpgProgramme>?, val at: Long)
    private val cache = ConcurrentHashMap<String, Entry>()
    private val archiveCache = ConcurrentHashMap<String, Entry>()

    /** Keeps the screens' background loads to one request at a time (see [loadQueued]). */
    private val gate = Mutex()

    /** A channel and the programmes the loader holds for it (empty when it has no guide). */
    class CachedGuide(val channel: LiveChannel, val programmes: List<EpgProgramme>)

    /**
     * A read-only copy of every guide the loader holds (fresh or not; stale ones are harmless for a search, which ignores
     * programmes that have ended). Channels remembered as having no guide are left out. Safe to call from any thread.
     */
    fun cachedGuides(): List<CachedGuide> = cache.values.mapNotNull { e -> e.programmes?.takeIf { it.isNotEmpty() }?.let { CachedGuide(e.channel, it) } }

    /** The fresh cached programmes of a channel without asking the portal: null when not cached (or stale); empty when it has no guide. Safe on the main thread. */
    fun peek(channelId: String): List<EpgProgramme>? = cache[channelId]?.takeIf { nowMillis() - it.at < ttlMillis }?.programmes

    /** Fresh cached programmes for [channelId], merged with any fresh archive-date caches for [dates]. */
    fun peekWithArchive(channelId: String, dates: List<String> = emptyList()): List<EpgProgramme>? {
        val short = peek(channelId)
        val archiveLists = dates.mapNotNull { d ->
            archiveCache[archiveKey(channelId, d)]?.takeIf { nowMillis() - it.at < ttlMillis }?.programmes
        }
        if (short == null && archiveLists.isEmpty()) return null
        return mergeProgrammes(*(listOfNotNull(short) + archiveLists).toTypedArray())
    }

    /**
     * Like [load] but from a coroutine, and one request at a time across every caller (the grid's rows, the programme search):
     * a caller waiting its turn that is cancelled (a row scrolled away) never sends its request. Cached answers return at once.
     */
    suspend fun loadQueued(channel: LiveChannel): List<EpgProgramme>? {
        peek(channel.id)?.let { return it }
        return gate.withLock { withContext(Dispatchers.IO) { load(channel) } }
    }

    /** Cached programmes if fresh, else asked for. Null when the portal could not be asked (not connected or an error): worth trying later. */
    fun load(channel: LiveChannel): List<EpgProgramme>? {
        cache[channel.id]?.let { if (nowMillis() - it.at < ttlMillis) return it.programmes }
        var parsed: List<EpgProgramme>? = null
        val result = session.withSession { m -> m.call { c -> val (r, p) = c.epgProgrammes(channel.id, PROGRAMMES); parsed = p; r } } ?: return null
        if (!result.ok) return null
        val list = parsed.orEmpty()
        cache[channel.id] = Entry(channel, list, nowMillis())
        evictIfNeeded(cache, maxGuideEntries)
        return list
    }

    /**
     * Loads and caches one calendar date (`YYYY-MM-DD`) of a `tv_archive` channel's EPG via `get_simple_data_table`.
     * Returns null when not connected or the first page fails; otherwise returns the deduplicated sorted programmes for [date].
     */
    fun loadArchiveDate(channel: LiveChannel, date: String, maxPages: Int = MAX_ARCHIVE_PAGES): List<EpgProgramme>? {
        val key = archiveKey(channel.id, date)
        archiveCache[key]?.let { if (nowMillis() - it.at < ttlMillis) return it.programmes }

        val collected = ArrayList<EpgProgramme>()
        val seenKeys = HashSet<String>()
        for (page in 1..maxPages) {
            var parsed: List<EpgProgramme>? = null
            val result = session.withSession { m ->
                m.call { c -> val (r, p) = c.epgDataTable(channel.id, date, page); parsed = p; r }
            } ?: return if (page == 1) null else break
            if (!result.ok) return if (page == 1) null else break
            val pageItems = parsed.orEmpty()
            if (pageItems.isEmpty()) break
            var added = 0
            for (p in pageItems) {
                val pKey = "${p.startSec}:${p.stopSec}:${p.name}"
                if (seenKeys.add(pKey)) {
                    collected += p
                    added++
                }
            }
            if (added == 0) break
        }
        val sorted = mergeProgrammes(collected)
        archiveCache[key] = Entry(channel, sorted, nowMillis())
        evictIfNeeded(archiveCache, maxArchiveEntries)
        return sorted
    }

    /**
     * Coroutine-friendly loader that fetches any uncached past-day EPG tables for `[fromSec, toSec]` when [channel.tvArchive]
     * is true, merges them with the channel's short EPG, and returns the combined timeline.
     */
    suspend fun loadArchiveWindowQueued(
        channel: LiveChannel,
        fromSec: Long,
        toSec: Long,
        zone: TimeZone = TimeZone.getDefault(),
    ): List<EpgProgramme>? {
        if (!channel.tvArchive || channel.tvArchiveDurationHours <= 0) return loadQueued(channel)
        val dates = archiveDatesForWindow(fromSec, toSec, zone)
        val allCached = peek(channel.id) != null && dates.all { d ->
            archiveCache[archiveKey(channel.id, d)]?.takeIf { nowMillis() - it.at < ttlMillis } != null
        }
        if (allCached) return peekWithArchive(channel.id, dates)

        return gate.withLock {
            withContext(Dispatchers.IO) {
                val short = load(channel)
                val tables = dates.mapNotNull { d -> loadArchiveDate(channel, d) }
                if (short == null && tables.isEmpty()) null
                else mergeProgrammes(*(listOfNotNull(short) + tables).toTypedArray())
            }
        }
    }

    /** Drops expired entries from both the short guide and archive date caches. */
    fun trimStale() {
        val now = nowMillis()
        cache.entries.removeIf { now - it.value.at >= ttlMillis }
        archiveCache.entries.removeIf { now - it.value.at >= ttlMillis }
    }

    private fun evictIfNeeded(map: ConcurrentHashMap<String, Entry>, maxEntries: Int) {
        if (map.size <= maxEntries) return
        val now = nowMillis()
        map.entries.removeIf { now - it.value.at >= ttlMillis }
        if (map.size <= maxEntries) return
        val overflow = map.size - maxEntries
        map.entries.sortedBy { it.value.at }.take(overflow).forEach { (k, _) -> map.remove(k) }
    }

    companion object {
        const val MAX_GUIDE_ENTRIES = 400
        const val MAX_ARCHIVE_ENTRIES = 80
        private const val MAX_ARCHIVE_PAGES = 6

        private fun archiveKey(channelId: String, date: String) = "$channelId:$date"

        /** `YYYY-MM-DD` calendar dates spanning `[fromSec, toSec]` in [zone] (API 25+ compatible without `java.time`). */
        fun archiveDatesForWindow(fromSec: Long, toSec: Long, zone: TimeZone = TimeZone.getDefault()): List<String> {
            val lo = minOf(fromSec, toSec)
            val hi = maxOf(fromSec, toSec)
            val fmt = SimpleDateFormat("yyyy-MM-dd", Locale.US).apply { timeZone = zone }
            val cal = Calendar.getInstance(zone, Locale.US).apply {
                timeInMillis = lo * 1000L
                set(Calendar.HOUR_OF_DAY, 0)
                set(Calendar.MINUTE, 0)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }
            val endDay = fmt.format(java.util.Date(hi * 1000L))
            val out = ArrayList<String>()
            var guard = 0
            while (guard++ < 31) {
                val d = fmt.format(cal.time)
                out += d
                if (d == endDay) break
                cal.add(Calendar.DAY_OF_MONTH, 1)
            }
            return out
        }

        /**
         * Merges programme lists (e.g., short EPG + `get_simple_data_table`), deduping entries that share the same
         * `(startSec, stopSec)` by preferring whichever carries archive metadata (`markArchive`, `archiveCmd`, or `id`).
         */
        fun mergeProgrammes(vararg lists: List<EpgProgramme>): List<EpgProgramme> {
            val bySpan = LinkedHashMap<Pair<Long, Long>, EpgProgramme>()
            for (list in lists) {
                for (p in list) {
                    val key = p.startSec to p.stopSec
                    val prev = bySpan[key]
                    if (prev == null || scoreMetadata(p) > scoreMetadata(prev)) {
                        bySpan[key] = p
                    }
                }
            }
            return bySpan.values.sortedBy { it.startSec }
        }

        private fun scoreMetadata(p: EpgProgramme): Int {
            var s = 0
            if (p.markArchive) s += 4
            if (!p.archiveCmd.isNullOrBlank()) s += 2
            if (!p.id.isNullOrBlank()) s += 1
            return s
        }
    }
}

/**
 * Programmes asked for per channel: enough to reach the evening (the NFL search looks for tonight's game), at the same one
 * request per channel as a shorter list.
 */
private const val PROGRAMMES = 10
