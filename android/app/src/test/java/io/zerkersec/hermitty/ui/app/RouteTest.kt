package io.zerkersec.hermitty.ui.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM unit test (src/test): the route table is consistent. Runs once O6 is met. */
class RouteTest {
    @Test
    fun patternsAreUnique() {
        val patterns = Route.all.map { it.pattern }
        assertEquals(patterns.size, patterns.toSet().size)
    }

    @Test
    fun builtPathsFillEveryArgument() {
        val host = "0123456789abcdef0123456789abcdef"
        val built = listOf(Route.Sessions.of(host), Route.Terminal.of(host, "ab12"), Route.Agents.of(host))
        built.forEach { assertTrue(it, !it.contains('{')) }
    }
}
