package io.zerkersec.crabitty.ui.terminal

import io.zerkersec.crabitty.core.AttachTarget
import io.zerkersec.crabitty.ui.app.TerminalTarget

/**
 * What the terminal screen attaches to (mobile.md 5.5). The navigation has one convention for
 * it: `Route.Terminal` (`hosts/{host}/sessions/{session}`) attaches an existing session,
 * `Route.TerminalNew` (`hosts/{host}/new-session?name=...`) creates one; the destinations hand
 * the screen a [TerminalTarget], and [of] turns it into these arguments.
 */
data class TerminalArgs(
    val host: String,
    /** The session id in hex; null for a new session. */
    val session: String?,
    /** The name asked for a new session ("New session" in 5.4), if any. */
    val newName: String? = null,
) {
    val isNew: Boolean get() = session == null

    val target: AttachTarget
        get() = if (session == null) AttachTarget.New(newName?.takeIf { it.isNotBlank() }) else AttachTarget.Existing(session)

    /** A stable key for the screen's view model. */
    val key: String get() = if (session == null) "terminal:$host:new:${newName.orEmpty()}" else "terminal:$host:$session"

    companion object {
        fun of(host: String, target: TerminalTarget): TerminalArgs = when (target) {
            is TerminalTarget.Existing -> TerminalArgs(host, target.session)
            is TerminalTarget.New -> TerminalArgs(host, null, target.name)
        }
    }
}
