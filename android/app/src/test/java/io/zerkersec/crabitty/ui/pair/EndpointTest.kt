package io.zerkersec.crabitty.ui.pair

import org.junit.Assert.assertEquals
import org.junit.Test

/** JVM test of the address check for the short code (mobile.md 5.3 item 3, 7.2). */
class EndpointTest {
    private fun ok(s: String) = (Endpoint.check(s) as Endpoint.Result.Ok).endpoint
    private fun bad(s: String) = (Endpoint.check(s) as Endpoint.Result.Bad).problem

    @Test
    fun acceptedForms() {
        assertEquals("192.168.1.20:7300", ok(" 192.168.1.20:7300 "))
        assertEquals("[fd00::1]:7300", ok("[fd00::1]:7300"))
        assertEquals("desk.tailnet.example:7300", ok("desk.tailnet.example:7300"))
        assertEquals("desk:1", ok("desk:1"))
        assertEquals("desk:65535", ok("desk:65535"))
    }

    @Test
    fun refusals() {
        assertEquals(Endpoint.Problem.EMPTY, bad("  "))
        assertEquals(Endpoint.Problem.NO_PORT, bad("192.168.1.20"))
        assertEquals(Endpoint.Problem.NO_PORT, bad("desk.example"))
        assertEquals(Endpoint.Problem.NO_PORT, bad("fd00::1"))
        assertEquals(Endpoint.Problem.NO_PORT, bad("[fd00::1]"))
        assertEquals(Endpoint.Problem.BAD_PORT, bad("desk:0"))
        assertEquals(Endpoint.Problem.BAD_PORT, bad("desk:65536"))
        assertEquals(Endpoint.Problem.BAD_PORT, bad("desk:"))
        assertEquals(Endpoint.Problem.BAD_PORT, bad("desk:http"))
        assertEquals(Endpoint.Problem.BAD_HOST, bad("256.1.1.1:7300"))
        assertEquals(Endpoint.Problem.BAD_HOST, bad("-desk:7300"))
        assertEquals(Endpoint.Problem.BAD_HOST, bad("de sk:7300"))
        assertEquals(Endpoint.Problem.BAD_HOST, bad("[zz::1]:7300"))
        assertEquals(Endpoint.Problem.BAD_HOST, bad("[fd00::1]7300"))
        assertEquals(Endpoint.Problem.BAD_HOST, bad("https://desk:7300"))
    }
}
