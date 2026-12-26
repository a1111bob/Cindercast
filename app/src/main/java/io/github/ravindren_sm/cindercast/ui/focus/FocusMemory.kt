package io.github.ravindren_sm.cindercast.ui.focus

import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup

/**
 * Bridges stable string focus IDs (what [io.github.ravindren_sm.cindercast.nav.NavStack]
 * remembers) and Compose's [FocusRequester]s.
 *
 * - Every focusable element registers a requester under its ID while it is on screen.
 * - [focusedId] always holds the ID of the element that currently has focus (single-focus rule).
 * - [tryFocus] moves focus to an ID if that element exists right now; callers fall back to a
 *   screen's initial-focus ID when the remembered one is gone (for example after a list reload).
 */
class FocusMemory(private val nanoTime: () -> Long = System::nanoTime) {
    var focusedId: String? = null
        internal set

    private val requesters = HashMap<String, FocusRequester>()

    /** For each open layer, what to return to when it closes, best first (see [trapFocus]). */
    internal val layerOpeners = mutableListOf<List<String>>()

    /** The elements on screen now, for [neverSkipARow]. */
    internal val spots = LinkedHashSet<NextRowNode>()

    internal fun requesterFor(id: String): FocusRequester = requesters.getOrPut(id) { FocusRequester() }

    /**
     * Called when an element is on screen. When a page is replaced by one with the same IDs, the old element's [release] runs
     * after the new one has picked up the shared requester, so the new one has to put it back or it could not be focused by ID.
     */
    internal fun retain(id: String, requester: FocusRequester) { requesters[id] = requester }

    internal fun release(id: String) {
        requesters.remove(id)
        if (focusedId == id) focusedId = null
    }

    private var editEndedAtNanos: Long? = null

    /** A text field just left edit mode (keyboard closed, or focus moved away). */
    fun noteEditEnded() { editEndedAtNanos = nanoTime() }

    /**
     * True shortly after an edit ended. On Fire OS, closing the keyboard with Back also clears the
     * field's focus, which ends the edit before the same Back press reaches the app; screens use this
     * to ignore that Back instead of leaving the screen.
     */
    fun justFinishedEditing(windowMillis: Long = 600): Boolean {
        val ended = editEndedAtNanos ?: return false
        return nanoTime() - ended < windowMillis * 1_000_000
    }

    /** True if focus moved. False if the ID is unknown or not attached yet. */
    fun tryFocus(id: String): Boolean {
        val requester = requesters[id] ?: return false
        return try { requester.requestFocus(); true } catch (_: IllegalStateException) { false }
    }

    /** Tries each ID in order; returns the one that took focus, or null. */
    fun tryFocusFirst(vararg ids: String?): String? = ids.firstOrNull { it != null && tryFocus(it) }
}

/** Active tab focus ID exposed by the shell when the Left Navigation Rail is in use, so Left at a row edge reaches the rail. */
val LocalLeftRailTabId = androidx.compose.runtime.compositionLocalOf<String?> { null }

/**
 * For a horizontal row of items: Left at the first item (when no left rail is active) and Right at the last stay put instead
 * of jumping to whatever lies diagonally nearest (the tab bar, or a button in the next row). When a left rail is active,
 * Left at the first item enters the rail at its active tab. Up and Down leave the row as usual. With [entryId], coming
 * into the row from above or below lands on that item (normally the first), not on whichever card is nearest the middle of
 * the element focus came from (a full-width row above would otherwise pick a card in the middle and skip the first ones).
 */
@androidx.compose.runtime.Composable
fun androidx.compose.ui.Modifier.keepHorizontalFocus(memory: FocusMemory? = null, entryId: String? = null): androidx.compose.ui.Modifier {
    val leftRailTabId = LocalLeftRailTabId.current
    return this
        .focusRow()
        .then(androidx.compose.ui.Modifier.focusProperties {
            onEnter = {
                val d = requestedFocusDirection
                if (memory != null && entryId != null && (d == androidx.compose.ui.focus.FocusDirection.Down || d == androidx.compose.ui.focus.FocusDirection.Up)) {
                    memory.tryFocus(entryId)
                }
            }
            if (leftRailTabId != null && memory != null) {
                left = memory.requesterFor(leftRailTabId)
            }
            onExit = {
                when (requestedFocusDirection) {
                    androidx.compose.ui.focus.FocusDirection.Right -> cancelFocusChange()
                    androidx.compose.ui.focus.FocusDirection.Left -> {
                        if (leftRailTabId == null || memory == null) {
                            cancelFocusChange()
                        }
                    }
                    else -> {}
                }
            }
        })
        .focusGroup()
}

/**
 * For a layer drawn over the screen (a dialog, a picker, the profiles screen): the D-pad cannot move focus out of it. The
 * screen underneath is still composed and focusable, so without this a press at the layer's edge could move focus to a
 * hidden element behind it, where the viewer can no longer see it. When the layer closes, focus returns to what opened it
 * (see [ReturnToOpener]).
 */
@androidx.compose.runtime.Composable
fun androidx.compose.ui.Modifier.trapFocus(memory: FocusMemory): androidx.compose.ui.Modifier {
    ReturnToOpener(memory)
    return heldInside()
}

/**
 * Remembers what was focused when a layer opened and focuses it again when the layer closes. Without it the system picks the
 * first element of the page, a tab, and the viewer has to find the way back. Does nothing when the page has placed focus itself.
 * A layer that takes over from another one (the PIN pad, then the profiles) inherits what opened the first.
 */
@androidx.compose.runtime.Composable
private fun ReturnToOpener(memory: FocusMemory) {
    val view = androidx.compose.ui.platform.LocalView.current
    val openers = androidx.compose.runtime.remember { (listOfNotNull(memory.focusedId) + memory.layerOpeners.lastOrNull().orEmpty()).distinct() }
    androidx.compose.runtime.DisposableEffect(Unit) {
        memory.layerOpeners += openers
        onDispose {
            memory.layerOpeners.indexOfLast { it === openers }.let { if (it >= 0) memory.layerOpeners.removeAt(it) }
            view.post {
                val now = memory.focusedId
                val fellToSettingsRail = now != null && now.startsWith("setting-rail-") && openers.firstOrNull()?.startsWith("setting-rail-") != true
                if (now == null || now.startsWith("nav-") || fellToSettingsRail) {
                    memory.tryFocusFirst(*openers.toTypedArray())
                }
            }
        }
    }
}

private fun androidx.compose.ui.Modifier.heldInside(): androidx.compose.ui.Modifier = this
    .focusLayer()
    .then(androidx.compose.ui.Modifier.focusProperties {
        onExit = {
            // Only D-pad moves are held; a focus request from code (for example returning focus when the layer closes) passes.
            val d = requestedFocusDirection
            if (d == androidx.compose.ui.focus.FocusDirection.Up || d == androidx.compose.ui.focus.FocusDirection.Down ||
                d == androidx.compose.ui.focus.FocusDirection.Left || d == androidx.compose.ui.focus.FocusDirection.Right ||
                d == androidx.compose.ui.focus.FocusDirection.Next || d == androidx.compose.ui.focus.FocusDirection.Previous) cancelFocusChange()
        }
    })
    .focusGroup()

/**
 * For a list beside another one (a category rail next to a poster grid): coming in from the side with Left or Right (or the
 * given [directions]) lands
 * on [target] (the selected category, the first visible card) instead of on the element level with where focus came from.
 * If that element is not composed (scrolled out of view), the usual geometric choice applies.
 */
fun androidx.compose.ui.Modifier.enterAt(
    memory: FocusMemory,
    directions: Set<androidx.compose.ui.focus.FocusDirection> = setOf(androidx.compose.ui.focus.FocusDirection.Left, androidx.compose.ui.focus.FocusDirection.Right),
    target: () -> String,
): androidx.compose.ui.Modifier = this
    .then(androidx.compose.ui.Modifier.focusProperties {
        onEnter = { if (requestedFocusDirection in directions) memory.tryFocus(target()) }
    })
    .focusGroup()
