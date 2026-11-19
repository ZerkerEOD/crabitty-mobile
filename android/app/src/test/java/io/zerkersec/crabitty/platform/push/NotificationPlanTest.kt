package io.zerkersec.crabitty.platform.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Notification content, channels, lock-screen rules and deep links (mobile.md 5.7, 8.3, 15.2 P5). */
class NotificationPlanTest {
    private val host = "0123456789abcdef0123456789abcdef"
    private val texts = PushTexts(publicTitle = "Activity on a host", genericHeadline = "Host event")

    private fun content(kind: String = "command.finished", session: String? = "build", collapse: String? = null) =
        PushContent(
            host = host,
            hostName = "workstation",
            kind = kind,
            headline = "Command finished",
            session = session,
            title = "make release",
            atMs = 1_700_000_000_000,
            eventId = "ev1",
            collapse = collapse,
        )

    @Test
    fun channels() {
        assertEquals(PushChannel.ALERTS, NotificationPlan.channelFor("host.unreachable"))
        assertEquals(PushChannel.ALERTS, NotificationPlan.channelFor("transport.lost"))
        assertEquals(PushChannel.ALERTS, NotificationPlan.channelFor("plugin:agents/permission"))
        assertEquals(PushChannel.ACTIVITY, NotificationPlan.channelFor("plugin:agents/waiting"))
        assertEquals(PushChannel.ACTIVITY, NotificationPlan.channelFor("command.finished"))
        assertEquals(PushChannel.ACTIVITY, NotificationPlan.channelFor("session.exited"))
    }

    @Test
    fun contentAndLockScreen() {
        val p = NotificationPlan.of(content(), texts, detailsOnLockScreen = false)
        assertEquals("Command finished", p.title)
        assertEquals("workstation · build", p.text)
        assertEquals("make release", p.bigText)
        assertEquals("Activity on a host", p.publicTitle)
        assertFalse(p.detailsOnLockScreen)
        assertEquals(1_700_000_000_000, p.whenMs)
        assertTrue(NotificationPlan.of(content(), texts, detailsOnLockScreen = true).detailsOnLockScreen)
    }

    @Test
    fun tagsCollapse() {
        assertEquals("c:abcd", NotificationPlan.of(content(collapse = "abcd"), texts, false).tag)
        assertEquals("e:ev1", NotificationPlan.of(content(), texts, false).tag)
    }

    @Test
    fun deepLinks() {
        val session = NotificationPlan.of(content(), texts, false).target!!
        assertEquals(DeepLinkTarget(host, "build", agents = false), session)
        val agents = NotificationPlan.of(content(kind = "plugin:agents/permission", session = null), texts, false).target!!
        assertTrue(agents.agents)
        assertTrue(agents.permission)
        val waiting = NotificationPlan.of(content(kind = "plugin:agents/waiting", session = null), texts, false).target!!
        assertTrue(waiting.agents)
        assertFalse(waiting.permission)
        assertNull(NotificationPlan.placeholder(texts, 5).target)
    }

    @Test
    fun textIsOneBoundedLine() {
        val c = content().copy(headline = "a\nb\u0007c", title = "x".repeat(500), hostName = "", session = null)
        val p = NotificationPlan.of(c, texts, false)
        assertEquals("a b c", p.title)
        assertEquals(200, p.bigText!!.length)
        assertEquals("", p.text)
        assertEquals("Host event", NotificationPlan.of(content().copy(headline = " "), texts, false).title)
    }

    @Test
    fun extrasAreValidated() {
        assertNull(DeepLinkTarget.fromExtras(null, null, false))
        assertNull(DeepLinkTarget.fromExtras("0123456789ABCDEF0123456789ABCDEF", null, false))
        assertNull(DeepLinkTarget.fromExtras("../settings", null, false))
        assertNull(DeepLinkTarget.fromExtras(host + "0", null, false))
        assertEquals(DeepLinkTarget(host, null, false), DeepLinkTarget.fromExtras(host, "bad\nname", false))
        assertEquals(DeepLinkTarget(host, null, false), DeepLinkTarget.fromExtras(host, "x".repeat(257), false))
        assertEquals(DeepLinkTarget(host, "ok", true), DeepLinkTarget.fromExtras(host, "ok", true))
    }

    @Test
    fun placeholderUsesTheFixedText() {
        val p = NotificationPlan.placeholder(texts, 42)
        assertEquals("Activity on a host", p.title)
        assertEquals(PushChannel.ACTIVITY, p.channel)
        assertFalse(p.detailsOnLockScreen)
    }
}
