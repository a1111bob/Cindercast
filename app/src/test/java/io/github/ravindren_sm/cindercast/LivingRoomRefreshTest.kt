package io.github.ravindren_sm.cindercast

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performKeyInput
import androidx.compose.ui.test.pressKey
import androidx.compose.ui.unit.dp
import androidx.test.core.app.ApplicationProvider
import io.github.ravindren_sm.cindercast.data.AppearanceSettings
import io.github.ravindren_sm.cindercast.data.AppearanceStore
import io.github.ravindren_sm.cindercast.data.ChannelGroup
import io.github.ravindren_sm.cindercast.data.ClockWeatherPlacement
import io.github.ravindren_sm.cindercast.data.FontPreset
import io.github.ravindren_sm.cindercast.data.HomeLayout
import io.github.ravindren_sm.cindercast.data.IdleTimeoutPreset
import io.github.ravindren_sm.cindercast.data.LivePlayback
import io.github.ravindren_sm.cindercast.data.NavLayout
import io.github.ravindren_sm.cindercast.data.PagedChannels
import io.github.ravindren_sm.cindercast.data.PortalSession
import io.github.ravindren_sm.cindercast.data.SessionStatus
import io.github.ravindren_sm.cindercast.data.StylePreset
import io.github.ravindren_sm.cindercast.data.TextScalePreset
import io.github.ravindren_sm.cindercast.data.ThemePreset
import io.github.ravindren_sm.cindercast.data.WeatherCondition
import io.github.ravindren_sm.cindercast.data.WeatherLogic
import io.github.ravindren_sm.cindercast.data.WeatherSnapshot
import io.github.ravindren_sm.cindercast.nav.Route
import io.github.ravindren_sm.cindercast.nav.tabFocusId
import io.github.ravindren_sm.cindercast.profiles.ContinueTile
import io.github.ravindren_sm.cindercast.profiles.FavoriteItems
import io.github.ravindren_sm.cindercast.profiles.Kinds
import io.github.ravindren_sm.cindercast.profiles.ProfileInfo
import io.github.ravindren_sm.cindercast.provider.HttpProbe
import io.github.ravindren_sm.cindercast.provider.LiveChannel
import io.github.ravindren_sm.cindercast.provider.PortalSettings
import io.github.ravindren_sm.cindercast.provider.RequestPacer
import io.github.ravindren_sm.cindercast.provider.SessionManager
import io.github.ravindren_sm.cindercast.provider.StalkerClient
import io.github.ravindren_sm.cindercast.provider.StalkerIdentity
import io.github.ravindren_sm.cindercast.ui.components.AMBIENT_IDLE_TAG
import io.github.ravindren_sm.cindercast.ui.components.AmbientIdleOverlay
import io.github.ravindren_sm.cindercast.ui.components.LEFT_NAV_RAIL_TAG
import io.github.ravindren_sm.cindercast.ui.components.LeftNavRail
import io.github.ravindren_sm.cindercast.ui.components.NAV_SWITCH_PROFILE_ID
import io.github.ravindren_sm.cindercast.ui.components.OsFocusable
import io.github.ravindren_sm.cindercast.ui.components.TopNavBar
import io.github.ravindren_sm.cindercast.ui.components.TRACKS_DIM_ID
import io.github.ravindren_sm.cindercast.ui.focus.FocusMemory
import io.github.ravindren_sm.cindercast.ui.focus.LocalLeftRailTabId
import io.github.ravindren_sm.cindercast.ui.focus.keepHorizontalFocus
import io.github.ravindren_sm.cindercast.ui.screens.HOME_SPOTLIGHT_TAG
import io.github.ravindren_sm.cindercast.ui.screens.HomeScreen
import io.github.ravindren_sm.cindercast.ui.screens.HomeSportCard
import io.github.ravindren_sm.cindercast.ui.screens.LIVE_DIM_OVERLAY_TAG
import io.github.ravindren_sm.cindercast.ui.screens.LivePlayerScreen
import io.github.ravindren_sm.cindercast.ui.screens.PLAYER_SURFACE_ID
import io.github.ravindren_sm.cindercast.ui.screens.homeFavChannelFocusId
import io.github.ravindren_sm.cindercast.ui.screens.homeSportFocusId
import io.github.ravindren_sm.cindercast.ui.theme.CindercastTheme
import io.github.ravindren_sm.cindercast.ui.theme.Contrast
import io.github.ravindren_sm.cindercast.ui.theme.Tokens
import io.github.ravindren_sm.cindercast.ui.theme.paletteFor
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [30], qualifiers = "w1920dp-h1080dp-land-mdpi")
@OptIn(ExperimentalTestApi::class)
class LivingRoomRefreshTest {
    @get:Rule val rule = createComposeRule()

    private var activeServer: MockWebServer? = null
    private var activeSession: PortalSession? = null

    @After fun tearDown() {
        Tokens.resetDefaults()
        activeSession?.shutdown()
        activeServer?.shutdown()
        activeSession = null
        activeServer = null
    }

    private fun rgb(color: androidx.compose.ui.graphics.Color): Long = (color.toArgb().toLong() and 0xFFFFFFL)

    @Test fun `all four theme palettes meet WCAG contrast requirements`() {
        for (preset in ThemePreset.entries) {
            val p = paletteFor(preset)
            val canvas = rgb(p.bgCanvas)
            val s1 = rgb(p.surface1)
            val s2 = rgb(p.surface2)
            val s3 = rgb(p.surface3)
            val primary = rgb(p.textPrimary)
            val secondary = rgb(p.textSecondary)
            val ring = rgb(p.focusRing)

            assertTrue("${preset.name} primary/canvas", Contrast.ratio(primary, canvas) >= 12.0)
            assertTrue("${preset.name} primary/s3", Contrast.ratio(primary, s3) >= 9.0)
            for (surface in listOf(canvas, s1, s2, s3)) {
                assertTrue("${preset.name} secondary", Contrast.ratio(secondary, surface) >= 4.5)
                assertTrue("${preset.name} focus ring", Contrast.ratio(ring, surface) >= 8.0)
            }
        }
    }

    @Test fun `AppearanceSettings presets match expected bundles and persist via AppearanceStore`() {
        val a = AppearanceSettings.DEFAULT.withPreset(StylePreset.OPTION_A_EMBER)
        assertEquals(NavLayout.LEFT_RAIL_AUTO, a.navLayout)
        assertEquals(ThemePreset.EMBER_CINEMA, a.theme)
        assertEquals(StylePreset.OPTION_A_EMBER, a.activePreset())

        val b = a.withPreset(StylePreset.OPTION_B_HYPERLEGIBLE)
        assertEquals(NavLayout.LEFT_RAIL_EXPANDED, b.navLayout)
        assertEquals(FontPreset.ATKINSON, b.font)
        assertEquals(ClockWeatherPlacement.RAIL_BOTTOM, b.clockWeatherPlacement)
        assertEquals(StylePreset.OPTION_B_HYPERLEGIBLE, b.activePreset())

        val c = b.withPreset(StylePreset.OPTION_C_MANTLE)
        assertEquals(NavLayout.LEFT_RAIL_MANTLE, c.navLayout)
        assertEquals(HomeLayout.MANTLE_SPOTLIGHT, c.homeLayout)
        assertEquals(ThemePreset.OLED_WARM, c.theme)
        assertEquals(StylePreset.OPTION_C_MANTLE, c.activePreset())

        val classic = c.withPreset(StylePreset.CLASSIC)
        assertEquals(NavLayout.TOP_BAR, classic.navLayout)
        assertEquals(ThemePreset.CLASSIC_SLATE, classic.theme)
        assertEquals(StylePreset.CLASSIC, classic.activePreset())

        assertNull(c.copy(font = FontPreset.ATKINSON).activePreset())

        val ctx = ApplicationProvider.getApplicationContext<Context>()
        ctx.getSharedPreferences(AppearanceStore.PREFS_NAME, Context.MODE_PRIVATE).edit().clear().commit()
        val store = AppearanceStore(ctx)
        val saved = c.copy(textScale = TextScalePreset.LARGE, weatherLocation = "90210", weatherUnitFahrenheit = false, idleTimeout = IdleTimeoutPreset.THREE_MIN)
        store.save(saved)
        assertEquals(saved, store.load())
    }

    @Test fun `WeatherLogic maps WMO codes and parses Open-Meteo JSON cleanly`() {
        assertEquals(WeatherCondition.CLEAR_DAY to "Clear", WeatherLogic.conditionFromWmo(0, isDay = true))
        assertEquals(WeatherCondition.CLEAR_NIGHT to "Clear", WeatherLogic.conditionFromWmo(0, isDay = false))
        assertEquals(WeatherCondition.PARTLY_CLOUDY to "Partly cloudy", WeatherLogic.conditionFromWmo(2, isDay = true))
        assertEquals(WeatherCondition.RAIN to "Rain", WeatherLogic.conditionFromWmo(61, isDay = false))
        assertEquals(WeatherCondition.SNOW to "Snow", WeatherLogic.conditionFromWmo(73, isDay = false))
        assertEquals(WeatherCondition.STORM to "Storm", WeatherLogic.conditionFromWmo(95, isDay = false))

        val geo = WeatherLogic.parseGeocodeJson(
            """{"results":[{"name":"Los Angeles","admin1":"California","latitude":34.0522,"longitude":-118.2437}]}""",
        )
        assertEquals("Los Angeles", geo?.name)
        assertEquals("California", geo?.region)
        assertEquals("Los Angeles, California", geo?.label)

        val snap = WeatherLogic.parseForecastJson(
            """{"current":{"temperature_2m":63.7,"apparent_temperature":61.2,"weather_code":2,"is_day":0}}""",
            locationLabel = "Los Angeles",
            fahrenheit = true,
            nowMs = 1234L,
        )
        assertEquals(64, snap?.temp)
        assertEquals(61, snap?.feelsLike)
        assertEquals(WeatherCondition.PARTLY_CLOUDY, snap?.condition)
        assertEquals("64°", snap?.tempLabel)

        val zipGeo = WeatherLogic.parseZippopotamJson(
            """{"post code":"97229","places":[{"place name":"Portland","longitude":"-122.8276","latitude":"45.5483","state":"Oregon"}]}""",
        )
        assertEquals("Portland, Oregon", zipGeo?.label)
        assertEquals(true, WeatherLogic.isUsZipCode("97229"))
        assertEquals(false, WeatherLogic.isUsZipCode("Portland"))
    }

    @Test fun `LeftNavRail expands on focus, shows bottom weather, and receives Left from horizontal row`() {
        val memory = FocusMemory()
        val weather = WeatherSnapshot("Los Angeles", 64, 62, true, WeatherCondition.PARTLY_CLOUDY, "Partly cloudy", 1_000L)
        rule.setContent {
            var layout by mutableStateOf(NavLayout.LEFT_RAIL_AUTO)
            CindercastTheme(AppearanceSettings.DEFAULT.copy(navLayout = layout, clockWeatherPlacement = ClockWeatherPlacement.RAIL_BOTTOM)) {
                CompositionLocalProvider(LocalLeftRailTabId provides tabFocusId(Route.HOME)) {
                    Row(Modifier.fillMaxSize()) {
                        LeftNavRail(
                            activeTab = Route.HOME,
                            layout = layout,
                            clockWeatherPlacement = ClockWeatherPlacement.RAIL_BOTTOM,
                            weather = weather,
                            memory = memory,
                            onSelectTab = {},
                        )
                        LazyRow(modifier = Modifier.keepHorizontalFocus(memory, "tile-0")) {
                            itemsIndexed(listOf("tile-0", "tile-1")) { _, id ->
                                OsFocusable(id = id, memory = memory, modifier = Modifier.size(200.dp)) { _ ->
                                    Box(Modifier.size(200.dp))
                                }
                            }
                        }
                    }
                }
            }
        }

        val collapsedWidth = rule.onNodeWithTag(LEFT_NAV_RAIL_TAG).getUnclippedBoundsInRoot().run { right - left }
        assertTrue("Expected collapsed rail width (~88dp), got $collapsedWidth", collapsedWidth.value < 120f)
        rule.onNodeWithText("64°").assertIsDisplayed()

        // Focus tile-0, then press Left -> enters LeftNavRail at active tab and expands.
        rule.runOnUiThread { memory.tryFocus("tile-0") }
        rule.waitUntil(3_000) { memory.focusedId == "tile-0" }
        rule.onNodeWithTag("tile-0").performKeyInput { pressKey(Key.DirectionLeft) }
        rule.waitUntil(3_000) { memory.focusedId == tabFocusId(Route.HOME) }
        rule.mainClock.advanceTimeBy(300)
        rule.waitForIdle()

        val expandedWidth = rule.onNodeWithTag(LEFT_NAV_RAIL_TAG).getUnclippedBoundsInRoot().run { right - left }
        assertTrue("Expected expanded rail width (~256dp), got $expandedWidth", expandedWidth.value > 200f)
        rule.onNodeWithText("64°").assertIsDisplayed()
        rule.onNodeWithText("Partly cloudy").assertIsDisplayed()
        rule.onNodeWithText("Movies").assertIsDisplayed()
    }

    @Test fun `HomeScreen shows Mantle spotlight only in MANTLE_SPOTLIGHT layout and AmbientIdleOverlay renders weather`() {
        val memory = FocusMemory()
        val sampleTile = ContinueTile(
            resumeKey = "m1",
            kind = Kinds.MOVIE,
            titleId = "m1",
            title = "Dune: Part Two",
            subtitle = "2024 · 4K",
            posterUri = null,
            progress = 0.65f,
            completed = false,
            positionMs = 3_900_000L,
            timeLeft = "42 min left",
            playCmd = "/m1",
        )
        var layout by mutableStateOf(HomeLayout.MANTLE_SPOTLIGHT)
        var showIdle by mutableStateOf(false)
        val weather = WeatherSnapshot("Pasadena", 62, 60, true, WeatherCondition.CLEAR_NIGHT, "Clear", 1_000L)

        rule.setContent {
            CindercastTheme(AppearanceSettings.DEFAULT.withPreset(StylePreset.OPTION_C_MANTLE)) {
                Box(Modifier.fillMaxSize()) {
                    HomeScreen(
                        continueTiles = listOf(sampleTile),
                        recentTiles = emptyList(),
                        favoriteChannels = emptyList(),
                        onOpenFavoriteChannel = {},
                        pinnedRows = emptyList(),
                        onOpenPinnedTitle = {},
                        onOpenPinnedChannel = { _, _, _ -> },
                        portalUrl = "http://127.0.0.1/",
                        memory = memory,
                        onResume = {},
                        onDoor = {},
                        onTileAction = { _, _ -> },
                        homeLayout = layout,
                        posterMoodWash = true,
                    )
                    if (showIdle) {
                        AmbientIdleOverlay(weather = weather, liveHint = "Favorite: FOX 11 HD")
                    }
                }
            }
        }

        rule.onNodeWithTag(HOME_SPOTLIGHT_TAG).assertIsDisplayed()

        layout = HomeLayout.SHELVES
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithTag(HOME_SPOTLIGHT_TAG).fetchSemanticsNodes().isEmpty())

        showIdle = true
        rule.waitForIdle()
        rule.onNodeWithTag(AMBIENT_IDLE_TAG).assertIsDisplayed()
        rule.onNodeWithText("62°").assertIsDisplayed()
        rule.onNodeWithText("Clear").assertIsDisplayed()
        rule.onNodeWithText("Feels like 60°").assertIsDisplayed()
        rule.onNodeWithText("Favorite: FOX 11 HD").assertIsDisplayed()
    }

    @Test fun `LivePlayerScreen Audio-only dim mode dims screen from menu and restores on Select`() {
        val server = MockWebServer().apply {
            dispatcher = object : Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse =
                    when (request.requestUrl?.queryParameter("action")) {
                        "handshake" -> MockResponse().setResponseCode(200).setBody("""{"js":{"token":"t"}}""")
                        "get_profile" -> MockResponse().setResponseCode(200).setBody("""{"js":{"status":0}}""")
                        "create_link" -> MockResponse().setResponseCode(200).setBody("""{"js":{"cmd":"ffmpeg http://127.0.0.1:9999/live.m3u8","error":""}}""")
                        else -> MockResponse().setResponseCode(200).setBody("""{"js":{"total_items":0,"max_page_items":14,"data":[]}}""")
                    }
            }
            start()
        }
        activeServer = server
        val settings = (PortalSettings.validate(server.url("/stalker_portal/c/").toString(), "00:1A:79:00:00:01") as PortalSettings.Result.Valid).settings
        val session = PortalSession(newManager = { s -> SessionManager(StalkerClient(s.portalUrl, s.mac, HttpProbe(RequestPacer(0)), StalkerIdentity.HONEST)) }, intervalMillis = 60_000)
        activeSession = session
        session.configure(settings)
        session.onForeground()
        val deadline = System.nanoTime() + 5_000_000_000L
        while (session.status !is SessionStatus.Ready && System.nanoTime() < deadline) Thread.sleep(10)

        val memory = FocusMemory()
        val ch = LiveChannel("1", "10", "ESPN Radio", "ffmpeg http://127.0.0.1/1")
        rule.setContent {
            CindercastTheme {
                LivePlayerScreen(
                    channels = PagedChannels.fixed(listOf(ch)),
                    startIndex = 0,
                    playback = LivePlayback(session),
                    memory = memory,
                    onChannelChanged = {},
                )
            }
        }

        rule.waitUntil(3_000) { memory.focusedId == PLAYER_SURFACE_ID }
        rule.onRoot().performKeyInput { pressKey(Key.Menu) }
        rule.waitUntil(3_000) { rule.onAllNodesWithTag(TRACKS_DIM_ID).fetchSemanticsNodes().isNotEmpty() }
        rule.runOnUiThread { memory.tryFocus(TRACKS_DIM_ID) }
        rule.waitUntil(3_000) { memory.focusedId == TRACKS_DIM_ID }
        rule.onNodeWithTag(TRACKS_DIM_ID).performClick()

        rule.waitUntil(3_000) { rule.onAllNodesWithTag(LIVE_DIM_OVERLAY_TAG).fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithText("Live audio").assertIsDisplayed()
        rule.onNodeWithText("Screen dimmed").assertIsDisplayed()

        // Pressing Select restores picture without leaving the player.
        rule.onRoot().performKeyInput { pressKey(Key.DirectionCenter) }
        rule.waitUntil(3_000) { rule.onAllNodesWithTag(LIVE_DIM_OVERLAY_TAG).fetchSemanticsNodes().isEmpty() }
        rule.waitUntil(3_000) { rule.onAllNodesWithTag(PLAYER_SURFACE_ID).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun `HomeScreen collapses duplicate favorite channels and shows Live now in Sports shelf`() {
        val memory = FocusMemory()
        val espn4k = FavoriteItems.ofChannel(LiveChannel("10", "100", "US| ESPN 4K", "cmd-4k"))
        val espnHd = FavoriteItems.ofChannel(LiveChannel("11", "101", "US| ESPN HD", "cmd-hd"))
        val sportFeed1 = LiveChannel("20", "200", "US| FOX 11 HD", "cmd-fox1")
        val sportFeed2 = LiveChannel("21", "201", "US| FOX 11 BACKUP", "cmd-fox2")
        val sportCard = HomeSportCard(
            key = "nfl:rams-49ers",
            title = "Rams vs. 49ers",
            networkBadge = "FOX 11",
            leagueLabel = "NFL",
            progress = 0.45f,
            channels = listOf(sportFeed1, sportFeed2),
        )

        var liveAllowed by mutableStateOf(true)
        var openedGroup: ChannelGroup? = null
        var openedSport: List<LiveChannel>? = null

        rule.setContent {
            CindercastTheme {
                HomeScreen(
                    continueTiles = emptyList(),
                    recentTiles = emptyList(),
                    favoriteChannels = listOf(espn4k, espnHd),
                    onOpenFavoriteChannel = {},
                    onOpenFavoriteChannelGroup = { group, _, _ -> openedGroup = group },
                    pinnedRows = emptyList(),
                    onOpenPinnedTitle = {},
                    onOpenPinnedChannel = { _, _, _ -> },
                    portalUrl = "http://127.0.0.1/",
                    memory = memory,
                    onResume = {},
                    onDoor = {},
                    liveAllowed = liveAllowed,
                    onTileAction = { _, _ -> },
                    liveSports = listOf(sportCard),
                    onOpenLiveSport = { list, _ -> openedSport = list },
                )
            }
        }

        // Duplicate favorite feeds collapse into one ESPN tile with "2 feeds".
        rule.onNodeWithTag(homeFavChannelFocusId(0)).assertIsDisplayed()
        assertTrue(rule.onAllNodesWithTag(homeFavChannelFocusId(1)).fetchSemanticsNodes().isEmpty())
        rule.onNodeWithText("ESPN").assertIsDisplayed()
        rule.onAllNodesWithText("2 feeds").fetchSemanticsNodes().let { assertEquals(2, it.size) }

        rule.onNodeWithTag(homeFavChannelFocusId(0)).performClick()
        assertEquals(2, openedGroup?.feeds?.size)

        // Live now in Sports shelf renders with network badge, matchup, and LIVE pill.
        rule.onNodeWithText("Live now in Sports").assertIsDisplayed()
        rule.onNodeWithTag(homeSportFocusId(0)).assertIsDisplayed()
        rule.onNodeWithText("FOX 11").assertIsDisplayed()
        rule.onNodeWithText("Rams vs. 49ers").assertIsDisplayed()
        rule.onNodeWithText("LIVE").assertIsDisplayed()

        rule.onNodeWithTag(homeSportFocusId(0)).performClick()
        assertEquals(listOf(sportFeed1, sportFeed2), openedSport)

        // Kids profile hides Live now in Sports shelf.
        liveAllowed = false
        rule.waitForIdle()
        assertTrue(rule.onAllNodesWithText("Live now in Sports").fetchSemanticsNodes().isEmpty())
        assertTrue(rule.onAllNodesWithTag(homeSportFocusId(0)).fetchSemanticsNodes().isEmpty())
    }

    @Test
    fun leftNavRailShowsProfileAndSwitchProfileButtonInUpperLeft() {
        val memory = FocusMemory()
        var switchClicked = 0
        val sampleProfile = ProfileInfo(id = 1L, name = "Sriram", isKids = false, colorIndex = 2)

        var expanded by mutableStateOf(false)
        rule.setContent {
            CindercastTheme(AppearanceSettings.DEFAULT.copy(navLayout = if (expanded) NavLayout.LEFT_RAIL_EXPANDED else NavLayout.LEFT_RAIL_AUTO)) {
                LeftNavRail(
                    activeTab = Route.HOME,
                    layout = if (expanded) NavLayout.LEFT_RAIL_EXPANDED else NavLayout.LEFT_RAIL_AUTO,
                    clockWeatherPlacement = ClockWeatherPlacement.TOP_RIGHT,
                    weather = null,
                    memory = memory,
                    onSelectTab = {},
                    profile = sampleProfile,
                    onSwitchProfile = { switchClicked++; expanded = true },
                )
            }
        }

        rule.onNodeWithText("Sriram").assertIsDisplayed()
        rule.onNodeWithText("Switch").assertIsDisplayed()
        rule.onNodeWithTag(NAV_SWITCH_PROFILE_ID).performClick()
        rule.waitUntil(3_000) {
            rule.onNodeWithTag(LEFT_NAV_RAIL_TAG).getUnclippedBoundsInRoot().run { (right - left).value } > 200f
        }
        rule.waitForIdle()
        assertEquals(1, switchClicked)
        rule.onNodeWithText("Sriram").assertIsDisplayed()
        val btnBounds = rule.onNodeWithText("Switch profile").getUnclippedBoundsInRoot()
        assertTrue("Switch profile clipped or hidden: bounds=$btnBounds", (btnBounds.right - btnBounds.left).value > 0f)
        rule.onNodeWithText("Switch profile").assertIsDisplayed()
    }

    @Test
    fun topNavBarShowsProfileAndSwitchProfileButtonInUpperLeft() {
        val memory = FocusMemory()
        var switchClicked = 0
        val sampleProfile = ProfileInfo(id = 2L, name = "Maya", isKids = true, colorIndex = 4)

        rule.setContent {
            CindercastTheme(AppearanceSettings.DEFAULT.copy(navLayout = NavLayout.TOP_BAR)) {
                TopNavBar(
                    activeTab = Route.HOME,
                    memory = memory,
                    onSelectTab = {},
                    profile = sampleProfile,
                    onSwitchProfile = { switchClicked++ },
                )
            }
        }

        rule.onNodeWithText("Maya").assertIsDisplayed()
        rule.onNodeWithText("Switch profile").assertIsDisplayed()
        rule.onNodeWithTag(NAV_SWITCH_PROFILE_ID).performClick()
        assertEquals(1, switchClicked)
    }
}
