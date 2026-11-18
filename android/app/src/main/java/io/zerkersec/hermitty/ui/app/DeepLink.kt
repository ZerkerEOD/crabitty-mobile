package io.zerkersec.hermitty.ui.app

import android.content.Context
import android.content.Intent

/**
 * Seam (ANDAPP, documented in the report): how a notification opens a screen (5.7, 8.3).
 * ANDPUSH builds its `PendingIntent` with [intent]; [MainActivity] reads the extras with
 * [routesFor] and navigates.
 *
 * - a session named: the host's session list, then that session's terminal;
 * - no session, or the session is gone (the terminal screen handles "gone"): the host's
 *   session list;
 * - `agents = true` (`plugin:agents/*` kinds): the host's agents screen.
 */
object DeepLink {
    const val EXTRA_HOST = "deeplink.host"
    const val EXTRA_SESSION = "deeplink.session"
    const val EXTRA_AGENTS = "deeplink.agents"

    fun intent(context: Context, host: String, session: String?, agents: Boolean): Intent =
        Intent(context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_HOST, host)
            .putExtra(EXTRA_SESSION, session)
            .putExtra(EXTRA_AGENTS, agents)

    /**
     * The routes to push above the host list, in order; empty when [host] is missing or not a
     * host id (32 lowercase hex, 11.1). Pure, for tests.
     */
    fun routesFor(host: String?, session: String?, agents: Boolean): List<String> {
        if (host == null || !HOST_ID.matches(host)) return emptyList()
        val list = mutableListOf(Route.Sessions.of(host))
        when {
            agents -> list += Route.Agents.of(host)
            session != null && SESSION_ID.matches(session) -> list += Route.Terminal.of(host, session)
        }
        return list
    }

    fun routesFor(intent: Intent?): List<String> {
        if (intent == null) return emptyList()
        return routesFor(
            intent.getStringExtra(EXTRA_HOST),
            intent.getStringExtra(EXTRA_SESSION),
            intent.getBooleanExtra(EXTRA_AGENTS, false),
        )
    }

    private val HOST_ID = Regex("^[0-9a-f]{32}$")
    private val SESSION_ID = Regex("^[0-9a-f]{1,64}$")
}
