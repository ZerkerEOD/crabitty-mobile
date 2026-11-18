package io.zerkersec.hermitty.ui.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM unit test (src/test): the route table and the start and secure rules. */
class RouteTest {
    private val host = "0123456789abcdef0123456789abcdef"

    @Test
    fun patternsAreUnique() {
        val patterns = Route.all.map { it.pattern }
        assertEquals(patterns.size, patterns.toSet().size)
    }

    @Test
    fun builtPathsFillEveryArgument() {
        val built = listOf(
            Route.Sessions.of(host),
            Route.Sessions.of(host, "build logs"),
            Route.Terminal.of(host, "ab12"),
            Route.TerminalNew.of(host, null),
            Route.TerminalNew.of(host, "build logs"),
            Route.Agents.of(host),
        )
        built.forEach { assertTrue(it, !it.contains('{')) }
    }

    @Test
    fun builtPathsMatchTheirPatterns() {
        assertEquals("hosts/$host/sessions", Route.Sessions.of(host))
        assertEquals("hosts/$host/sessions/ab12", Route.Terminal.of(host, "ab12"))
        assertEquals("hosts/$host/agents", Route.Agents.of(host))
        assertEquals("hosts/$host/new-session", Route.TerminalNew.of(host, null))
        assertEquals("hosts/$host/new-session", Route.TerminalNew.of(host, "  "))
    }

    @Test
    fun sessionNamesAreEncoded() {
        assertEquals("hosts/$host/new-session?name=build%20logs%2F1", Route.TerminalNew.of(host, "build logs/1"))
    }

    @Test
    fun reopenGoesThroughTheSessionListToTheTerminal() {
        assertEquals(
            listOf("hosts/$host/sessions", "hosts/$host/sessions/3"),
            Route.reopen(host, "3"),
        )
    }

    @Test
    fun splashOnlyUntilSeen() {
        assertEquals(Route.Splash, Route.start(splashSeen = false))
        assertEquals(Route.Hosts, Route.start(splashSeen = true))
    }
}
