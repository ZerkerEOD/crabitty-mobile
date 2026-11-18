package io.zerkersec.hermitty.ui.app

import androidx.compose.runtime.Composable

/*
 * Seam (ANDAPP, documented in the report): how the screens of the other packages plug into
 * the app's navigation. ANDAPP owns the NavHost; ANDTERM, ANDPLAT, ANDAGENTS and ANDPUSH own
 * their screens. Each neighbour exposes one entry composable with the shape of a type below,
 * and [FeatureWiring.install] (run at app start) assigns it to the matching slot of
 * [FeatureScreens]. An empty slot shows "not available in this build", so the app compiles,
 * starts and stays usable before every package is merged.
 */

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

/** What the terminal screen attaches to (5.4: tap a session, or "New session"). */
sealed interface TerminalTarget {
    /** `AttachTarget.Existing { id }`. */
    data class Existing(val session: String) : TerminalTarget

    /** `AttachTarget.New { name }`. */
    data class New(val name: String?) : TerminalTarget
}

/** ANDTERM: the terminal screen of 5.5 for [host]. */
typealias TerminalEntry = @Composable (host: String, target: TerminalTarget, nav: AppNavigator) -> Unit

/** ANDPLAT: one pairing screen of 5.3 (scan, paste or short code). */
typealias PairEntry = @Composable (nav: AppNavigator) -> Unit

/** ANDAGENTS: the agents screens of 5.6 for [host]. */
typealias AgentsEntry = @Composable (host: String, nav: AppNavigator) -> Unit

/** ANDPUSH: the Android delivery choice inside Settings > Notifications (5.8). */
typealias SettingsSection = @Composable () -> Unit

/**
 * ANDPLAT: the app lock (5.8 Privacy, 15.2 P1). Wraps the whole app; shows [content] when
 * unlocked. Empty slot: no lock.
 */
typealias LockGate = @Composable (content: @Composable () -> Unit) -> Unit

/** The slots. Written once at app start, read by the NavHost. */
object FeatureScreens {
    @Volatile var terminal: TerminalEntry? = null
    @Volatile var pairScan: PairEntry? = null
    @Volatile var pairPaste: PairEntry? = null
    @Volatile var pairShortCode: PairEntry? = null
    @Volatile var agents: AgentsEntry? = null
    @Volatile var pushDelivery: SettingsSection? = null
    @Volatile var lockGate: LockGate? = null
}
