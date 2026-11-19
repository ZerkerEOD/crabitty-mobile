package io.zerkersec.crabitty.ui.hosts

import io.zerkersec.crabitty.core.HostAlert
import io.zerkersec.crabitty.core.PushState
import io.zerkersec.crabitty.ui.app.FakeCore.Companion.host
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HostRowTest {
    private val now = 1_000_000L

    @Test
    fun routeBadgeFollowsEndpointsAndHosted() {
        assertEquals(RouteBadge.DIRECT, HostRow.from(host(hosted = false), now).route)
        assertEquals(RouteBadge.BOTH, HostRow.from(host(hosted = true), now).route)
        assertEquals(RouteBadge.HOSTED, HostRow.from(host(endpoints = emptyList(), hosted = true), now).route)
        assertEquals(RouteBadge.NONE, HostRow.from(host(endpoints = emptyList(), hosted = false), now).route)
    }

    @Test
    fun labelReplacesTheNameAndKeepsItAsSubtitle() {
        val row = HostRow.from(host(name = "ws-01", label = "Desk"), now)
        assertEquals("Desk", row.title)
        assertEquals("ws-01", row.subtitle)
        val plain = HostRow.from(host(name = "ws-01", label = "  "), now)
        assertEquals("ws-01", plain.title)
        assertNull(plain.subtitle)
        assertNull(plain.label)
    }

    @Test
    fun warnings() {
        assertEquals(listOf(HostWarning.KEY_CHANGED), HostRow.from(host(keyChanged = true), now).warnings)
        val revoked = HostRow.from(host(keyChanged = true), now, revoked = true)
        assertEquals(listOf(HostWarning.REVOKED, HostWarning.KEY_CHANGED), revoked.warnings)
        assertEquals(listOf(HostWarning.KEY_CHANGED), revoked.withRevoked(false).warnings)
        assertEquals(revoked.warnings, revoked.withRevoked(false).withRevoked(true).warnings)
        assertEquals("No longer paired", warningText(HostWarning.REVOKED))
        val expired = host(hosted = true, ticketExpiresMs = (now - 1).toULong())
        assertEquals(listOf(HostWarning.HOSTED_EXPIRED), HostRow.from(expired, now).warnings)
        val valid = host(hosted = true, ticketExpiresMs = (now + 60_000).toULong())
        assertTrue(HostRow.from(valid, now).warnings.isEmpty())
        val pending = host(push = PushState.Pending)
        assertEquals(listOf(HostWarning.PUSH_NOT_SET_UP), HostRow.from(pending, now).warnings)
        val failed = host(push = PushState.Failed("relay refused"))
        assertEquals(listOf(HostWarning.PUSH_NOT_SET_UP), HostRow.from(failed, now).warnings)
        assertTrue(HostRow.from(host(push = PushState.On), now).warnings.isEmpty())
    }

    @Test
    fun pushWantedUnlessOff() {
        assertFalse(HostRow.from(host(push = PushState.Off), now).pushWanted)
        assertTrue(HostRow.from(host(push = PushState.On), now).pushWanted)
        assertTrue(HostRow.from(host(push = PushState.Pending), now).pushWanted)
    }

    @Test
    fun alertSentencesNameTheHost() {
        assertTrue(alertText("Desk", HostAlert.KeyChanged).startsWith("The key of Desk changed."))
        assertEquals("Desk removed this phone. Pair again to connect.", alertText("Desk", HostAlert.Revoked))
        assertTrue(alertText("Desk", HostAlert.TicketExpiring(5u)).contains("expires soon"))
    }
}
