package io.zerkersec.crabitty.ui.app

import android.content.Intent
import io.zerkersec.crabitty.platform.push.DeepLinkTarget
import io.zerkersec.crabitty.platform.push.PushDeepLink
import io.zerkersec.crabitty.ui.agents.AgentsDeepLink
import io.zerkersec.crabitty.ui.agents.AgentsNav

/**
 * The one reader of notification taps (5.7, 8.3). The only intents the app posts are
 * ANDPUSH's ([PushDeepLink.intent], from every notification); [MainActivity] hands each intent
 * it receives to [read] and navigates.
 *
 * - the placeholder of an unreadable push: the host list;
 * - an agents kind (`plugin:agents/...`): the host's session list, then its Agents screen
 *   with the agent session in front if the notification named one ([AgentsDeepLink]);
 * - otherwise the host's session list, which opens the named session if it still exists
 *   (the push carries the session's name, not its id).
 *
 * Everything read from an intent is validated ([DeepLinkTarget.fromExtras]): the activity is
 * exported (it is the launcher), so its extras may come from any app.
 */
object DeepLink {
    /** The routes to push above the host list; null when [intent] is not a notification tap. */
    fun read(intent: Intent?): List<String>? {
        if (PushDeepLink.isHostList(intent)) return emptyList()
        val target = PushDeepLink.read(intent) ?: return null
        return routesFor(target)
    }

    /** Pure, for tests. */
    fun routesFor(target: DeepLinkTarget): List<String> {
        if (target.agents) {
            val link = AgentsDeepLink(
                host = target.host,
                agentSession = AgentsDeepLink.cleanAgentSession(target.sessionName),
                permission = target.permission,
            )
            return listOf(Route.Sessions.of(target.host), AgentsNav.route(link))
        }
        return listOf(Route.Sessions.of(target.host, target.sessionName))
    }
}
