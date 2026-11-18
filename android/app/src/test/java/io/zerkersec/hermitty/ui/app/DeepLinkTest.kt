package io.zerkersec.hermitty.ui.app

import org.junit.Assert.assertEquals
import org.junit.Test

class DeepLinkTest {
    private val host = "0123456789abcdef0123456789abcdef"

    @Test
    fun sessionOpensListThenTerminal() {
        assertEquals(
            listOf(Route.Sessions.of(host), Route.Terminal.of(host, "ab12")),
            DeepLink.routesFor(host, "ab12", agents = false),
        )
    }

    @Test
    fun noSessionOpensTheList() {
        assertEquals(listOf(Route.Sessions.of(host)), DeepLink.routesFor(host, null, agents = false))
    }

    @Test
    fun agentKindsOpenAgents() {
        assertEquals(
            listOf(Route.Sessions.of(host), Route.Agents.of(host)),
            DeepLink.routesFor(host, "ab12", agents = true),
        )
    }

    @Test
    fun malformedIdsOpenNothingOrOnlyTheList() {
        assertEquals(emptyList<String>(), DeepLink.routesFor(null, "ab12", agents = false))
        assertEquals(emptyList<String>(), DeepLink.routesFor("not-a-host", null, agents = false))
        assertEquals(emptyList<String>(), DeepLink.routesFor(host.uppercase(), null, agents = false))
        assertEquals(listOf(Route.Sessions.of(host)), DeepLink.routesFor(host, "../x", agents = false))
    }
}
