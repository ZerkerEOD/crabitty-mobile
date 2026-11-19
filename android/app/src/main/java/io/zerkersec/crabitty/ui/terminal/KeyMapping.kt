package io.zerkersec.crabitty.ui.terminal

import android.view.KeyCharacterMap
import android.view.KeyEvent
import io.zerkersec.crabitty.core.KeyCode
import io.zerkersec.crabitty.core.Modifiers

/**
 * Android key codes and meta state to the interface's [KeyCode] and [Modifiers]
 * (mobile.md 14.1). Pure: only the compile-time constants of [KeyEvent] are used, so the
 * JVM unit tests run it without a device. The view computes [unicodeChar] (the character
 * the key produces with Shift and Caps Lock only, see [TerminalInputView]) and passes it in.
 */
object AndroidKeys {
    /** The key, or null when the key is not one the terminal takes (modifiers alone, Back, volume). */
    fun map(keyCode: Int, unicodeChar: Int): KeyCode? = when (keyCode) {
        KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_DPAD_CENTER -> KeyCode.Enter
        KeyEvent.KEYCODE_TAB -> KeyCode.Tab
        KeyEvent.KEYCODE_DEL -> KeyCode.Backspace
        KeyEvent.KEYCODE_FORWARD_DEL -> KeyCode.Delete
        KeyEvent.KEYCODE_ESCAPE -> KeyCode.Escape
        KeyEvent.KEYCODE_SPACE -> KeyCode.Space
        KeyEvent.KEYCODE_DPAD_UP -> KeyCode.Up
        KeyEvent.KEYCODE_DPAD_DOWN -> KeyCode.Down
        KeyEvent.KEYCODE_DPAD_LEFT -> KeyCode.Left
        KeyEvent.KEYCODE_DPAD_RIGHT -> KeyCode.Right
        KeyEvent.KEYCODE_MOVE_HOME -> KeyCode.Home
        KeyEvent.KEYCODE_MOVE_END -> KeyCode.End
        KeyEvent.KEYCODE_PAGE_UP -> KeyCode.PageUp
        KeyEvent.KEYCODE_PAGE_DOWN -> KeyCode.PageDown
        KeyEvent.KEYCODE_INSERT -> KeyCode.Insert
        in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> KeyCode.F((keyCode - KeyEvent.KEYCODE_F1 + 1).toUByte())
        else -> character(unicodeChar)
    }

    /**
     * In a view-only session the terminal keeps the focus and swallows what would be typing
     * (characters, Enter, Space, Backspace, Delete, Escape, Home, End, Page Up and Down, F1-F12),
     * so a hardware keyboard's Enter does not press a button of the top bar. Arrows and Tab still
     * move the focus; Back, volume and the other system keys are left to the system.
     */
    fun swallowedWhenViewOnly(keyCode: Int, unicodeChar: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_TAB,
        KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
        KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
        -> false
        else -> !isModifierKey(keyCode) && map(keyCode, unicodeChar) != null
    }

    /** A printable character, or null for none, control characters and dead keys. */
    fun character(unicodeChar: Int): KeyCode? {
        if (unicodeChar == 0 || unicodeChar and KeyCharacterMap.COMBINING_ACCENT != 0) return null
        if (unicodeChar < 0x20 || unicodeChar == 0x7f || !Character.isValidCodePoint(unicodeChar)) return null
        return KeyCode.Character(String(Character.toChars(unicodeChar)))
    }

    fun modifiers(metaState: Int): Modifiers = Modifiers(
        shift = metaState and KeyEvent.META_SHIFT_ON != 0,
        ctrl = metaState and KeyEvent.META_CTRL_ON != 0,
        alt = metaState and KeyEvent.META_ALT_ON != 0,
        meta = metaState and KeyEvent.META_META_ON != 0,
    )

    /** True for keys that only change modifiers (they reach the core through the meta state). */
    fun isModifierKey(keyCode: Int): Boolean = when (keyCode) {
        KeyEvent.KEYCODE_SHIFT_LEFT, KeyEvent.KEYCODE_SHIFT_RIGHT,
        KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT,
        KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT,
        KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT,
        KeyEvent.KEYCODE_CAPS_LOCK, KeyEvent.KEYCODE_NUM_LOCK, KeyEvent.KEYCODE_SCROLL_LOCK,
        KeyEvent.KEYCODE_FUNCTION, KeyEvent.KEYCODE_SYM -> true
        else -> false
    }

    /** The meta state used to compute the produced character: Shift and Caps Lock only. */
    fun charMeta(metaState: Int): Int =
        metaState and (KeyEvent.META_SHIFT_MASK or KeyEvent.META_CAPS_LOCK_ON)

    /**
     * AltGr (right Alt) on layouts that use it for characters (`@` on many European layouts):
     * when right Alt alone produces a different printable character, that character is typed
     * and Alt is dropped. Otherwise null (Alt stays a modifier).
     */
    fun altGrChar(metaState: Int, plainChar: Int, altChar: Int): Int? {
        if (metaState and KeyEvent.META_ALT_RIGHT_ON == 0) return null
        if (metaState and (KeyEvent.META_CTRL_ON or KeyEvent.META_ALT_LEFT_ON) != 0) return null
        if (character(altChar) == null || altChar == plainChar) return null
        return altChar
    }

    fun withoutAlt(metaState: Int): Int = metaState and KeyEvent.META_ALT_MASK.inv()
}

/** Merges two sets of modifiers (hardware meta state and the key row's sticky keys). */
fun Modifiers.merged(other: Modifiers): Modifiers =
    Modifiers(shift || other.shift, ctrl || other.ctrl, alt || other.alt, meta || other.meta)

val Modifiers.any: Boolean get() = shift || ctrl || alt || meta

val NO_MODIFIERS: Modifiers get() = Modifiers(shift = false, ctrl = false, alt = false, meta = false)

/** One step of input towards the core, built by [TextRouting]. */
sealed interface InputCommand {
    data class Key(val code: KeyCode, val modifiers: Modifiers) : InputCommand
    data class Text(val text: String) : InputCommand
}

/**
 * Committed text (IME `commitText`, a key row text item) to core calls (mobile.md 5.5, 14.1).
 * Line breaks become Enter and tabs Tab (the core encodes keys; LF as text would not be the
 * byte a terminal's Enter sends). With sticky modifiers armed, characters go as keys with
 * those modifiers so the core's encoder makes Ctrl+c, Alt+x: only the first character when
 * the modifier is one-shot, every character when it is locked.
 */
object TextRouting {
    fun route(text: String, modifiers: Modifiers, onlyFirst: Boolean): List<InputCommand> {
        val out = ArrayList<InputCommand>()
        val plain = StringBuilder()
        var mods: Modifiers? = if (modifiers.any) modifiers else null
        fun flush() {
            if (plain.isNotEmpty()) {
                out += InputCommand.Text(plain.toString())
                plain.setLength(0)
            }
        }
        var i = 0
        while (i < text.length) {
            val cp = text.codePointAt(i)
            val n = Character.charCount(cp)
            val m = mods
            when {
                cp == '\r'.code && i + 1 < text.length && text[i + 1] == '\n' -> {
                    i += 1 // CR LF is one Enter: the LF below sends it
                    continue
                }
                cp == '\n'.code || cp == '\r'.code -> {
                    flush()
                    out += InputCommand.Key(KeyCode.Enter, m ?: NO_MODIFIERS)
                    if (m != null && onlyFirst) mods = null
                }
                cp == '\t'.code -> {
                    flush()
                    out += InputCommand.Key(KeyCode.Tab, m ?: NO_MODIFIERS)
                    if (m != null && onlyFirst) mods = null
                }
                m != null -> {
                    flush()
                    val code = if (cp == ' '.code) KeyCode.Space else KeyCode.Character(String(Character.toChars(cp)))
                    out += InputCommand.Key(code, m)
                    if (onlyFirst) mods = null
                }
                else -> plain.appendCodePoint(cp)
            }
            i += n
        }
        flush()
        return out
    }
}

/** Arithmetic of the IME calls (mobile.md 14.1). */
object ImeMath {
    /** Largest deletion passed on in one call (a confused IME cannot erase a whole line history). */
    const val MAX_DELETE = 1024

    /**
     * The preedit cursor in characters (code points) from `setComposingText`'s
     * `newCursorPosition`: above 0 it counts from the end of the text (1 = just after it),
     * otherwise from its start (0 = just before it). Clamped to the text.
     */
    fun preeditCursor(text: String, newCursorPosition: Int): Int {
        val len = text.codePointCount(0, text.length)
        val pos = if (newCursorPosition > 0) len + newCursorPosition - 1 else newCursorPosition
        return pos.coerceIn(0, len)
    }

    /** `deleteSurroundingText(before, _)`: UTF-16 units before the cursor, clamped. */
    fun clampDelete(before: Int): Int = before.coerceIn(0, MAX_DELETE)
}
