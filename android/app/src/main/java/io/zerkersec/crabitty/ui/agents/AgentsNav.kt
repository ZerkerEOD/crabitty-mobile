package io.zerkersec.crabitty.ui.agents

import androidx.navigation.NamedNavArgument
import androidx.navigation.NavType
import androidx.navigation.navArgument
import io.zerkersec.crabitty.ui.app.Route
import java.net.URLEncoder

/**
 * Navigation of the Agents destination (seam with ANDAPP's NavHost).
 *
 * [pattern] is `Route.Agents.pattern` plus two optional query arguments, so the plain
 * `Route.Agents.of(host)` still matches it and a deep link can add the agent session to put
 * in front. ANDAPP registers the destination as
 * `composable(AgentsNav.pattern, arguments = AgentsNav.arguments) { AgentsDestination(it, core, onBack) }`.
 */
object AgentsNav {
    const val ARG_HOST = "host"
    const val ARG_AGENT = "agent"
    const val ARG_PERMISSION = "permission"

    val pattern: String = Route.Agents.pattern + "?$ARG_AGENT={$ARG_AGENT}&$ARG_PERMISSION={$ARG_PERMISSION}"

    /** The NavHost argument list (a getter, so JVM tests never build navigation types). */
    val arguments: List<NamedNavArgument>
        get() = listOf(
            navArgument(ARG_HOST) { type = NavType.StringType },
            navArgument(ARG_AGENT) {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
            navArgument(ARG_PERMISSION) {
                type = NavType.BoolType
                defaultValue = false
            },
        )

    /** The route for [link]; without an agent session it is exactly `Route.Agents.of(host)`. */
    fun route(link: AgentsDeepLink): String {
        val base = Route.Agents.of(link.host)
        val agent = link.agentSession ?: return if (link.permission) "$base?$ARG_PERMISSION=true" else base
        return "$base?$ARG_AGENT=${encode(agent)}&$ARG_PERMISSION=${link.permission}"
    }

    /** The link a destination was opened with, from its decoded arguments; null if malformed. */
    fun linkFrom(host: String?, agent: String?, permission: Boolean): AgentsDeepLink? {
        if (host == null || !AgentsDeepLink.isHostId(host)) return null
        return AgentsDeepLink(host, AgentsDeepLink.cleanAgentSession(agent), permission)
    }

    /** Percent-encoding for a query value (navigation decodes `%XX`, not `+`). */
    internal fun encode(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
