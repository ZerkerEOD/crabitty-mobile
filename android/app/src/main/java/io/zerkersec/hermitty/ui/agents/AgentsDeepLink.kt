package io.zerkersec.hermitty.ui.agents

import android.content.Intent
import io.zerkersec.hermitty.brand.Brand
import io.zerkersec.hermitty.push.NotificationContent

/**
 * Entry into the agents screens from a push notification (mobile.md 5.7, 8.3): a notification
 * of a `plugin:agents/*` kind opens the host's Agents screen, with the agent session in front
 * when the notification names one that still exists.
 *
 * Seam with ANDPUSH (the notification's `PendingIntent`) and ANDAPP (the activity and its
 * navigation): ANDPUSH calls [fromNotification] and, when it returns a link, [writeTo] on the
 * intent; the activity calls [readFrom] on the intent it receives and navigates to [route].
 * Everything read from an intent is checked here, since intents can come from anywhere.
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

    /** The link as intent extras (pure, for tests and for [writeTo]). */
    fun toExtras(): Map<String, String> = buildMap {
        put(EXTRA_HOST, host)
        agentSession?.let { put(EXTRA_AGENT_SESSION, it) }
        put(EXTRA_PERMISSION, permission.toString())
    }

    fun writeTo(intent: Intent): Intent {
        for ((k, v) in toExtras()) intent.putExtra(k, v)
        return intent
    }

    companion object {
        /** Kinds of the agents plugin's notify events (8.6). */
        const val KIND_PREFIX = "plugin:agents/"
        const val KIND_PERMISSION = "plugin:agents/permission"

        private const val EXTRA_PREFIX = Brand.ANDROID_PACKAGE + ".agents."
        const val EXTRA_HOST = EXTRA_PREFIX + "HOST"
        const val EXTRA_AGENT_SESSION = EXTRA_PREFIX + "AGENT_SESSION"
        const val EXTRA_PERMISSION = EXTRA_PREFIX + "PERMISSION"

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

        /**
         * The link for an opened push, or null when the notification is not an agents event
         * (the caller then opens the session or the session list, 5.7). The notification's
         * `session` field is taken as the agent session to focus; the screen ignores it when
         * no agent session has that id.
         */
        fun fromNotification(content: NotificationContent): AgentsDeepLink? {
            if (!content.kind.startsWith(KIND_PREFIX)) return null
            if (!isHostId(content.host)) return null
            return AgentsDeepLink(
                host = content.host,
                agentSession = cleanAgentSession(content.session),
                permission = content.kind == KIND_PERMISSION,
            )
        }

        /** Reads a link from extras; null when absent or malformed. */
        fun fromExtras(get: (String) -> String?): AgentsDeepLink? {
            val host = get(EXTRA_HOST) ?: return null
            if (!isHostId(host)) return null
            return AgentsDeepLink(
                host = host,
                agentSession = cleanAgentSession(get(EXTRA_AGENT_SESSION)),
                permission = get(EXTRA_PERMISSION) == "true",
            )
        }

        fun readFrom(intent: Intent?): AgentsDeepLink? {
            val i = intent ?: return null
            return fromExtras { key -> i.getStringExtra(key) }
        }
    }
}
