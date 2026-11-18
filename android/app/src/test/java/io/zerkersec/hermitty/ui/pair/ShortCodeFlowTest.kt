package io.zerkersec.hermitty.ui.pair

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM test of the short-code flow (mobile.md 5.3 item 3, 15.2 P8): the proof is sent only after
 * "Same", never after "Different", and typing mistakes never reach the network.
 */
class ShortCodeFlowTest {
    private val core = FakeCore()
    private val flow = ShortCodeFlow(core)
    private val code = "04106-16SW3-KYXXF-W0C51-260Z4-RPK8E-T2Y"

    @Test
    fun checkShowsTheFingerprintAndSendsNothing() = runBlocking {
        flow.check("192.0.2.1:7300", code.lowercase().replace("-", ""))
        assertEquals(ShortState.Compare(core.found), flow.state.value)
        // The canonical code went to the core; no confirm yet.
        assertEquals(listOf("check 192.0.2.1:7300 $code"), core.calls)
    }

    @Test
    fun sameSendsTheProofWithTheKeyFound() = runBlocking {
        flow.check("192.0.2.1:7300", code)
        flow.same()
        assertEquals(ShortState.Paired(PairedHost(core.found.keyId, "desk")), flow.state.value)
        assertEquals("confirm 192.0.2.1:7300 $code ${core.found.keyId}", core.calls.last())
    }

    @Test
    fun differentStopsWithNothingSent() = runBlocking {
        flow.check("192.0.2.1:7300", code)
        flow.different()
        assertEquals(ShortState.Stopped, flow.state.value)
        flow.same() // too late: nothing happens
        assertEquals(ShortState.Stopped, flow.state.value)
        assertTrue(core.calls.none { it.startsWith("confirm") })
    }

    @Test
    fun typingMistakesStayLocal() = runBlocking {
        flow.check("192.0.2.1", code.dropLast(1) + "0")
        val s = flow.state.value as ShortState.Entry
        assertNotNull(s.addressError)
        assertNotNull(s.codeError)
        assertTrue(core.calls.isEmpty())
        flow.typing()
        assertEquals(ShortState.Entry(), flow.state.value)
    }

    @Test
    fun failuresShowTheCoresSentence() = runBlocking {
        core.failNext = "Host unreachable."
        flow.check("192.0.2.1:7300", code)
        assertEquals(ShortState.Failed("Host unreachable.", found = null), flow.state.value)
        flow.edit()
        flow.check("192.0.2.1:7300", code)
        core.failNext = "The host refused the pairing."
        flow.same()
        assertEquals(ShortState.Failed("The host refused the pairing.", found = core.found), flow.state.value)
        // The code was forgotten: "Same" cannot resend it.
        flow.same()
        assertEquals(1, core.calls.count { it.startsWith("confirm") })
    }

    @Test
    fun theCodeStaysOutOfStates() = runBlocking {
        flow.check("192.0.2.1:7300", code)
        assertFalse(flow.state.value.toString().contains(code))
    }
}
