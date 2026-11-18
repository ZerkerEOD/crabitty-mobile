package io.zerkersec.hermitty.ui.app

import io.zerkersec.hermitty.platform.push.DeepLinkTarget
import org.junit.Assert.assertEquals
import org.junit.Test

/** The one notification reader: what each validated push target opens (5.7). */
class DeepLinkTest {
    private val host = "0123456789abcdef0123456789abcdef"

    @Test
    fun namedSessionOpensTheListWhichOpensIt() {
        assertEquals(
            listOf("hosts/$host/sessions?open=build%20logs"),
            DeepLink.routesFor(DeepLinkTarget(host, "build logs", agents = false)),
        )
    }

    @Test
    fun noSessionOpensTheList() {
        assertEquals(listOf(Route.Sessions.of(host)), DeepLink.routesFor(DeepLinkTarget(host, null, agents = false)))
    }

    @Test
    fun agentKindsOpenAgentsWithTheAgentSessionInFront() {
        assertEquals(
            listOf(Route.Sessions.of(host), Route.Agents.of(host)),
            DeepLink.routesFor(DeepLinkTarget(host, null, agents = true)),
        )
        assertEquals(
            listOf(Route.Sessions.of(host), Route.Agents.of(host) + "?agent=claude%3Aabc&permission=true"),
            DeepLink.routesFor(DeepLinkTarget(host, "claude:abc", agents = true, permission = true)),
        )
    }

    @Test
    fun malformedExtrasOpenNothing() {
        assertEquals(null, DeepLinkTarget.fromExtras(null, "ab12", false))
        assertEquals(null, DeepLinkTarget.fromExtras(host.uppercase(), null, false))
        // A permission flag without the agents flag is ignored.
        assertEquals(DeepLinkTarget(host, null, false), DeepLinkTarget.fromExtras(host, null, false, true))
    }
}
