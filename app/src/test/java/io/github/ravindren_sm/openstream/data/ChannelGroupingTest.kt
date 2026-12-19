package io.github.ravindren_sm.openstream.data

import io.github.ravindren_sm.openstream.provider.LiveChannel
import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelGroupingTest {
    private fun ch(id: String, number: String, name: String) = LiveChannel(id, number, name, "ffmpeg http://localhost/$id")

    @Test
    fun `groups duplicates by normalized name and prefers working feeds in 4K-UHD then FHD then HD then SD then other`() {
        var now = 1_000L
        val health = StreamHealthRegistry(ttlMs = 60_000L, nowMs = { now })

        val sd = ch("1", "10", "ESPN SD")
        val hd = ch("2", "11", "ESPN HD")
        val fhd = ch("3", "12", "ESPN FHD")
        val k4 = ch("4", "13", "ESPN 4K")
        val plain = ch("5", "14", "ESPN")
        val plus = ch("6", "15", "ESPN+ HD")

        val grouped = ChannelGrouping.group(listOf(plain, sd, hd, fhd, k4, plus), health)
        assertEquals(2, grouped.size)
        val espn = grouped[0]
        assertEquals("espn", espn.key)
        assertEquals("4", espn.best.id)
        assertEquals(listOf("4", "3", "2", "1", "5"), espn.feeds.map { it.id })
        assertEquals("espn+", grouped[1].key)

        // Mark 4K broken -> FHD becomes best working feed, 4K moves to the end
        health.markFailed("4")
        val afterFail = ChannelGrouping.group(listOf(plain, sd, hd, fhd, k4), health).single()
        assertEquals("3", afterFail.best.id)
        assertEquals(listOf("3", "2", "1", "5", "4"), afterFail.feeds.map { it.id })

        // Mark FHD broken too -> HD becomes best
        health.markFailed("3")
        val afterSecondFail = ChannelGrouping.group(listOf(plain, sd, hd, fhd, k4), health).single()
        assertEquals("2", afterSecondFail.best.id)
    }

    @Test
    fun `same quality rank breaks ties by numeric channel number`() {
        val c1 = ch("1", "200", "CNN HD")
        val c2 = ch("2", "45", "CNN HD")
        val c3 = ch("3", "abc", "CNN HD")
        val group = ChannelGrouping.group(listOf(c1, c3, c2)).single()
        assertEquals(listOf("2", "1", "3"), group.feeds.map { it.id })
    }

    @Test
    fun `collapseIncremental preserves first-seen group order on large paged groups over 600 channels`() {
        val page1 = (1..610).map { i -> ch("id-$i", "$i", "Channel $i HD") }
        val step1 = ChannelGrouping.collapseIncremental(emptyList(), page1)
        assertEquals(610, step1.size)
        val initialKeys = step1.map { it.key }

        // Page 2 brings a 4K feed for Channel 1 (already at index 0) and a new Channel 611
        val page2 = listOf(
            ch("id-1-4k", "900", "Channel 1 4K"),
            ch("id-611", "611", "Channel 611 FHD"),
        )
        val step2 = ChannelGrouping.collapseIncremental(step1, page2)
        assertEquals(611, step2.size)
        // First 610 row keys remain in exact order — rows above focus never shift
        assertEquals(initialKeys, step2.take(610).map { it.key })
        // Channel 1 in-place upgraded its best feed to 4K while staying at index 0
        assertEquals("id-1-4k", step2[0].best.id)
        assertEquals(listOf("id-1-4k", "id-1"), step2[0].feeds.map { it.id })
        assertEquals("id-611", step2.last().best.id)
    }
}
