package io.zerkersec.hermitty.ui.agents

import io.zerkersec.hermitty.ui.app.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentsDeepLinkTest {
    @Test
    fun hostileAgentSessionIdsAreDropped() {
        assertNull(AgentsDeepLink.cleanAgentSession("a\u001b[2Jb"))
        assertNull(AgentsDeepLink.cleanAgentSession("a b"))
        assertNull(AgentsDeepLink.cleanAgentSession("x".repeat(257)))
        assertNull(AgentsDeepLink.cleanAgentSession(null))
        assertEquals("claude:abc", AgentsDeepLink.cleanAgentSession("claude:abc"))
    }

    @Test
    fun routesMatchTheSkeletonsAgentsRoute() {
        assertEquals(Route.Agents.of(HOST), AgentsDeepLink(HOST, null, permission = false).route())
        assertTrue(AgentsNav.pattern.startsWith(Route.Agents.pattern + "?"))
        val r = AgentsDeepLink(HOST, "claude:a b/c", permission = true).route()
        assertEquals(Route.Agents.of(HOST) + "?agent=claude%3Aa%20b%2Fc&permission=true", r)
        assertFalse(r.contains('{'))
    }

    @Test
    fun navigationArgumentsAreCheckedLikeIntents() {
        assertEquals(AgentsDeepLink(HOST, "a", true), AgentsNav.linkFrom(HOST, "a", true))
        assertNull(AgentsNav.linkFrom(null, "a", true))
        assertNull(AgentsNav.linkFrom("nothex", "a", true))
        assertNull(AgentsNav.linkFrom(HOST, "a\nb", false)!!.agentSession)
    }
}
