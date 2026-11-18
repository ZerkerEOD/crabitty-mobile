package io.zerkersec.hermitty.ui.terminal

import io.zerkersec.hermitty.core.AttachTarget

/**
 * What the terminal screen attaches to (mobile.md 5.5), taken from the route
 * `hosts/{host}/sessions/{session}` (`Route.Terminal`).
 *
 * Seam with the navigation (ANDAPP): the session list opens an existing session with
 * `Route.Terminal.of(host, sessionIdHex)` and a new one with
 * `Route.Terminal.of(host, TerminalArgs.NEW_SESSION)`; the destination calls
 * [TerminalScreen] with the two path arguments. Session ids are hex, so [NEW_SESSION]
 * cannot collide with one.
 */
data class TerminalArgs(val host: String, val session: String) {
    val isNew: Boolean get() = session == NEW_SESSION

    val target: AttachTarget
        get() = if (isNew) AttachTarget.New(null) else AttachTarget.Existing(session)

    companion object {
        /** The `{session}` path argument that asks for a new session. */
        const val NEW_SESSION = "new"
    }
}
