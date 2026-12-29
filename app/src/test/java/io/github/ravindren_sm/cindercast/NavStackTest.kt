package io.github.ravindren_sm.cindercast

import io.github.ravindren_sm.cindercast.nav.KidsRoutes
import io.github.ravindren_sm.cindercast.nav.NavStack
import io.github.ravindren_sm.cindercast.nav.Route
import io.github.ravindren_sm.cindercast.nav.tabFocusId
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.theme.Contrast
import io.github.ravindren_sm.cindercast.ui.theme.designDensity
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class NavStackTest {

    @Test fun aTabOpenedFromAHomeDoorStartsInsideItsPageAndBackReturnsToTheDoor() {
        val viaTab = NavStack.start().resetToTab(Route.LIVE_TV)
        assertEquals(tabFocusId(Route.LIVE_TV), viaTab.restoreFocusId)           // from the bar: focus stays on the tab
        val viaDoor = NavStack.start().enterTab(Route.LIVE_TV).withPreviousFocus("home-door-0")
        assertNull(viaDoor.restoreFocusId)                                        // from a door: focus goes into the page
        assertEquals(Route.LIVE_TV, viaDoor.current.route)
        assertEquals("home-door-0", viaDoor.goBack()?.restoreFocusId)             // Back lands on the door used
        assertFailsWith<IllegalArgumentException> { NavStack.start().enterTab(Route.HOME) }
    }

    @Test fun `navigate remembers the focus of the screen being left, back restores it`() {
        val s = NavStack.start()
            .navigate(Route.MOVIES, currentFocusId = "home-continue-0")
            .navigate(Route.MOVIE_DETAIL, mapOf("movieId" to "42"), currentFocusId = "poster-7")
        assertEquals(Route.MOVIE_DETAIL, s.current.route)
        assertEquals("42", s.current.params["movieId"])
        assertNull(s.restoreFocusId)                      // nothing to restore on a forward move

        val back1 = s.goBack()!!
        assertEquals(Route.MOVIES, back1.current.route)
        assertEquals("poster-7", back1.restoreFocusId)    // the exact poster focused before opening the detail

        val back2 = back1.goBack()!!
        assertEquals(Route.HOME, back2.current.route)
        assertEquals("home-continue-0", back2.restoreFocusId)
    }

    @Test fun `the focus remembered below can be updated, so back lands on the channel being watched`() {
        val list = NavStack.start(Route.LIVE_TV).navigate(Route.LIVE_PLAYER, mapOf("item" to "3"), currentFocusId = "channel-3")
        val zapped = list.withPreviousFocus("channel-7")
        assertEquals("channel-7", zapped.goBack()!!.restoreFocusId)
        assertEquals("channel-3", list.goBack()!!.restoreFocusId)   // the original stack is unchanged
        assertEquals(Route.LIVE_PLAYER, zapped.current.route)
        assertEquals(zapped.current.params, list.current.params)
    }

    @Test fun `updating the focus below at the root does nothing`() {
        val root = NavStack.start(Route.HOME)
        assertEquals(root.depth, root.withPreviousFocus("x").depth)
        assertEquals(null, root.withPreviousFocus("x").goBack())
    }

    @Test fun `back at the root returns null so the caller can exit`() {
        assertNull(NavStack.start().goBack())
        assertTrue(!NavStack.start().canGoBack)
    }

    @Test fun `back on home returns null even if another route is below it`() {
        val s = NavStack.start(Route.LIVE_PLAYER).navigate(Route.HOME, currentFocusId = null)
        assertNull(s.goBack())
    }

    @Test fun `replace swaps the top screen and keeps its saved focus`() {
        val s = NavStack.start()
            .navigate(Route.MOVIES, currentFocusId = "tab-movies")
            .navigate(Route.MOVIE_DETAIL, currentFocusId = "poster-1")
            .navigate(Route.VOD_PLAYER, currentFocusId = "play", replace = true)
        assertEquals(listOf(Route.HOME, Route.MOVIES, Route.VOD_PLAYER), s.frames.map { it.route })
        assertEquals("poster-1", s.goBack()!!.restoreFocusId)
    }

    @Test fun `a missing focus id does not erase one that was already recorded`() {
        val s = NavStack.start()
            .navigate(Route.MOVIES, currentFocusId = "first")           // HOME remembers "first"
            .navigate(Route.MOVIE_DETAIL, currentFocusId = null)        // MOVIES had no focus to record
        assertEquals("first", s.frames[0].savedFocusId)                 // HOME's memory is untouched
        assertNull(s.goBack()!!.restoreFocusId)                         // nothing recorded for MOVIES
        // Re-navigating from a screen with a recorded focus keeps it when no new id is given.
        val again = s.goBack()!!.navigate(Route.SEARCH, currentFocusId = "grid-4")
            .goBack()!!.navigate(Route.SHOWS, currentFocusId = null)
        assertEquals("grid-4", again.frames[1].savedFocusId)
    }

    @Test fun `switchToTab preserves multi-tab history, deduplicates same tab, resets on Home, and caps depth`() {
        var s = NavStack.start(Route.HOME)
        s = s.switchToTab(Route.MOVIES, currentFocusId = "home-0")
        s = s.navigate(Route.MOVIE_DETAIL, currentFocusId = "mv-3")
        s = s.switchToTab(Route.SEARCH, currentFocusId = "detail-play")
        s = s.switchToTab(Route.SEARCH, currentFocusId = "search-input") // same tab: no duplicate
        s = s.switchToTab(Route.SETTINGS, currentFocusId = "search-mv-0")

        assertEquals(listOf(Route.HOME, Route.MOVIES, Route.MOVIE_DETAIL, Route.SEARCH, Route.SETTINGS), s.frames.map { it.route })

        val back1 = s.goBack()!!
        assertEquals(Route.SEARCH, back1.current.route)
        assertEquals("search-mv-0", back1.restoreFocusId)
        val back2 = back1.goBack()!!
        assertEquals(Route.MOVIE_DETAIL, back2.current.route)
        assertEquals("detail-play", back2.restoreFocusId)
        val back3 = back2.goBack()!!
        assertEquals(Route.MOVIES, back3.current.route)
        assertEquals("mv-3", back3.restoreFocusId)
        val back4 = back3.goBack()!!
        assertEquals(Route.HOME, back4.current.route)
        assertEquals("home-0", back4.restoreFocusId)
        assertNull(back4.goBack())

        val homeReset = s.switchToTab(Route.HOME, currentFocusId = "settings-0")
        assertEquals(1, homeReset.depth)
        assertEquals(Route.HOME, homeReset.current.route)

        var deep = NavStack.start(Route.HOME)
        val tabs = listOf(Route.MOVIES, Route.SHOWS, Route.LIVE_TV, Route.SEARCH)
        repeat(35) { i -> deep = deep.switchToTab(tabs[i % tabs.size], currentFocusId = "f-$i") }
        assertEquals(NavStack.MAX_DEPTH, deep.depth)
        assertEquals(Route.HOME, deep.frames.first().route)
    }

    @Test fun `switching tabs resets the stack so back returns home on its own first item`() {
        val deep = NavStack.start()
            .navigate(Route.MOVIES, currentFocusId = "nav-movies")
            .navigate(Route.MOVIE_DETAIL, currentFocusId = "poster-3")
        val shows = deep.resetToTab(Route.SHOWS)
        assertEquals(listOf(Route.HOME, Route.SHOWS), shows.frames.map { it.route })
        assertEquals(tabFocusId(Route.SHOWS), shows.restoreFocusId)
        val back = shows.goBack()!!
        assertEquals(Route.HOME, back.current.route)
        assertNull(back.restoreFocusId)                                          // Home picks its own first item; the bar does not keep focus
        assertEquals(1, NavStack.start().navigate(Route.MOVIES, currentFocusId = "x").resetToTab(Route.HOME).depth)
    }

    @Test fun `only top-level routes are tabs and tabs match the prototype order`() {
        assertEquals(
            listOf("Home", "Live TV", "TV Guide", "Sports", "Movies", "Shows", "Search", "Saved", "Favorites", "Settings"),
            Route.TABS.map { it.label },
        )
        assertTrue(!Route.MULTI_VIEW.isTab && Route.MULTI_VIEW !in Route.TABS)
        assertFailsWith<IllegalArgumentException> { NavStack.start().resetToTab(Route.MOVIE_DETAIL) }
        assertFailsWith<IllegalArgumentException> { NavStack.start().resetToTab(Route.MULTI_VIEW) }
    }

    @Test fun `kids route gating blocks multi-view and live routes while keeping search`() {
        assertTrue(!KidsRoutes.isAllowed(Route.MULTI_VIEW, isKids = true))
        assertTrue(!KidsRoutes.isAllowed(Route.LIVE_TV, isKids = true))
        assertTrue(!KidsRoutes.isAllowed(Route.LIVE_PLAYER, isKids = true))
        assertTrue(!KidsRoutes.isAllowed(Route.TV_GUIDE, isKids = true))
        assertTrue(!KidsRoutes.isAllowed(Route.SPORTS, isKids = true))
        assertTrue(!KidsRoutes.isAllowed(Route.SAVED, isKids = true))
        assertTrue(KidsRoutes.isAllowed(Route.SEARCH, isKids = true))
        assertTrue(KidsRoutes.isAllowed(Route.HOME, isKids = true))
        assertTrue(KidsRoutes.isAllowed(Route.MULTI_VIEW, isKids = false))

        assertEquals(
            listOf(Route.HOME, Route.MOVIES, Route.SHOWS, Route.SEARCH, Route.FAVORITES, Route.SETTINGS),
            KidsRoutes.tabs(isKids = true),
        )
        assertEquals(Route.TABS, KidsRoutes.tabs(isKids = false))
    }
}

/** Locks the prototype's color tokens to the contrast they actually deliver. */
class ContrastTest {
    private val canvas = 0x0B0E14L; private val s1 = 0x141923L; private val s2 = 0x1D2432L; private val s3 = 0x283142L
    private val primary = 0xF3F6FAL; private val secondary = 0xA6B3C6L; private val ring = 0xF8FAFCL

    @Test fun `primary text clears 15 to 1 on canvas and cards`() {
        assertTrue(Contrast.ratio(primary, canvas) > 15.0)
        assertTrue(Contrast.ratio(primary, s1) > 15.0)
        assertTrue(Contrast.ratio(primary, s3) > 12.0)
    }

    @Test fun `secondary text is above 8_5 to 1 on the canvas and above the 4_5 minimum everywhere`() {
        assertTrue(Contrast.ratio(secondary, canvas) > 8.5)
        for (surface in listOf(canvas, s1, s2, s3)) assertTrue(Contrast.ratio(secondary, surface) >= 6.0)
        // Resting and selected cards stay above 7 (AAA); the focused row is the weakest at about 6.2.
        assertTrue(Contrast.ratio(secondary, s1) > 8.0)
        assertTrue(Contrast.ratio(secondary, s2) > 7.0)
    }

    @Test fun `focus ring is easy to see on every surface`() {
        for (surface in listOf(canvas, s1, s2, s3)) assertTrue(Contrast.ratio(ring, surface) > 10.0)
    }

    @Test fun `ratio is symmetric and one for identical colors`() {
        assertEquals(1.0, Contrast.ratio(canvas, canvas), 1e-9)
        assertEquals(Contrast.ratio(primary, canvas), Contrast.ratio(canvas, primary), 1e-9)
        assertNotNull(Contrast.ratio(0xFFFFFFL, 0x000000L))
        assertEquals(21.0, Contrast.ratio(0xFFFFFFL, 0x000000L), 0.01)
    }
}

class DesignDensityTest {
    @Test fun `density maps any screen width onto the 1920 pixel design canvas`() {
        assertEquals(1.0f, designDensity(1920f), 1e-6f)     // Fire TV Stick 4K Plus UI: 1920 px wide
        assertEquals(2.0f, designDensity(3840f), 1e-6f)     // a 4K render surface
        assertEquals(1280f / 1920f, designDensity(1280f), 1e-6f)
    }
}

class FocusMemoryTest {
    @Test fun `a back right after an edit ends is recognized, a later one is not`() {
        var now = 0L
        val memory = FocusMemory(nanoTime = { now })
        assertEquals(false, memory.justFinishedEditing())          // nothing edited yet
        memory.noteEditEnded()
        now += 100_000_000L                                        // 100 ms later
        assertEquals(true, memory.justFinishedEditing())
        now += 700_000_000L                                        // 800 ms after the edit
        assertEquals(false, memory.justFinishedEditing())
    }
}
