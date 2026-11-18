package io.zerkersec.hermitty.ui.terminal

import android.view.KeyEvent
import android.view.inputmethod.BaseInputConnection
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.ExtractedText
import android.view.inputmethod.ExtractedTextRequest

/**
 * The IME connection of [TerminalInputView] (mobile.md 14.1). It keeps no editable text:
 * the terminal is the editor. Composing text goes to the core as marked text (`compose`),
 * committed text as `text`, deletions as `delete_backward`, key events as `key`.
 *
 * - `setComposingText` → `compose(preedit, cursor)`; `finishComposingText` commits the
 *   composing text (Android's meaning: it stays in the editor) and ends the composition.
 * - `commitText` ends the composition (`compose("", 0)`) and sends the text; it replaces
 *   any composing text, which the program never received.
 * - `deleteSurroundingText(before, after)` → `delete_backward(before)`, clamped; `after` is
 *   ignored (nothing exists after the terminal's cursor for the IME). While composing, the
 *   IME edits its own composing text through `setComposingText`, so deletions arrive here
 *   only for committed text.
 * - With the editable empty, IMEs send Backspace as a `KEYCODE_DEL` key event, which goes
 *   through [sendKeyEvent].
 */
internal class TerminalInputConnection(
    private val view: TerminalInputView,
) : BaseInputConnection(view, false) {
    private var composing = ""

    private val controller: TerminalController? get() = view.controller

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        val c = controller ?: return false
        composing = text?.toString().orEmpty()
        c.compose(composing, ImeMath.preeditCursor(composing, newCursorPosition))
        return true
    }

    override fun setComposingRegion(start: Int, end: Int): Boolean {
        // There is no committed text the IME could turn back into composing text.
        return true
    }

    override fun finishComposingText(): Boolean {
        val c = controller ?: return false
        if (composing.isNotEmpty()) {
            val text = composing
            composing = ""
            c.compose("", 0)
            c.commitText(text)
        }
        return true
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        val c = controller ?: return false
        if (composing.isNotEmpty()) {
            composing = ""
            c.compose("", 0)
        }
        val s = text?.toString().orEmpty()
        if (s.isNotEmpty()) c.commitText(s)
        return true
    }

    override fun deleteSurroundingText(beforeLength: Int, afterLength: Int): Boolean {
        val c = controller ?: return false
        c.deleteBackward(beforeLength)
        return true
    }

    override fun deleteSurroundingTextInCodePoints(beforeLength: Int, afterLength: Int): Boolean {
        val c = controller ?: return false
        // Code points, not UTF-16 units: the core counts characters either way for the
        // characters a terminal line holds; surrogate pairs count once here.
        c.deleteBackward(beforeLength)
        return true
    }

    override fun sendKeyEvent(event: KeyEvent): Boolean {
        view.softKeyEvent(event)
        return true
    }

    override fun performEditorAction(actionCode: Int): Boolean {
        // Some IMEs send Enter as an editor action instead of a key event.
        val c = controller ?: return false
        if (composing.isNotEmpty()) finishComposingText()
        c.commitText("\n")
        return true
    }

    override fun getTextBeforeCursor(length: Int, flags: Int): CharSequence = ""

    override fun getTextAfterCursor(length: Int, flags: Int): CharSequence = ""

    override fun getSelectedText(flags: Int): CharSequence? = null

    override fun getExtractedText(request: ExtractedTextRequest?, flags: Int): ExtractedText? = null

    override fun requestCursorUpdates(cursorUpdateMode: Int): Boolean {
        view.requestCursorUpdates(cursorUpdateMode)
        return true
    }

    override fun closeConnection() {
        if (composing.isNotEmpty()) {
            composing = ""
            controller?.compose("", 0)
        }
        super.closeConnection()
    }

    companion object {
        /** EditorInfo of 14.1: no suggestions, no learning, no extract or full-screen UI. */
        fun configure(outAttrs: EditorInfo) {
            outAttrs.inputType = EditorInfo.TYPE_CLASS_TEXT or
                EditorInfo.TYPE_TEXT_FLAG_NO_SUGGESTIONS or
                EditorInfo.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
            outAttrs.imeOptions = EditorInfo.IME_FLAG_NO_EXTRACT_UI or
                EditorInfo.IME_FLAG_NO_FULLSCREEN or
                EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING or
                EditorInfo.IME_ACTION_NONE
            outAttrs.initialSelStart = 0
            outAttrs.initialSelEnd = 0
        }
    }
}
