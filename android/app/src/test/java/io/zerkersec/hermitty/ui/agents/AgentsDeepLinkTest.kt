package io.zerkersec.hermitty.ui.agents

import io.zerkersec.hermitty.push.NotificationContent
import io.zerkersec.hermitty.ui.app.Route
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AgentsDeepLinkTest {
    private fun content(kind: String, host: String = HOST, session: String? = "claude:abc") = NotificationContent(
        host = host,
        hostName = "box",
        kind = kind,
        headline = "Permission requested",
        session = session,
        title = "t",
        atMs = 1UL,
        eventId = "e",
        collapse = null,
    )

    @Test
    fun agentsNotificationsOpenTheAgentsScreen() {
        val link = AgentsDeepLink.fromNotification(content("plugin:agents/permission"))!!
        assertEquals(HOST, link.host)
        assertEquals("claude:abc", link.agentSession)
        assertTrue(link.permission)
        val waiting = AgentsDeepLink.fromNotification(content("plugin:agents/waiting"))!!
        assertFalse(waiting.permission)
    }

    @Test
    fun otherNotificationsAndBadHostsAreNotAgentsLinks() {
        assertNull(AgentsDeepLink.fromNotification(content("command.finished")))
        assertNull(AgentsDeepLink.fromNotification(content("plugin:agentsX/permission")))
        assertNull(AgentsDeepLink.fromNotification(content("plugin:agents/permission", host = "ABC")))
        assertNull(AgentsDeepLink.fromNotification(content("plugin:agents/permission", host = HOST.uppercase())))
    }

    @Test
    fun hostileAgentSessionIdsAreDropped() {
        assertNull(AgentsDeepLink.fromNotification(content("plugin:agents/waiting", session = "a\u001b[2Jb"))!!.agentSession)
        assertNull(AgentsDeepLink.fromNotification(content("plugin:agents/waiting", session = "a b"))!!.agentSession)
        assertNull(AgentsDeepLink.fromNotification(content("plugin:agents/waiting", session = "x".repeat(257)))!!.agentSession)
        assertNull(AgentsDeepLink.fromNotification(content("plugin:agents/waiting", session = null))!!.agentSession)
    }

    @Test
    fun extrasRoundTripAndRejectMalformedInput() {
        val link = AgentsDeepLink(HOST, "claude:abc", permission = true)
        val extras = link.toExtras()
        assertEquals(link, AgentsDeepLink.fromExtras { extras[it] })
        assertNull(AgentsDeepLink.fromExtras { null })
        assertNull(AgentsDeepLink.fromExtras { if (it == AgentsDeepLink.EXTRA_HOST) "../../etc" else null })
        val bare = AgentsDeepLink.fromExtras { if (it == AgentsDeepLink.EXTRA_HOST) HOST else null }!!
        assertNull(bare.agentSession)
        assertFalse(bare.permission)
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
