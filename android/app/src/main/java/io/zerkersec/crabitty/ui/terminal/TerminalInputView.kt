package io.zerkersec.crabitty.ui.terminal

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Bundle
import android.os.SystemClock
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.CursorAnchorInfo
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputMethodManager
import io.zerkersec.crabitty.brand.Brand
import io.zerkersec.crabitty.core.Point
import io.zerkersec.crabitty.core.Rect
import io.zerkersec.crabitty.core.SelectionHandle
import io.zerkersec.crabitty.core.SelectionInfo

/**
 * The terminal's input view (mobile.md 14.1): a transparent custom view over the
 * [TerminalSurfaceView], focusable in touch mode, owning the IME connection
 * ([TerminalInputConnection]), hardware keys, touches (through [GestureMachine]) and the
 * selection handles, which it draws at the positions the core reports (`on_selection`).
 * Coordinates are the surface's pixels: both views fill the same parent.
 */
class TerminalInputView(context: Context) : View(context) {
    var controller: TerminalController? = null

    private val density = resources.displayMetrics.density
    private val vc = ViewConfiguration.get(context)
    private val gestureConfig = GestureConfig(
        touchSlopPx = vc.scaledTouchSlop.toFloat(),
        longPressMs = ViewConfiguration.getLongPressTimeout().toLong(),
        doubleTapMs = ViewConfiguration.getDoubleTapTimeout().toLong(),
        doubleTapSlopPx = vc.scaledDoubleTapSlop.toFloat(),
        swipeMinPx = 48f * density,
        handleRadiusPx = 11f * density,
        handleHitPx = 28f * density,
    )
    private val gestures = GestureMachine(gestureConfig)
    private val longPress = Runnable { dispatch(gestures.timeout(SystemClock.uptimeMillis())) }
    private val imm: InputMethodManager? = context.getSystemService(InputMethodManager::class.java)

    private val handlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Brand.PALETTE_CRIMSON_BRIGHT.toInt()
        style = Paint.Style.FILL
    }
    private val stemPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Brand.PALETTE_CRIMSON_BRIGHT.toInt()
        strokeWidth = 2f * density
    }

    private var monitorCursor = false
    private var cursorRect: Rect? = null

    /** Read-only role (5.5): no IME, no keys. */
    var readOnly: Boolean = false
        set(value) {
            if (field == value) return
            field = value
            if (value) hideKeyboard()
            imm?.restartInput(this)
        }

    var selection: SelectionInfo? = null
        set(value) {
            field = value
            gestures.handles = value?.let { HandleAnchors(it.start, it.end) }
            invalidate()
        }

    init {
        isFocusable = true
        isFocusableInTouchMode = true
        setWillNotDraw(false)
        contentDescription = TerminalText.TERMINAL_LABEL
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_YES
        // Terminal input (passwords at prompts included) is never offered to autofill.
        importantForAutofill = IMPORTANT_FOR_AUTOFILL_NO
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        gestures.bounds = Point(w.toFloat(), h.toFloat())
        invalidate()
    }

    // ------------------------------------------------------------------ IME

    override fun onCheckIsTextEditor(): Boolean = !readOnly

    override fun onCreateInputConnection(outAttrs: EditorInfo): InputConnection? {
        if (readOnly) {
            outAttrs.inputType = EditorInfo.TYPE_NULL
            return null
        }
        TerminalInputConnection.configure(outAttrs)
        return TerminalInputConnection(this)
    }

    fun showKeyboard() {
        if (readOnly) return
        requestFocus()
        post { imm?.showSoftInput(this, InputMethodManager.SHOW_IMPLICIT) }
    }

    fun hideKeyboard() {
        imm?.hideSoftInputFromWindow(windowToken, 0)
    }

    /**
     * The window or this view got the focus back: put the soft keyboard back the way it was when
     * the user left ([TerminalController.keyboardOnReturn]). Android may otherwise show it on its
     * own for a focused editor. The wish is read now, before anything the system shows meanwhile
     * is reported, and applied once the focus change has settled.
     */
    private fun restoreKeyboard() {
        val want = controller?.keyboardOnReturn() ?: return
        post {
            if (!hasWindowFocus() || !isFocused) return@post
            if (want) showKeyboard() else hideKeyboard()
        }
    }

    override fun onWindowFocusChanged(hasWindowFocus: Boolean) {
        super.onWindowFocusChanged(hasWindowFocus)
        if (hasWindowFocus && isFocused) restoreKeyboard()
    }

    override fun onFocusChanged(gainFocus: Boolean, direction: Int, previouslyFocusedRect: android.graphics.Rect?) {
        super.onFocusChanged(gainFocus, direction, previouslyFocusedRect)
        if (gainFocus && hasWindowFocus()) restoreKeyboard()
    }

    fun restartInput() {
        imm?.restartInput(this)
    }

    internal fun requestCursorUpdates(mode: Int) {
        monitorCursor = mode and InputConnection.CURSOR_UPDATE_MONITOR != 0
        if (mode and InputConnection.CURSOR_UPDATE_IMMEDIATE != 0) sendCursor()
    }

    /** `on_cursor` (IME candidate placement). */
    fun setCursor(rect: Rect?) {
        cursorRect = rect
        if (monitorCursor) sendCursor()
    }

    private fun sendCursor() {
        val r = cursorRect ?: return
        val loc = IntArray(2)
        getLocationOnScreen(loc)
        val matrix = Matrix().apply { setTranslate(loc[0].toFloat(), loc[1].toFloat()) }
        val info = CursorAnchorInfo.Builder()
            .setMatrix(matrix)
            .setSelectionRange(0, 0)
            .setInsertionMarkerLocation(r.x, r.y, r.y + r.h, r.y + r.h, CursorAnchorInfo.FLAG_HAS_VISIBLE_REGION)
            .build()
        imm?.updateCursorAnchorInfo(this, info)
    }

    // ------------------------------------------------------------------ keys

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean =
        handleKey(event, release = false) || super.onKeyDown(keyCode, event)

    override fun onKeyUp(keyCode: Int, event: KeyEvent): Boolean =
        handleKey(event, release = true) || super.onKeyUp(keyCode, event)

    // ACTION_MULTIPLE (deprecated by the platform) is still sent by some keyboards with whole strings.
    @Suppress("DEPRECATION")
    override fun onKeyMultiple(keyCode: Int, repeatCount: Int, event: KeyEvent): Boolean {
        val chars = event.characters
        val c = controller
        if (keyCode == KeyEvent.KEYCODE_UNKNOWN && chars != null && c != null && !readOnly) {
            c.commitText(chars)
            return true
        }
        return super.onKeyMultiple(keyCode, repeatCount, event)
    }

    /** A key event the IME sent through `sendKeyEvent`. */
    @Suppress("DEPRECATION")
    internal fun softKeyEvent(event: KeyEvent) {
        when (event.action) {
            KeyEvent.ACTION_DOWN -> handleKey(event, release = false)
            KeyEvent.ACTION_UP -> handleKey(event, release = true)
            KeyEvent.ACTION_MULTIPLE -> event.characters?.let { controller?.commitText(it) }
        }
    }

    private fun handleKey(event: KeyEvent, release: Boolean): Boolean {
        val c = controller ?: return false
        if (readOnly) {
            return AndroidKeys.swallowedWhenViewOnly(event.keyCode, event.getUnicodeChar(AndroidKeys.charMeta(event.metaState)))
        }
        val keyCode = event.keyCode
        if (AndroidKeys.isModifierKey(keyCode)) return false
        val meta = event.metaState
        val ctrlShift = meta and KeyEvent.META_CTRL_ON != 0 && meta and KeyEvent.META_SHIFT_ON != 0
        if (ctrlShift && (keyCode == KeyEvent.KEYCODE_V || keyCode == KeyEvent.KEYCODE_C)) {
            // Ctrl+Shift+V pastes and Ctrl+Shift+C copies the selection (as terminals do on desktops).
            if (!release) {
                if (keyCode == KeyEvent.KEYCODE_V) c.paste(TerminalClipboard.readText(context)) else c.copySelection()
            }
            return true
        }
        val charMeta = AndroidKeys.charMeta(meta)
        val plain = event.getUnicodeChar(charMeta)
        var mods = meta
        var ch = plain
        val withAlt = event.getUnicodeChar(charMeta or (meta and KeyEvent.META_ALT_MASK))
        val altGr = AndroidKeys.altGrChar(meta, plain, withAlt)
        if (altGr != null) {
            ch = altGr
            mods = AndroidKeys.withoutAlt(meta)
        }
        val code = AndroidKeys.map(keyCode, ch) ?: return false
        val hardware = event.flags and KeyEvent.FLAG_SOFT_KEYBOARD == 0 &&
            event.deviceId != KeyCharacterMap.VIRTUAL_KEYBOARD
        return c.key(code, AndroidKeys.modifiers(mods), event.repeatCount > 0, release, hardware)
    }

    // ------------------------------------------------------------------ touch

    @SuppressLint("ClickableViewAccessibility") // taps call performClick below
    override fun onTouchEvent(ev: MotionEvent): Boolean {
        val t = ev.eventTime
        val out = when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                parent?.requestDisallowInterceptTouchEvent(true)
                gestures.down(ev.getPointerId(0), ev.x, ev.y, t)
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                val i = ev.actionIndex
                gestures.pointerDown(ev.getPointerId(i), ev.getX(i), ev.getY(i), t)
            }
            MotionEvent.ACTION_MOVE -> gestures.move(
                (0 until ev.pointerCount).map { ev.getPointerId(it) to Point(ev.getX(it), ev.getY(it)) },
                t,
            )
            MotionEvent.ACTION_POINTER_UP -> gestures.pointerUp(ev.getPointerId(ev.actionIndex), t)
            MotionEvent.ACTION_UP -> gestures.up(ev.getPointerId(0), ev.x, ev.y, t)
            MotionEvent.ACTION_CANCEL -> gestures.cancel()
            else -> emptyList()
        }
        scheduleLongPress()
        dispatch(out)
        return true
    }

    override fun performClick(): Boolean = super.performClick()

    /** Mouse wheels and touchpads: vertical scroll (positive axis = towards older output). */
    override fun onGenericMotionEvent(ev: MotionEvent): Boolean {
        if (ev.isFromSource(InputDevice.SOURCE_CLASS_POINTER) && ev.actionMasked == MotionEvent.ACTION_SCROLL) {
            val v = ev.getAxisValue(MotionEvent.AXIS_VSCROLL)
            if (v != 0f) {
                controller?.gesture(Gesture.Scroll(v * vc.scaledVerticalScrollFactor))
                return true
            }
        }
        return super.onGenericMotionEvent(ev)
    }

    private fun scheduleLongPress() {
        removeCallbacks(longPress)
        val deadline = gestures.longPressDeadline ?: return
        postDelayed(longPress, (deadline - SystemClock.uptimeMillis()).coerceAtLeast(0))
    }

    private fun dispatch(out: List<Gesture>) {
        val c = controller ?: return
        for (g in out) {
            if (g is Gesture.Tap) performClick()
            c.gesture(g)
        }
    }

    // ------------------------------------------------------------------ handles

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val sel = selection ?: return
        drawHandle(canvas, SelectionHandle.START, sel.start)
        drawHandle(canvas, SelectionHandle.END, sel.end)
    }

    private fun drawHandle(canvas: Canvas, handle: SelectionHandle, anchor: Point) {
        val centre = gestures.handleCentre(handle, anchor)
        canvas.drawLine(anchor.x, anchor.y, centre.x, centre.y, stemPaint)
        canvas.drawCircle(centre.x, centre.y, gestureConfig.handleRadiusPx, handlePaint)
    }

    // ------------------------------------------------------------------ accessibility (14.4)

    override fun onInitializeAccessibilityNodeInfo(info: AccessibilityNodeInfo) {
        super.onInitializeAccessibilityNodeInfo(info)
        info.text = controller?.visibleText().orEmpty()
        info.isEditable = !readOnly
        info.addAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK)
    }

    override fun performAccessibilityAction(action: Int, arguments: Bundle?): Boolean {
        if (action == AccessibilityNodeInfo.ACTION_CLICK) {
            controller?.accessibilityClick()
            return true
        }
        return super.performAccessibilityAction(action, arguments)
    }

    fun longPressFeedback() {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }

    fun bellFeedback() {
        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(longPress)
        super.onDetachedFromWindow()
    }
}
