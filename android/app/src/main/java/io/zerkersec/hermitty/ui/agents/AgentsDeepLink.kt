package io.zerkersec.hermitty.ui.agents

/**
 * Where a push notification of a `plugin:agents/...` kind leads (mobile.md 5.7, 8.3): the host's
 * Agents screen, with the agent session in front when the notification names one that still
 * exists. The app's one notification reader (`ui.app.DeepLink`) builds it from the validated
 * intent and navigates to [route]; the destination reads it back from the route's arguments
 * ([AgentsNav.linkFrom]).
 */
data class AgentsDeepLink(
    /** The daemon key id, 32 lowercase hex digits (11.1). */
    val host: String,
    /** The agent session to open, if the notification named one; matched against the list. */
    val agentSession: String?,
    /** The notification was a permission request (it may have ended by now, 9). */
    val permission: Boolean,
) {
    /** The navigation route of the Agents screen with this link's arguments ([AgentsNav]). */
    fun route(): String = AgentsNav.route(this)

    companion object {
        /** Longest agent session id accepted from outside. */
        const val MAX_AGENT_SESSION = 256

        private val HOST_ID = Regex("^[0-9a-f]{32}$")

        fun isHostId(s: String): Boolean = HOST_ID.matches(s)

        /** An agent session id from outside: printable, no controls, bounded; else none. */
        fun cleanAgentSession(s: String?): String? {
            if (s.isNullOrEmpty() || s.length > MAX_AGENT_SESSION) return null
            if (s.any { it.isISOControl() || it.isWhitespace() }) return null
            return s
        }
    }
}
