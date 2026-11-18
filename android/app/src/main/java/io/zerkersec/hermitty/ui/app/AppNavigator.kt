package io.zerkersec.hermitty.ui.app

/** Navigation offered to every screen. Routes are built with [Route]'s `of` functions. */
interface AppNavigator {
    /** Opens [route] on top of the current screen. */
    fun open(route: String)

    /** Goes back one screen (leaves the app from the host list). */
    fun back()

    /** Clears the stack down to the host list. */
    fun home()

    /** After a successful pairing: the host list, then that host's session list. */
    fun paired(host: String)
}

/**
 * What the terminal screen attaches to (5.5: tap a session, or "New session"). The one
 * convention: [Route.Terminal] carries an existing session's id, [Route.TerminalNew] asks for
 * a new session with an optional name; their destinations build this.
 */
sealed interface TerminalTarget {
    /** `AttachTarget.Existing { id }`. */
    data class Existing(val session: String) : TerminalTarget

    /** `AttachTarget.New { name }`. */
    data class New(val name: String?) : TerminalTarget
}
