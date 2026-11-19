package io.zerkersec.crabitty.ui.terminal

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
 *   composing text (Android's meaning: it stays in the editor) through `text` first and then
 *   ends the composition with `compose("", 0)` (the core drops the text when ended first).
 * - `commitText` sends the text and then ends the composition; the text replaces any
 *   composing text, which the program never received. The order lives in [ImeComposition].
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
    private val controller: TerminalController? get() = view.controller

    private val composition = ImeComposition(
        compose = { preedit, cursor -> controller?.compose(preedit, cursor) },
        commit = { text -> controller?.commitText(text) },
    )

    override fun setComposingText(text: CharSequence?, newCursorPosition: Int): Boolean {
        if (controller == null) return false
        composition.set(text?.toString().orEmpty(), newCursorPosition)
        return true
    }

    override fun setComposingRegion(start: Int, end: Int): Boolean {
        // There is no committed text the IME could turn back into composing text.
        return true
    }

    override fun finishComposingText(): Boolean {
        if (controller == null) return false
        composition.finish()
        return true
    }

    override fun commitText(text: CharSequence?, newCursorPosition: Int): Boolean {
        if (controller == null) return false
        composition.commitReplacing(text?.toString().orEmpty())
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
        composition.finish()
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
        composition.abandon()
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
