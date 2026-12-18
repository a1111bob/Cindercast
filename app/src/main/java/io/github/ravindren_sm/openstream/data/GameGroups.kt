package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.PortalText
import kotlin.math.abs

/** One game and every channel listing that carries it. */
class GameGroup(val key: String, val title: String, val teams: Set<String>, val feeds: List<SportsLogic.NflListing>) {
    val live: Boolean get() = feeds.any { it.live }
    val startSec: Long get() = feeds.minOf { it.programme?.startSec ?: 0L }
    val stopSec: Long get() = feeds.maxOf { it.programme?.stopSec ?: 0L }
}

/**
 * The guide lists a big game once per channel, a dozen rows for one match. This puts them together: by the two teams named,
 * and for a listing that names fewer ("Monday Night Football") by the one game starting at about the same time. When
 * several games could be meant it stays on its own, so nothing is filed under the wrong match. Plain Kotlin.
 */
object GameGroups {
    /** Two listings of one game may be this far apart (some guides include the pre-game half hour). */
    private const val SLACK_SEC = 45 * 60L

    private class Bucket(var teams: Set<String>, val start: Long, val generic: String) {
        val feeds = mutableListOf<SportsLogic.NflListing>()
    }

    private fun name(l: SportsLogic.NflListing) = PortalText.decodeEntities(l.programme?.name.orEmpty())
    private fun start(l: SportsLogic.NflListing) = l.programme?.startSec ?: 0L

    /** The two teams of a listing, from its title or else its description; fewer when neither names exactly two. */
    private fun teams(l: SportsLogic.NflListing): Set<String> {
        val inName = SportsLogic.teamsIn(name(l))
        if (inName.size == 2) return inName
        val inText = SportsLogic.teamsIn(PortalText.decodeEntities(l.programme?.description.orEmpty()))
        return if (inText.size == 2 && inText.containsAll(inName)) inText else inName
    }

    /** The games among [listings] (shows are left out), in the order they first appear. */
    fun group(listings: List<SportsLogic.NflListing>): List<GameGroup> {
        val games = listings.withIndex().filter { it.value.game }
        val buckets = mutableListOf<Pair<Int, Bucket>>()
        val rest = mutableListOf<IndexedValue<SportsLogic.NflListing>>()
        for (g in games) {
            val t = teams(g.value)
            if (t.size != 2) { rest += g; continue }
            val b = buckets.firstOrNull { it.second.teams == t && abs(it.second.start - start(g.value)) <= 4 * SLACK_SEC }?.second
                ?: Bucket(t, start(g.value), "").also { buckets += g.index to it }
            b.feeds += g.value
        }
        val named = buckets.map { it.second }
        for (g in rest) {
            val one = teams(g.value)
            val near = named.filter { abs(it.start - start(g.value)) <= SLACK_SEC && it.teams.containsAll(one) }
            val title = SportsLogic.words(name(g.value)).joinToString(" ")
            val b = near.singleOrNull()
                ?: buckets.firstOrNull { it.second.generic == title && abs(it.second.start - start(g.value)) <= SLACK_SEC }?.second
                ?: Bucket(one, start(g.value), title).also { buckets += g.index to it }
            b.feeds += g.value
        }
        return buckets.sortedBy { it.first }.map { (_, b) ->
            // The title most feeds use among those naming both teams.
            val full = b.feeds.map { name(it) }.filter { b.teams.size == 2 && SportsLogic.teamsIn(it) == b.teams }
            val title = full.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: name(b.feeds.first())
            val key = (if (b.teams.size == 2) b.teams.sorted().joinToString("-") else b.generic) + "@" + b.start / (6 * 3600)
            GameGroup(key, title, b.teams, b.feeds.sortedWith(compareBy({ it.channel.number.toIntOrNull() ?: Int.MAX_VALUE }, { it.channel.id })))
        }
    }
}
