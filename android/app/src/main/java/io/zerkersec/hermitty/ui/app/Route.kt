package io.zerkersec.hermitty.ui.app

import java.net.URLEncoder

/**
 * Navigation routes of the app (ANDAPP owns app-level navigation). The owning package of
 * each destination is named. Path arguments: `host` is the daemon key id (32 lowercase hex),
 * `session` the session id in hex (mobile.md 11.1). Arguments are URL-encoded when built.
 */
sealed class Route(val pattern: String) {
    /** 5.1, ANDAPP: the first-open splash; ends on the host list. */
    data object Splash : Route("splash")

    /** 5.1, ANDAPP: the splash again from About ("Show welcome screen"); ends with Back. */
    data object SplashReplay : Route("splash/replay")

    /** 5.2, ANDAPP. */
    data object Hosts : Route("hosts")

    /** 5.3, ANDPLAT. */
    data object PairScan : Route("pair/scan")

    /** 5.3, ANDPLAT. */
    data object PairPaste : Route("pair/paste")

    /** 5.3, ANDPLAT. */
    data object PairShortCode : Route("pair/short-code")

    /**
     * 5.4, ANDAPP. [ARG_OPEN] (optional): a session NAME from a notification (5.7); the list
     * opens that session if it still exists.
     */
    data object Sessions : Route("hosts/{$ARG_HOST}/sessions?$ARG_OPEN={$ARG_OPEN}") {
        fun of(host: String, open: String? = null) =
            if (open.isNullOrEmpty()) "hosts/${enc(host)}/sessions"
            else "hosts/${enc(host)}/sessions?$ARG_OPEN=${enc(open)}"
    }

    /** 5.5, ANDTERM: attach to an existing session. */
    data object Terminal : Route("hosts/{$ARG_HOST}/sessions/{$ARG_SESSION}") {
        fun of(host: String, session: String) = "hosts/${enc(host)}/sessions/${enc(session)}"
    }

    /** 5.5, ANDTERM: create a session ("New session" in 5.4), with an optional name. */
    data object TerminalNew : Route("hosts/{$ARG_HOST}/new-session?$ARG_NAME={$ARG_NAME}") {
        fun of(host: String, name: String?) =
            if (name.isNullOrBlank()) "hosts/${enc(host)}/new-session"
            else "hosts/${enc(host)}/new-session?$ARG_NAME=${enc(name)}"
    }

    /** 5.6, ANDAGENTS (registered as `AgentsNav.pattern`, this plus optional arguments). */
    data object Agents : Route("hosts/{$ARG_HOST}/agents") {
        fun of(host: String) = "hosts/${enc(host)}/agents"
    }

    /** 5.8, ANDAPP. */
    data object Settings : Route("settings")

    /** 5.8, ANDAPP: the key row editor ("Appearance"). */
    data object SettingsKeyRow : Route("settings/key-row")

    /** 5.8, ANDAPP. */
    data object About : Route("about")

    companion object {
        const val ARG_HOST = "host"
        const val ARG_SESSION = "session"
        const val ARG_NAME = "name"
        const val ARG_OPEN = "open"

        val all: List<Route>
            get() = listOf(
                Splash, SplashReplay, Hosts, PairScan, PairPaste, PairShortCode, Sessions,
                Terminal, TerminalNew, Agents, Settings, SettingsKeyRow, About,
            )

        /** The first screen: the splash once after install, then the host list (5.1). */
        fun start(splashSeen: Boolean): Route = if (splashSeen) Hosts else Splash

        /**
         * The routes above the host list that reopen the last view (5.9: the session that was
         * on screen when the app went away); the core's `last_view()` gives [host] and [session].
         */
        fun reopen(host: String, session: String): List<String> =
            listOf(Sessions.of(host), Terminal.of(host, session))

        /** Percent-encoding without Android classes, so JVM tests can build routes. */
        internal fun enc(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")
    }
}
