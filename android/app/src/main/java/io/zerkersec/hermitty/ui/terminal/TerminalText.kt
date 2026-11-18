package io.zerkersec.hermitty.ui.terminal

import io.zerkersec.hermitty.core.ConnState
import io.zerkersec.hermitty.core.CoreException
import io.zerkersec.hermitty.core.RouteKind
import io.zerkersec.hermitty.ui.app.HostRevoked
import kotlin.math.ceil

/**
 * The terminal screen's sentences (mobile.md 5.5). Kept in code because the resources belong to
 * the app package; plain words only (section 16). Errors are fixed sentences: text from a
 * daemon or a service is never shown as an error message.
 */
object TerminalText {
    const val CONNECTING = "Connecting…"
    const val LIVE_DIRECT = "Live · direct"
    const val LIVE_HOSTED = "Live · hosted channel"
    const val RECONNECTING = "Reconnecting…"
    const val PAUSED = "Waiting for a network"
    const val DETACHED = "Detached"
    const val ENDED = "Session ended"
    const val NOT_PAIRED = "Not paired"
    const val ATTACHING = "Opening the session…"
    const val VIEW_ONLY = "View only"
    const val VIEW_ONLY_DETAIL = "This device can watch this session but not type into it."
    const val RECONNECT = "Reconnect"
    const val TRY_AGAIN = "Try again"
    const val BACK = "Back"
    const val CLOSE = "Close"
    const val FIND = "Find"
    const val PANES = "Panes"
    const val PANE = "Pane"
    const val TABS_AND_PANES = "Tabs and panes"
    const val TAB = "Tab"
    const val PANE_EXITED = "exited"
    const val FOCUSED = "focused"
    const val SEARCH_HINT = "Search the scrollback"
    const val SEARCH_PREVIOUS = "Previous match"
    const val SEARCH_NEXT = "Next match"
    const val SEARCH_CLOSE = "Close search"
    const val SEARCH_NONE = "No matches"
    const val SEARCH_PARTIAL = "searching…"
    const val COPY = "Copy"
    const val SELECT_ALL = "Select all"
    const val SEARCH = "Search"
    const val COPIED = "Copied"
    const val OPEN = "Open"
    const val LINK_TITLE = "Link"
    const val LINK_COPY_ONLY = "This kind of link can only be copied."
    const val LINK_NO_APP = "No app on this phone can open this link."
    const val PASTE = "Paste"
    const val CANCEL = "Cancel"
    const val PASTE_NOTHING = "There is no text to paste."
    const val CLIPBOARD_TITLE = "Copy text from the program?"
    const val CLIPBOARD_DETAIL = "A program in this session wants to put this text on the clipboard:"
    const val ALLOW = "Allow"
    const val DENY = "Deny"
    const val DECLINE = "Decline"
    const val TERMINAL_LABEL = "Terminal"
    const val SURFACE_FAILED = "The terminal cannot be drawn on this phone right now."
    const val SESSION_GONE = "This session cannot be reopened from here. Go back and pick it again."
    const val REVOKED = "This phone is no longer paired with this host. Go back to pair again or to remove the host."

    /**
     * What a failed attach shows: a host that no longer knows this device cannot be retried
     * ([HostRevoked]); everything else can.
     */
    fun failure(e: Throwable): TerminalPhase.Failed =
        if (HostRevoked.isRevokedError(e)) TerminalPhase.Failed(REVOKED, canRetry = false)
        else TerminalPhase.Failed(error(e), canRetry = true)

    /**
     * The phase after the link ended with [reason] (the core's sentence): the host refusing this
     * device as not paired is shown as such, not as an ended session.
     */
    fun ending(reason: String): TerminalPhase =
        if (HostRevoked.matches(reason)) TerminalPhase.Failed(REVOKED, canRetry = false)
        else TerminalPhase.Ended(reason)

    fun pasteLines(lines: UInt): String = if (lines == 1u) "Paste 1 line?" else "Paste $lines lines?"

    fun reconnectingIn(seconds: Long): String =
        if (seconds <= 0) RECONNECTING else "Reconnecting in $seconds s"

    fun searchPosition(current: UInt, matches: UInt, complete: Boolean): String {
        if (matches == 0u) return if (complete) SEARCH_NONE else SEARCH_PARTIAL
        val base = "${current} of ${matches}"
        return if (complete) base else "$base, $SEARCH_PARTIAL"
    }

    fun tabTitle(index: UInt, title: String): String =
        if (title.isBlank()) "$TAB ${index + 1u}" else title

    /**
     * The top bar's state line (5.5). For `Reconnecting`, [reconnectAtMs] is when the next
     * attempt starts on the same clock as [nowMs] (set when the state arrived).
     */
    fun state(state: ConnState?, nowMs: Long, reconnectAtMs: Long?): String = when (state) {
        null, ConnState.Connecting -> CONNECTING
        is ConnState.Live -> if (state.route == RouteKind.DIRECT) LIVE_DIRECT else LIVE_HOSTED
        is ConnState.Reconnecting -> {
            val left = (reconnectAtMs ?: nowMs) - nowMs
            reconnectingIn(ceil(left / 1000.0).toLong())
        }
        ConnState.Paused -> PAUSED
        ConnState.Detached -> DETACHED
        is ConnState.Ended -> if (HostRevoked.matches(state.reason)) NOT_PAIRED else ENDED
    }

    /** A plain sentence for any failure of a binding call (SHELL-RULES: every call can fail). */
    fun error(e: Throwable): String = when (e) {
        is CoreException.Invalid -> "The app made a request the host did not understand."
        is CoreException.Unreachable -> "The host cannot be reached right now. Check the network and try again."
        is CoreException.Refused -> "The host refused the request."
        is CoreException.KeyChanged -> "This host's identity has changed. Pair with it again before connecting."
        is CoreException.Expired -> "This pairing has expired. Connect once over a direct route, or pair again."
        is CoreException.Exists -> "This host is already paired in another way."
        is CoreException.Limited -> "Too many attempts. Wait a moment and try again."
        is CoreException.ReadOnly -> "This device can only watch this session."
        is CoreException.NotPaired -> "This host is no longer paired with this phone."
        is CoreException.Platform -> "A service of the phone failed. Try again."
        is CoreException.Storage -> "The app could not read or write its own data."
        is CoreException.NotImplemented -> "This part of the app is not finished yet."
        is CoreException.Internal -> "Something went wrong inside the app."
        else -> "Something went wrong."
    }
}
