package io.github.ravindren_sm.cindercast.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.test.requestFocus
import androidx.compose.ui.unit.dp
import androidx.tv.material3.Text
import io.github.ravindren_sm.cindercast.data.SearchFilters
import io.github.ravindren_sm.cindercast.data.Suggestion
import io.github.ravindren_sm.cindercast.data.SuggestionSource
import io.github.ravindren_sm.cindercast.data.SuggestionTarget
import io.github.ravindren_sm.cindercast.nav.Route
import io.github.ravindren_sm.cindercast.nav.tabFocusId
import io.github.ravindren_sm.cindercast.provider.VodItem
import io.github.ravindren_sm.cindercast.ui.components.OsFocusable
import io.github.ravindren_sm.cindercast.ui.components.TopNavBar
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.focusLayer
import io.github.ravindren_sm.cindercast.ui.screens.SEARCH_GO_ID
import io.github.ravindren_sm.cindercast.ui.screens.SEARCH_INPUT_ID
import io.github.ravindren_sm.cindercast.ui.screens.SearchScreen
import io.github.ravindren_sm.cindercast.ui.screens.SearchState
import io.github.ravindren_sm.cindercast.ui.screens.searchSuggestionFocusId
import io.github.ravindren_sm.cindercast.ui.theme.CindercastTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** The remote on the Search screen: no row is skipped, and choosing a title opens it instead of searching for it. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
@OptIn(ExperimentalTestApi::class)
class SearchNavigationUiTest {
    @get:Rule val rule = createComposeRule()
    private val memory = FocusMemory()
    private val state = SearchState()
    private val picked = mutableListOf<Suggestion>()

    private fun showSearch() {
        rule.setContent {
            CindercastTheme {
                SearchScreen(
                    state = state, portalUrl = "", memory = memory, connected = true, isFavoriteVod = { false }, isFavoriteChannel = { false },
                    onOpenChannel = {}, onOpenMovie = {}, onOpenShow = {}, onPickSuggestion = { picked += it }, onEnableIndex = {}, onPauseIndex = {},
                    onFiltersChange = { state.filters = it }, onSaveDefaultFilters = {},
                )
            }
        }
        rule.mainClock.advanceTimeBy(1_000)
        rule.waitForIdle()
    }

    private fun focus(id: String) { rule.onNodeWithTag(id).requestFocus(); rule.waitForIdle(); assertEquals(id, memory.focusedId) }
    private fun press(key: Key): String? { rule.onRoot().performKeyInput { pressKey(key) }; rule.waitForIdle(); return memory.focusedId }
    private fun title(name: String) = SuggestionTarget.Title(listOf(VodItem("7", name, false, false, false, "cmd", emptyList())))

    @Test fun `every filter leads down to the search box and the Search button leads back up to it`() {
        showSearch()
        for (chip in listOf("type", "quality", "year", "age", "language", "genre", "category", "rating", "subs")) {
            focus("search-filter-$chip")
            assertEquals("Down from $chip", SEARCH_INPUT_ID, press(Key.DirectionDown))
        }
        assertEquals(SEARCH_GO_ID, press(Key.DirectionDown))
        assertEquals(SEARCH_INPUT_ID, press(Key.DirectionUp))
    }

    @Test fun `the box is reached with filters on and from the suggestions`() {
        state.filters = SearchFilters(genres = setOf("Comedy"))
        state.suggestions = List(3) { Suggestion("Film $it", SuggestionSource.TITLE, title("Film $it")) }
        showSearch()
        focus("search-filter-save")
        assertEquals(SEARCH_INPUT_ID, press(Key.DirectionDown))
        assertEquals(SEARCH_GO_ID, press(Key.DirectionDown))
        assertEquals(searchSuggestionFocusId(0), press(Key.DirectionDown))
        assertEquals(SEARCH_GO_ID, press(Key.DirectionUp))
        assertEquals(SEARCH_INPUT_ID, press(Key.DirectionUp))
    }

    @Test fun `up and down leave the box while typing, whatever sends the key`() {
        showSearch()
        focus(SEARCH_INPUT_ID)
        press(Key.DirectionCenter)
        rule.onNode(hasSetTextAction()).performTextInput("ab")
        assertEquals(SEARCH_GO_ID, press(Key.DirectionDown))
        rule.onAllNodes(hasSetTextAction()).assertCountEquals(0)   // typing has ended
        assertEquals(SEARCH_INPUT_ID, press(Key.DirectionUp))
        press(Key.DirectionCenter)
        assertEquals("search-filter-sort", press(Key.DirectionUp))
        assertEquals("ab", state.query)
    }

    @Test fun `choosing a title keeps the typed text and its row, choosing a recent search moves to the box`() {
        state.query = "fi"
        state.suggestions = listOf(Suggestion("Film", SuggestionSource.TITLE, title("Film")), Suggestion("fish", SuggestionSource.RECENT))
        showSearch()
        focus(searchSuggestionFocusId(0))
        assertEquals(searchSuggestionFocusId(0), press(Key.DirectionCenter))
        assertEquals("Film", picked.single().text)
        assertEquals("fi", state.query)
        assertFalse(state.focusResultsWhenDone)
        focus(searchSuggestionFocusId(1))
        assertEquals(SEARCH_INPUT_ID, press(Key.DirectionCenter))
        assertTrue(state.focusResultsWhenDone)
    }

    @Test fun `up from a wide row still lands on the current tab`() {
        rule.setContent {
            CindercastTheme {
                Column {
                    TopNavBar(activeTab = Route.SEARCH, memory = memory, onSelectTab = {})
                    OsFocusable("wide", memory, Modifier.fillMaxWidth()) { Text("Wide") }
                }
            }
        }
        focus("wide")
        assertEquals(tabFocusId(Route.SEARCH), press(Key.DirectionUp))
    }

    @Test fun `an element that replaces one with the same id can still be focused by id`() {
        var page by mutableIntStateOf(0)
        rule.setContent {
            CindercastTheme { key(page) { OsFocusable("same", memory) { Text("Page $page") } } }
        }
        rule.waitForIdle()
        page = 1
        rule.waitForIdle()
        assertTrue(memory.tryFocus("same"))
        rule.waitForIdle()
        assertEquals("same", memory.focusedId)
    }

    @Test fun `an element in a layer above the screen is not paired with one underneath`() {
        rule.setContent {
            CindercastTheme {
                Column {
                    OsFocusable("small", memory, Modifier.width(100.dp)) { Text("Small") }
                    Column(Modifier.focusLayer()) { OsFocusable("overlay", memory, Modifier.fillMaxWidth()) { Text("Overlay") } }
                    OsFocusable("below", memory, Modifier.fillMaxWidth()) { Text("Below") }
                }
            }
        }
        focus("small")
        assertEquals("below", press(Key.DirectionDown))
    }
}
