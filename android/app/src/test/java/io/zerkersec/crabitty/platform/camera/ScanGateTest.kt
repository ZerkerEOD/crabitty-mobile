package io.zerkersec.crabitty.platform.camera

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM test: one event per scanned code (mobile.md 5.3 item 1). */
class ScanGateTest {
    @Test
    fun firstTextPassesThenTheGateCloses() {
        val gate = ScanGate(repeatAfterMs = 1_000)
        assertTrue(gate.offer("code-a", 0))
        assertFalse(gate.offer("code-a", 10))
        assertFalse(gate.offer("code-b", 20))
    }

    @Test
    fun theSameCodeStaysQuietWhileInViewAfterResume() {
        val gate = ScanGate(repeatAfterMs = 1_000)
        assertTrue(gate.offer("code-a", 0))
        gate.resume(500)
        // Still in view: every frame refreshes the quiet period.
        assertFalse(gate.offer("code-a", 1_200))
        assertFalse(gate.offer("code-a", 2_100))
        // Out of view for longer than the period: passes again.
        assertTrue(gate.offer("code-a", 3_200))
    }

    @Test
    fun anotherCodePassesAtOnceAfterResume() {
        val gate = ScanGate(repeatAfterMs = 1_000)
        assertTrue(gate.offer("code-a", 0))
        gate.resume(10)
        assertTrue(gate.offer("code-b", 20))
    }

    @Test
    fun blankAndHugeTextsAreIgnored() {
        val gate = ScanGate()
        assertFalse(gate.offer("   ", 0))
        assertFalse(gate.offer("x".repeat(ScanGate.MAX_TEXT + 1), 0))
        assertTrue(gate.offer(" code ", 0))
    }

    @Test
    fun clearForgetsTheLastText() {
        val gate = ScanGate(repeatAfterMs = 10_000)
        assertTrue(gate.offer("code-a", 0))
        gate.clear()
        assertTrue(gate.offer("code-a", 1))
    }
}
