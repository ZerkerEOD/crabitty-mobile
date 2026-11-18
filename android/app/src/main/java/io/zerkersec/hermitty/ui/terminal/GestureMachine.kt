package io.zerkersec.hermitty.ui.terminal

import io.zerkersec.hermitty.core.Point
import io.zerkersec.hermitty.core.SelectionHandle
import kotlin.math.abs
import kotlin.math.hypot

/**
 * Thresholds of [GestureMachine], in surface pixels and milliseconds. The view fills them
 * from `ViewConfiguration` and the display density.
 */
data class GestureConfig(
    val touchSlopPx: Float,
    val longPressMs: Long,
    val doubleTapMs: Long,
    val doubleTapSlopPx: Float,
    val swipeMinPx: Float,
    /**
     * Radius of a drawn selection handle; its centre sits this far outside the anchor (above
     * the start anchor, below the end anchor: [GestureMachine.handleCentre]).
     */
    val handleRadiusPx: Float,
    /** A touch this close to a handle's centre grabs it. */
    val handleHitPx: Float,
    /** Relative change of the finger distance that makes a two-finger gesture a pinch. */
    val pinchThreshold: Float = 0.08f,
)

/** What a sequence of touches means (mobile.md 5.5 gestures). */
sealed interface Gesture {
    data class Tap(val at: Point) : Gesture
    data class DoubleTap(val at: Point) : Gesture
    data class LongPress(val at: Point) : Gesture

    /** One-finger vertical drag; positive moves towards older output (the finger moves down). */
    data class Scroll(val pixels: Float) : Gesture
    data object PinchStart : Gesture

    /** Finger distance relative to the start of the pinch. */
    data class Pinch(val scale: Float) : Gesture
    data object PinchEnd : Gesture

    /** Two-finger horizontal swipe; forward when the fingers move left (next pane). */
    data class Swipe(val forward: Boolean) : Gesture

    /** A selection handle follows the finger; `to` is where the handle's anchor should be. */
    data class DragHandle(val handle: SelectionHandle, val to: Point) : Gesture
    data object DragEnd : Gesture
}

/**
 * Where the selection handles are anchored (from `on_selection`), or none: [start] is the left
 * edge and top of the first selected cell, [end] the right edge and bottom of the last one
 * (surface pixels, mobile.md 11.2).
 */
data class HandleAnchors(val start: Point, val end: Point)

/**
 * The terminal's touch state machine. Pure: no Android types, times are given by the caller
 * (`MotionEvent.getEventTime`, uptime milliseconds). The view feeds every pointer change and,
 * for long presses, calls [timeout] at [longPressDeadline].
 *
 * Decisions (our choice where 5.5 is silent): a tap is reported at once on lift (no wait for
 * a possible second tap), and a double tap is reported in addition on the second lift; after
 * a long press the same finger drags the end handle; one finger moving past the touch slop
 * scrolls (vertical component only).
 */
class GestureMachine(private val config: GestureConfig) {
    private sealed interface S {
        data object Idle : S
        data class Pressed(val id: Int, val down: Point, val downT: Long) : S
        data class Scrolling(val id: Int, var lastY: Float) : S
        data class LongPressed(val id: Int) : S
        data class HandleDrag(val id: Int, val handle: SelectionHandle, val anchor: Point, val down: Point) : S
        data class Multi(val startSpan: Float, val startCentre: Point, var mode: MultiMode) : S
        data object Ignoring : S
    }

    private enum class MultiMode { UNDECIDED, PINCH, SWIPED }

    private var s: S = S.Idle
    private val pointers = LinkedHashMap<Int, Point>()
    private var lastTapUp: Pair<Point, Long>? = null

    /** Set by the owner when a selection exists, so a touch on a handle drags it. */
    var handles: HandleAnchors? = null

    /**
     * The view's size in surface pixels (width, height), set by the owner on layout; handles are
     * kept inside it ([handleCentre]). Null: not laid out yet, no clamping.
     */
    var bounds: Point? = null

    /** When a still finger becomes a long press; null when no long press is pending. */
    var longPressDeadline: Long? = null
        private set

    /**
     * Where a handle is drawn and grabbed: the start handle hangs above its anchor (the top of
     * the first cell), the end handle below its anchor (the bottom of the last cell), so
     * neither covers the selected text. A handle at an edge (column 0, the last column, the
     * first or last row) is moved inward so that all of it stays inside [bounds].
     */
    fun handleCentre(handle: SelectionHandle, anchor: Point): Point {
        val r = config.handleRadiusPx
        val c = when (handle) {
            SelectionHandle.START -> Point(anchor.x, anchor.y - r)
            SelectionHandle.END -> Point(anchor.x, anchor.y + r)
        }
        val b = bounds ?: return c
        return Point(clampInside(c.x, r, b.x), clampInside(c.y, r, b.y))
    }

    fun down(id: Int, x: Float, y: Float, t: Long): List<Gesture> {
        pointers.clear()
        val p = Point(x, y)
        pointers[id] = p
        longPressDeadline = null
        val grabbed = handles?.let { h -> grab(h, p) }
        s = if (grabbed != null) {
            S.HandleDrag(id, grabbed.first, grabbed.second, p)
        } else {
            longPressDeadline = t + config.longPressMs
            S.Pressed(id, p, t)
        }
        return emptyList()
    }

    fun pointerDown(id: Int, x: Float, y: Float, t: Long): List<Gesture> {
        pointers[id] = Point(x, y)
        val cur = s
        if ((cur is S.Pressed || cur is S.Scrolling) && pointers.size == 2) {
            longPressDeadline = null
            val (a, b) = firstTwo()
            s = S.Multi(span(a, b), centre(a, b), MultiMode.UNDECIDED)
        }
        return emptyList()
    }

    /** Every pointer's current position (one call per ACTION_MOVE). */
    fun move(points: List<Pair<Int, Point>>, t: Long): List<Gesture> {
        for ((id, p) in points) if (pointers.containsKey(id)) pointers[id] = p
        val out = ArrayList<Gesture>()
        out += timeout(t)
        when (val cur = s) {
            is S.Pressed -> {
                val p = pointers[cur.id] ?: return out
                if (hypot(p.x - cur.down.x, p.y - cur.down.y) > config.touchSlopPx) {
                    longPressDeadline = null
                    s = S.Scrolling(cur.id, p.y)
                    val dy = p.y - cur.down.y
                    if (dy != 0f) out += Gesture.Scroll(dy)
                }
            }
            is S.Scrolling -> {
                val p = pointers[cur.id] ?: return out
                val dy = p.y - cur.lastY
                if (dy != 0f) {
                    cur.lastY = p.y
                    out += Gesture.Scroll(dy)
                }
            }
            is S.LongPressed -> pointers[cur.id]?.let { out += Gesture.DragHandle(SelectionHandle.END, it) }
            is S.HandleDrag -> pointers[cur.id]?.let {
                out += Gesture.DragHandle(cur.handle, Point(cur.anchor.x + it.x - cur.down.x, cur.anchor.y + it.y - cur.down.y))
            }
            is S.Multi -> if (pointers.size >= 2) out += multiMove(cur)
            S.Idle, S.Ignoring -> Unit
        }
        return out
    }

    fun pointerUp(id: Int, t: Long): List<Gesture> {
        val out = ArrayList<Gesture>()
        when (val cur = s) {
            is S.Multi -> {
                if (cur.mode == MultiMode.PINCH) out += Gesture.PinchEnd
                s = S.Ignoring
            }
            is S.LongPressed -> if (cur.id == id) {
                out += Gesture.DragEnd
                s = S.Ignoring
            }
            is S.HandleDrag -> if (cur.id == id) {
                out += Gesture.DragEnd
                s = S.Ignoring
            }
            is S.Pressed, is S.Scrolling -> s = S.Ignoring
            S.Idle, S.Ignoring -> Unit
        }
        pointers.remove(id)
        longPressDeadline = null
        return out
    }

    /** The last finger lifted. */
    fun up(id: Int, x: Float, y: Float, t: Long): List<Gesture> {
        pointers[id] = Point(x, y)
        val out = ArrayList<Gesture>()
        when (val cur = s) {
            is S.Pressed -> {
                val deadline = longPressDeadline
                if (deadline != null && t >= deadline) {
                    out += Gesture.LongPress(cur.down)
                    lastTapUp = null
                } else {
                    out += tapAt(cur.down, cur.downT, t)
                }
            }
            is S.LongPressed, is S.HandleDrag -> out += Gesture.DragEnd
            is S.Multi -> if (cur.mode == MultiMode.PINCH) out += Gesture.PinchEnd
            is S.Scrolling, S.Idle, S.Ignoring -> Unit
        }
        reset()
        return out
    }

    fun cancel(): List<Gesture> {
        val out = ArrayList<Gesture>()
        when (val cur = s) {
            is S.Multi -> if (cur.mode == MultiMode.PINCH) out += Gesture.PinchEnd
            is S.LongPressed, is S.HandleDrag -> out += Gesture.DragEnd
            else -> Unit
        }
        reset()
        return out
    }

    /** Called at [longPressDeadline] (and on every move): a still finger becomes a long press. */
    fun timeout(t: Long): List<Gesture> {
        val cur = s
        val deadline = longPressDeadline
        if (cur is S.Pressed && deadline != null && t >= deadline) {
            longPressDeadline = null
            lastTapUp = null
            s = S.LongPressed(cur.id)
            return listOf(Gesture.LongPress(cur.down))
        }
        return emptyList()
    }

    private fun reset() {
        s = S.Idle
        pointers.clear()
        longPressDeadline = null
    }

    private fun tapAt(at: Point, downT: Long, upT: Long): Gesture {
        val last = lastTapUp
        if (last != null && downT - last.second <= config.doubleTapMs &&
            hypot(at.x - last.first.x, at.y - last.first.y) <= config.doubleTapSlopPx
        ) {
            lastTapUp = null
            return Gesture.DoubleTap(at)
        }
        lastTapUp = at to upT
        return Gesture.Tap(at)
    }

    private fun grab(h: HandleAnchors, p: Point): Pair<SelectionHandle, Point>? {
        val ds = dist(handleCentre(SelectionHandle.START, h.start), p)
        val de = dist(handleCentre(SelectionHandle.END, h.end), p)
        val best = if (de <= ds) SelectionHandle.END to h.end else SelectionHandle.START to h.start
        return if (minOf(ds, de) <= config.handleHitPx) best else null
    }

    private fun multiMove(m: S.Multi): List<Gesture> {
        val (a, b) = firstTwo()
        val ratio = if (m.startSpan > 1f) span(a, b) / m.startSpan else 1f
        val c = centre(a, b)
        val dx = c.x - m.startCentre.x
        val dy = c.y - m.startCentre.y
        return when (m.mode) {
            MultiMode.UNDECIDED -> when {
                abs(ratio - 1f) >= config.pinchThreshold -> {
                    m.mode = MultiMode.PINCH
                    listOf(Gesture.PinchStart, Gesture.Pinch(ratio))
                }
                abs(dx) >= config.swipeMinPx && abs(dx) > 2 * abs(dy) -> {
                    m.mode = MultiMode.SWIPED
                    listOf(Gesture.Swipe(forward = dx < 0))
                }
                else -> emptyList()
            }
            MultiMode.PINCH -> listOf(Gesture.Pinch(ratio))
            MultiMode.SWIPED -> emptyList()
        }
    }

    private fun firstTwo(): Pair<Point, Point> {
        val it = pointers.values.iterator()
        return it.next() to it.next()
    }

    private companion object {
        /** [v] moved into `r..size - r`; a view smaller than the handle centres it. */
        fun clampInside(v: Float, r: Float, size: Float): Float =
            if (size < 2 * r) size / 2 else v.coerceIn(r, size - r)

        fun dist(a: Point, b: Point) = hypot(a.x - b.x, a.y - b.y)
        fun span(a: Point, b: Point) = dist(a, b)
        fun centre(a: Point, b: Point) = Point((a.x + b.x) / 2f, (a.y + b.y) / 2f)
    }
}
