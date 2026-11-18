package io.zerkersec.hermitty.ui.app

/**
 * Navigation routes (stubs, MSKEL). ANDAPP wires them into a NavHost once O6 is met; the
 * owning package of each destination is named. Path arguments: `host` is the daemon key id
 * (32 lowercase hex), `session` the session id in hex (mobile.md 11.1).
 */
sealed class Route(val pattern: String) {
    /** 5.1, ANDAPP. */
    data object Splash : Route("splash")

    /** 5.2, ANDAPP. */
    data object Hosts : Route("hosts")

    /** 5.3, ANDPLAT. */
    data object PairScan : Route("pair/scan")

    /** 5.3, ANDPLAT. */
    data object PairPaste : Route("pair/paste")

    /** 5.3, ANDPLAT. */
    data object PairShortCode : Route("pair/short-code")

    /** 5.4, ANDAPP. */
    data object Sessions : Route("hosts/{host}/sessions") {
        fun of(host: String) = "hosts/$host/sessions"
    }

    /** 5.5, ANDTERM. */
    data object Terminal : Route("hosts/{host}/sessions/{session}") {
        fun of(host: String, session: String) = "hosts/$host/sessions/$session"
    }

    /** 5.6, ANDAGENTS. */
    data object Agents : Route("hosts/{host}/agents") {
        fun of(host: String) = "hosts/$host/agents"
    }

    /** 5.8, ANDAPP. */
    data object Settings : Route("settings")

    /** 5.8, ANDAPP. */
    data object About : Route("about")

    companion object {
        val all: List<Route>
            get() = listOf(Splash, Hosts, PairScan, PairPaste, PairShortCode, Sessions, Terminal, Agents, Settings, About)
    }
}
