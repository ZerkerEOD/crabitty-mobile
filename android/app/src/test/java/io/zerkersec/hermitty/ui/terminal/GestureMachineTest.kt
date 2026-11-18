package io.zerkersec.hermitty.ui.terminal

import io.zerkersec.hermitty.core.Point
import io.zerkersec.hermitty.core.SelectionHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The touch state machine of the terminal (mobile.md 5.5 gestures). */
class GestureMachineTest {
    private val config = GestureConfig(
        touchSlopPx = 10f,
        longPressMs = 500,
        doubleTapMs = 300,
        doubleTapSlopPx = 50f,
        swipeMinPx = 100f,
        handleRadiusPx = 20f,
        handleHitPx = 30f,
    )
    private val m = GestureMachine(config)

    private fun p(x: Float, y: Float) = Point(x, y)

    @Test
    fun tapOnLift() {
        assertTrue(m.down(0, 100f, 100f, 0).isEmpty())
        assertEquals(listOf(Gesture.Tap(p(100f, 100f))), m.up(0, 102f, 101f, 80))
    }

    @Test
    fun secondQuickTapIsADoubleTap() {
        m.down(0, 100f, 100f, 0)
        assertEquals(listOf(Gesture.Tap(p(100f, 100f))), m.up(0, 100f, 100f, 50))
        m.down(0, 110f, 105f, 200)
        assertEquals(listOf(Gesture.DoubleTap(p(110f, 105f))), m.up(0, 110f, 105f, 250))
        // A third tap starts again.
        m.down(0, 110f, 105f, 300)
        assertEquals(listOf(Gesture.Tap(p(110f, 105f))), m.up(0, 110f, 105f, 350))
    }

    @Test
    fun slowOrDistantSecondTapIsATap() {
        m.down(0, 100f, 100f, 0)
        m.up(0, 100f, 100f, 50)
        m.down(0, 100f, 100f, 400)
        assertEquals(listOf(Gesture.Tap(p(100f, 100f))), m.up(0, 100f, 100f, 420))
        m.down(0, 300f, 100f, 450)
        assertEquals(listOf(Gesture.Tap(p(300f, 100f))), m.up(0, 300f, 100f, 470))
    }

    @Test
    fun stillFingerBecomesALongPressAtTheDeadline() {
        m.down(0, 50f, 60f, 1000)
        assertEquals(1500L, m.longPressDeadline)
        assertTrue(m.timeout(1499).isEmpty())
        assertEquals(listOf(Gesture.LongPress(p(50f, 60f))), m.timeout(1500))
        assertNull(m.longPressDeadline)
        // The same finger now drags the end handle.
        assertEquals(
            listOf(Gesture.DragHandle(SelectionHandle.END, p(80f, 90f))),
            m.move(listOf(0 to p(80f, 90f)), 1600),
        )
        assertEquals(listOf(Gesture.DragEnd), m.up(0, 80f, 90f, 1700))
    }

    @Test
    fun liftAfterTheDeadlineWithoutTimerIsALongPress() {
        m.down(0, 50f, 60f, 0)
        assertEquals(listOf(Gesture.LongPress(p(50f, 60f))), m.up(0, 50f, 60f, 600))
    }

    @Test
    fun dragPastSlopScrollsAndCancelsTheLongPress() {
        m.down(0, 100f, 100f, 0)
        assertTrue(m.move(listOf(0 to p(100f, 105f)), 10).isEmpty()) // within slop
        assertEquals(listOf(Gesture.Scroll(20f)), m.move(listOf(0 to p(100f, 120f)), 20))
        assertNull(m.longPressDeadline)
        assertEquals(listOf(Gesture.Scroll(-30f)), m.move(listOf(0 to p(100f, 90f)), 30))
        assertTrue(m.timeout(10_000).isEmpty())
        assertTrue(m.up(0, 100f, 90f, 40).isEmpty()) // no tap after a scroll
    }

    @Test
    fun pinchReportsTheDistanceRatio() {
        m.down(0, 100f, 100f, 0)
        m.pointerDown(1, 200f, 100f, 5)
        assertNull(m.longPressDeadline)
        val out = m.move(listOf(0 to p(50f, 100f), 1 to p(250f, 100f)), 10)
        assertEquals(listOf(Gesture.PinchStart, Gesture.Pinch(2f)), out)
        assertEquals(listOf(Gesture.Pinch(1.5f)), m.move(listOf(0 to p(75f, 100f), 1 to p(225f, 100f)), 20))
        assertEquals(listOf(Gesture.PinchEnd), m.pointerUp(1, 30))
        assertTrue(m.up(0, 75f, 100f, 40).isEmpty())
    }

    @Test
    fun twoFingerSwipeLeftIsForward() {
        m.down(0, 300f, 100f, 0)
        m.pointerDown(1, 300f, 200f, 5)
        assertTrue(m.move(listOf(0 to p(250f, 100f), 1 to p(250f, 200f)), 10).isEmpty())
        assertEquals(listOf(Gesture.Swipe(forward = true)), m.move(listOf(0 to p(180f, 100f), 1 to p(180f, 200f)), 20))
        // Reported once per gesture.
        assertTrue(m.move(listOf(0 to p(50f, 100f), 1 to p(50f, 200f)), 30).isEmpty())
        assertTrue(m.pointerUp(1, 40).isEmpty())
        assertTrue(m.up(0, 50f, 100f, 50).isEmpty())
    }

    @Test
    fun twoFingerSwipeRightIsBackward() {
        m.down(0, 100f, 100f, 0)
        m.pointerDown(1, 100f, 200f, 5)
        assertEquals(listOf(Gesture.Swipe(forward = false)), m.move(listOf(0 to p(220f, 100f), 1 to p(220f, 200f)), 20))
    }

    @Test
    fun touchOnAHandleDragsIt() {
        m.handles = HandleAnchors(start = p(100f, 100f), end = p(300f, 140f))
        // The end handle's centre hangs 20 px below its anchor (the bottom of the last cell).
        m.down(0, 305f, 162f, 0)
        assertNull(m.longPressDeadline)
        assertEquals(
            listOf(Gesture.DragHandle(SelectionHandle.END, p(340f, 150f))),
            m.move(listOf(0 to p(345f, 172f)), 10),
        )
        assertEquals(listOf(Gesture.DragEnd), m.up(0, 345f, 172f, 20))

        // The start handle's centre hangs 20 px above its anchor (the top of the first cell).
        m.down(0, 95f, 82f, 100)
        assertEquals(
            listOf(Gesture.DragHandle(SelectionHandle.START, p(90f, 100f))),
            m.move(listOf(0 to p(85f, 82f)), 110),
        )
        assertEquals(listOf(Gesture.DragEnd), m.up(0, 85f, 82f, 120))

        // Below the start anchor is the selected text, not a handle.
        m.down(0, 100f, 118f, 200)
        assertNotNull(m.longPressDeadline)
    }

    @Test
    fun handlesStayInsideTheView() {
        m.bounds = p(400f, 300f)
        // Column 0 of the first row: the start handle would hang off the left and top edges.
        assertEquals(p(20f, 20f), m.handleCentre(SelectionHandle.START, p(0f, 0f)))
        // The last column of the last row: the end handle would hang off the right and bottom.
        assertEquals(p(380f, 280f), m.handleCentre(SelectionHandle.END, p(400f, 300f)))
        // Away from the edges nothing moves.
        assertEquals(p(100f, 80f), m.handleCentre(SelectionHandle.START, p(100f, 100f)))
        assertEquals(p(300f, 160f), m.handleCentre(SelectionHandle.END, p(300f, 140f)))
        // A clamped handle is still grabbed where it is drawn, and drags its anchor.
        m.handles = HandleAnchors(start = p(0f, 0f), end = p(400f, 300f))
        m.down(0, 22f, 22f, 0)
        assertEquals(
            listOf(Gesture.DragHandle(SelectionHandle.START, p(18f, 18f))),
            m.move(listOf(0 to p(40f, 40f)), 10),
        )
    }

    @Test
    fun touchAwayFromHandlesIsAnOrdinaryTap() {
        m.handles = HandleAnchors(start = p(100f, 100f), end = p(300f, 140f))
        m.down(0, 500f, 500f, 0)
        assertNotNull(m.longPressDeadline)
        assertEquals(listOf(Gesture.Tap(p(500f, 500f))), m.up(0, 500f, 500f, 10))
    }

    @Test
    fun cancelEndsAPinchAndResets() {
        m.down(0, 100f, 100f, 0)
        m.pointerDown(1, 200f, 100f, 5)
        m.move(listOf(0 to p(0f, 100f), 1 to p(300f, 100f)), 10)
        assertEquals(listOf(Gesture.PinchEnd), m.cancel())
        m.down(0, 10f, 10f, 100)
        assertEquals(listOf(Gesture.Tap(p(10f, 10f))), m.up(0, 10f, 10f, 110))
    }
}
