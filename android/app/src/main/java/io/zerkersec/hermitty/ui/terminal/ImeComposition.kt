package io.zerkersec.hermitty.ui.terminal

/**
 * The IME's composing text and the order of the core calls that end it (mobile.md 14.1, 11.2
 * `TerminalSession.compose`). Pure, so the order is tested on the JVM; [TerminalInputConnection]
 * owns one per connection.
 *
 * Contract of the core: a composition is ended by committing its text through `text` FIRST and
 * then calling `compose("", 0)`; ending first drops the text.
 */
internal class ImeComposition(
    /** `compose(preedit, cursor)`; cursor in code points. */
    private val compose: (preedit: String, cursor: Int) -> Unit,
    /** Committed text (`TerminalController.commitText`, which sends `text`). */
    private val commit: (text: String) -> Unit,
) {
    var composing: String = ""
        private set

    /** `setComposingText`: new marked text; [newCursorPosition] as Android gives it. */
    fun set(text: String, newCursorPosition: Int) {
        composing = text
        compose(text, ImeMath.preeditCursor(text, newCursorPosition))
    }

    /** `finishComposingText`: the composing text stays (Android's meaning): commit, then end. */
    fun finish() {
        if (composing.isEmpty()) return
        val text = composing
        composing = ""
        commit(text)
        compose("", 0)
    }

    /**
     * `commitText`: [text] replaces the composing text, which the program never received.
     * The new text is committed first, then the composition ends (the same order as [finish]).
     */
    fun commitReplacing(text: String) {
        val wasComposing = composing.isNotEmpty()
        composing = ""
        if (text.isNotEmpty()) commit(text)
        if (wasComposing) compose("", 0)
    }

    /** The connection closes: the composition is dropped, not committed. */
    fun abandon() {
        if (composing.isEmpty()) return
        composing = ""
        compose("", 0)
    }
}
