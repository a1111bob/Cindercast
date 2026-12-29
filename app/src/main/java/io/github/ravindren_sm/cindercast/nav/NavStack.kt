package io.github.ravindren_sm.cindercast.nav

/** Screens of the app (route list from the prototype's design notes). */
enum class Route(val path: String, val label: String, val isTab: Boolean = false) {
    HOME("/home", "Home", isTab = true),
    LIVE_TV("/live-tv", "Live TV", isTab = true),
    LIVE_PLAYER("/live-tv/player", "Live player"),
    MULTI_VIEW("/live-tv/multi-view", "Multi-view"),
    TV_GUIDE("/tv-guide", "TV Guide", isTab = true),
    SPORTS("/sports", "Sports", isTab = true),
    MOVIES("/movies", "Movies", isTab = true),
    MOVIE_DETAIL("/movies/:id", "Movie"),
    SHOWS("/shows", "Shows", isTab = true),
    SHOW_DETAIL("/shows/:id", "Show"),
    VOD_PLAYER("/vod/player", "VOD player"),
    SEARCH("/search", "Search", isTab = true),
    SAVED("/saved", "Saved", isTab = true),
    FAVORITES("/favorites", "Favorites", isTab = true),
    SETTINGS("/settings", "Settings", isTab = true),
    SETUP("/setup", "Setup");

    companion object {
        /** Navigation rail / top bar order, keeping Search right at the top. */
        val TABS: List<Route> = listOf(
            SEARCH,
            HOME,
            LIVE_TV,
            TV_GUIDE,
            SPORTS,
            MOVIES,
            SHOWS,
            SAVED,
            FAVORITES,
            SETTINGS,
        )
    }
}

/** Focus ID of a top-bar tab. */
fun tabFocusId(route: Route) = "nav-${route.name.lowercase()}"

/**
 * Route access policy for Kids profiles: Live TV, Live player, Multi-view, TV Guide, Sports, and Saved
 * are blocked while Search remains visible and usable (with allowlisted results).
 */
object KidsRoutes {
    val BLOCKED: Set<Route> = setOf(
        Route.LIVE_TV,
        Route.LIVE_PLAYER,
        Route.MULTI_VIEW,
        Route.TV_GUIDE,
        Route.SPORTS,
        Route.SAVED,
    )

    fun isAllowed(route: Route, isKids: Boolean): Boolean = !isKids || route !in BLOCKED

    fun tabs(isKids: Boolean): List<Route> =
        if (isKids) Route.TABS.filter { it !in BLOCKED } else Route.TABS
}

/** One screen on the stack. [savedFocusId] is the element focused when the user left it. */
data class RouteEntry(
    val route: Route,
    val params: Map<String, String> = emptyMap(),
    val savedFocusId: String? = null,
)

/**
 * Immutable back stack with focus memory (behavior of the prototype's AppStateContext):
 *
 * - [navigate] remembers which element had focus on the screen being left, then pushes
 *   (or, with `replace`, swaps the top screen).
 * - [goBack] pops and returns a stack whose [restoreFocusId] is the focus remembered by the
 *   screen we are returning to. At the root it returns null, so the caller can exit.
 * - [switchToTab] records the current screen's focus and pushes the new tab (keeping up to [MAX_DEPTH]
 *   frames so Back walks back through every visited screen). Selecting [Route.HOME] returns to root.
 * - [resetToTab] switches top-level tab: stack becomes [Home, tab], so Back from a tab returns
 *   to Home with that tab's button focused.
 *
 * [restoreFocusId] is meant to be applied once after a change, then ignored.
 */
class NavStack private constructor(
    val frames: List<RouteEntry>,
    val restoreFocusId: String? = null,
) {
    init { require(frames.isNotEmpty()) { "stack must not be empty" } }

    val current: RouteEntry get() = frames.last()
    val depth: Int get() = frames.size
    val canGoBack: Boolean get() = frames.size > 1

    fun navigate(
        route: Route,
        params: Map<String, String> = emptyMap(),
        currentFocusId: String?,
        replace: Boolean = false,
    ): NavStack {
        val top = current.copy(savedFocusId = currentFocusId ?: current.savedFocusId)
        val base = frames.dropLast(1)
        val next = if (replace) base + RouteEntry(route, params, top.savedFocusId)
                   else base + top + RouteEntry(route, params)
        return NavStack(next, restoreFocusId = null)
    }

    fun goBack(): NavStack? {
        if (current.route == Route.HOME || !canGoBack) return null
        val remaining = frames.dropLast(1)
        return NavStack(remaining, restoreFocusId = remaining.last().savedFocusId)
    }

    fun switchToTab(tab: Route, currentFocusId: String?, focusTabBar: Boolean = true): NavStack {
        require(tab.isTab) { "not a top-level tab" }
        if (tab == current.route) return this
        val focusId = if (focusTabBar) tabFocusId(tab) else null
        if (tab == Route.HOME) return NavStack(listOf(RouteEntry(Route.HOME)), restoreFocusId = focusId)
        val top = current.copy(savedFocusId = currentFocusId ?: current.savedFocusId)
        val combined = frames.dropLast(1) + top + RouteEntry(tab)
        val capped = if (combined.size > MAX_DEPTH) {
            listOf(combined.first()) + combined.takeLast(MAX_DEPTH - 1)
        } else {
            combined
        }
        return NavStack(capped, restoreFocusId = focusId)
    }

    fun resetToTab(tab: Route): NavStack {
        require(tab.isTab) { "not a top-level tab" }
        if (tab == Route.HOME) return NavStack(listOf(RouteEntry(Route.HOME)), restoreFocusId = tabFocusId(tab))
        // Opening the tab focuses its tab button; Home's savedFocusId stays null so Back from the tab lands on Home's own first item.
        return NavStack(
            listOf(RouteEntry(Route.HOME), RouteEntry(tab)),
            restoreFocusId = tabFocusId(tab),
        )
    }

    /**
     * Opens a tab from a button on another screen (a Home door): focus goes into the tab's page, not to the tab in the bar,
     * since the viewer chose that page by name and wants to start on it. Preserves history when called from non-Home screens.
     */
    fun enterTab(tab: Route, currentFocusId: String? = null): NavStack {
        require(tab.isTab && tab != Route.HOME) { "not a tab with a page to enter" }
        if (current.route == Route.HOME) {
            return NavStack(listOf(RouteEntry(Route.HOME), RouteEntry(tab)), restoreFocusId = null)
        }
        return switchToTab(tab, currentFocusId, focusTabBar = false)
    }

    /**
     * Replaces the focus remembered by the screen below the current one. For a screen that changes
     * what the screen below should return to, such as the live player after a channel change: Back then
     * lands on the channel being watched. No effect at the root.
     */
    fun withPreviousFocus(focusId: String): NavStack {
        if (frames.size < 2) return this
        val below = frames.size - 2
        val updated = frames.toMutableList().also { it[below] = it[below].copy(savedFocusId = focusId) }
        return NavStack(updated, restoreFocusId = restoreFocusId)
    }

    companion object {
        const val MAX_DEPTH = 24
        fun start(route: Route = Route.HOME) = NavStack(listOf(RouteEntry(route)))
    }
}
