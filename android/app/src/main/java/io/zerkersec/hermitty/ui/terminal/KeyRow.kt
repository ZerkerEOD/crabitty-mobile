package io.zerkersec.hermitty.ui.terminal

import io.zerkersec.hermitty.core.KeyCode
import io.zerkersec.hermitty.core.KeyRowItem

/**
 * A sticky modifier of the key row (mobile.md 5.5): "Ctrl (sticky: next key only; double tap
 * locks)", Alt the same. Times are milliseconds of a monotonic clock, given by the caller.
 */
class StickyModifier(private val doubleTapMs: Long = DOUBLE_TAP_MS) {
    enum class State { OFF, ONCE, LOCKED }

    var state: State = State.OFF
        private set
    private var armedAt = 0L

    val active: Boolean get() = state != State.OFF

    /** A tap on the key: off → once; once, tapped again quickly → locked; otherwise off. */
    fun tap(nowMs: Long) {
        state = when (state) {
            State.OFF -> {
                armedAt = nowMs
                State.ONCE
            }
            State.ONCE -> if (nowMs - armedAt <= doubleTapMs) State.LOCKED else State.OFF
            State.LOCKED -> State.OFF
        }
    }

    /** A key went out with this modifier: a one-shot modifier ends, a locked one stays. */
    fun consume() {
        if (state == State.ONCE) state = State.OFF
    }

    fun reset() {
        state = State.OFF
    }

    companion object {
        const val DOUBLE_TAP_MS = 350L
    }
}

/** What a key row button does. */
sealed interface KeyRowAction {
    data class SendKey(val code: KeyCode) : KeyRowAction
    data class SendText(val text: String) : KeyRowAction
    data object ToggleCtrl : KeyRowAction
    data object ToggleAlt : KeyRowAction
    data object ToggleFunctionPage : KeyRowAction
    data object Paste : KeyRowAction
    data object HideKeyboard : KeyRowAction
}

/** The key row's items, labels and spoken names (mobile.md 5.5, 14.4). Pure. */
object KeyRow {
    /** The default row when the settings carry none (5.5). */
    val DEFAULT: List<KeyRowItem> = listOf(
        KeyRowItem.Esc, KeyRowItem.Tab, KeyRowItem.Ctrl, KeyRowItem.Alt,
        KeyRowItem.Up, KeyRowItem.Down, KeyRowItem.Left, KeyRowItem.Right,
        KeyRowItem.Text("|"), KeyRowItem.Text("~"), KeyRowItem.Text("/"), KeyRowItem.Text("-"),
        KeyRowItem.Home, KeyRowItem.End, KeyRowItem.PageUp, KeyRowItem.PageDown,
        KeyRowItem.FunctionPage, KeyRowItem.Paste, KeyRowItem.HideKeyboard,
    )

    /** The page of F1 to F12 the FunctionPage item opens (with the same item to go back). */
    val FUNCTION_PAGE: List<KeyCode> = (1..12).map { KeyCode.F(it.toUByte()) }

    fun itemsOrDefault(fromSettings: List<KeyRowItem>?): List<KeyRowItem> =
        if (fromSettings.isNullOrEmpty()) DEFAULT else fromSettings

    fun action(item: KeyRowItem): KeyRowAction = when (item) {
        KeyRowItem.Esc -> KeyRowAction.SendKey(KeyCode.Escape)
        KeyRowItem.Tab -> KeyRowAction.SendKey(KeyCode.Tab)
        KeyRowItem.Ctrl -> KeyRowAction.ToggleCtrl
        KeyRowItem.Alt -> KeyRowAction.ToggleAlt
        KeyRowItem.Up -> KeyRowAction.SendKey(KeyCode.Up)
        KeyRowItem.Down -> KeyRowAction.SendKey(KeyCode.Down)
        KeyRowItem.Left -> KeyRowAction.SendKey(KeyCode.Left)
        KeyRowItem.Right -> KeyRowAction.SendKey(KeyCode.Right)
        KeyRowItem.Home -> KeyRowAction.SendKey(KeyCode.Home)
        KeyRowItem.End -> KeyRowAction.SendKey(KeyCode.End)
        KeyRowItem.PageUp -> KeyRowAction.SendKey(KeyCode.PageUp)
        KeyRowItem.PageDown -> KeyRowAction.SendKey(KeyCode.PageDown)
        KeyRowItem.FunctionPage -> KeyRowAction.ToggleFunctionPage
        KeyRowItem.Paste -> KeyRowAction.Paste
        KeyRowItem.HideKeyboard -> KeyRowAction.HideKeyboard
        is KeyRowItem.Text -> KeyRowAction.SendText(item.text)
    }

    /** The text on the button. */
    fun label(item: KeyRowItem): String = when (item) {
        KeyRowItem.Esc -> "Esc"
        KeyRowItem.Tab -> "Tab"
        KeyRowItem.Ctrl -> "Ctrl"
        KeyRowItem.Alt -> "Alt"
        KeyRowItem.Up -> "↑"
        KeyRowItem.Down -> "↓"
        KeyRowItem.Left -> "←"
        KeyRowItem.Right -> "→"
        KeyRowItem.Home -> "Home"
        KeyRowItem.End -> "End"
        KeyRowItem.PageUp -> "PgUp"
        KeyRowItem.PageDown -> "PgDn"
        KeyRowItem.FunctionPage -> "Fn"
        KeyRowItem.Paste -> "Paste"
        KeyRowItem.HideKeyboard -> "Hide"
        is KeyRowItem.Text -> item.text
    }

    /** What a screen reader says (14.4: "Control", "Escape"). */
    fun spokenName(item: KeyRowItem): String = when (item) {
        KeyRowItem.Esc -> "Escape"
        KeyRowItem.Tab -> "Tab"
        KeyRowItem.Ctrl -> "Control"
        KeyRowItem.Alt -> "Alt"
        KeyRowItem.Up -> "Up arrow"
        KeyRowItem.Down -> "Down arrow"
        KeyRowItem.Left -> "Left arrow"
        KeyRowItem.Right -> "Right arrow"
        KeyRowItem.Home -> "Home"
        KeyRowItem.End -> "End"
        KeyRowItem.PageUp -> "Page up"
        KeyRowItem.PageDown -> "Page down"
        KeyRowItem.FunctionPage -> "Function keys"
        KeyRowItem.Paste -> "Paste"
        KeyRowItem.HideKeyboard -> "Hide keyboard"
        is KeyRowItem.Text -> spokenText(item.text)
    }

    fun functionLabel(code: KeyCode): String = if (code is KeyCode.F) "F${code.n}" else ""

    fun functionSpokenName(code: KeyCode): String = if (code is KeyCode.F) "Function ${code.n}" else ""

    private fun spokenText(text: String): String = symbolName(text) ?: text

    /** The spoken name of a symbol key, or null for other text. */
    fun symbolName(text: String): String? = when (text) {
        "|" -> "Vertical bar"
        "~" -> "Tilde"
        "/" -> "Slash"
        "-" -> "Dash"
        "\\" -> "Backslash"
        "_" -> "Underscore"
        ":" -> "Colon"
        ";" -> "Semicolon"
        "*" -> "Asterisk"
        "&" -> "Ampersand"
        ">" -> "Greater than"
        "<" -> "Less than"
        "$" -> "Dollar"
        "#" -> "Hash"
        "`" -> "Backtick"
        "'" -> "Quote"
        "\"" -> "Double quote"
        else -> null
    }
}
