package io.zerkersec.hermitty.ui.terminal

import android.view.KeyEvent
import io.zerkersec.hermitty.core.KeyCode
import io.zerkersec.hermitty.core.Modifiers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Hardware and IME key mapping (mobile.md 14.1), text routing and IME arithmetic. */
class KeyMappingTest {
    private val none = Modifiers(shift = false, ctrl = false, alt = false, meta = false)

    @Test
    fun namedKeysMap() {
        val cases = mapOf(
            KeyEvent.KEYCODE_ENTER to KeyCode.Enter,
            KeyEvent.KEYCODE_NUMPAD_ENTER to KeyCode.Enter,
            KeyEvent.KEYCODE_TAB to KeyCode.Tab,
            KeyEvent.KEYCODE_DEL to KeyCode.Backspace,
            KeyEvent.KEYCODE_FORWARD_DEL to KeyCode.Delete,
            KeyEvent.KEYCODE_ESCAPE to KeyCode.Escape,
            KeyEvent.KEYCODE_SPACE to KeyCode.Space,
            KeyEvent.KEYCODE_DPAD_UP to KeyCode.Up,
            KeyEvent.KEYCODE_DPAD_DOWN to KeyCode.Down,
            KeyEvent.KEYCODE_DPAD_LEFT to KeyCode.Left,
            KeyEvent.KEYCODE_DPAD_RIGHT to KeyCode.Right,
            KeyEvent.KEYCODE_MOVE_HOME to KeyCode.Home,
            KeyEvent.KEYCODE_MOVE_END to KeyCode.End,
            KeyEvent.KEYCODE_PAGE_UP to KeyCode.PageUp,
            KeyEvent.KEYCODE_PAGE_DOWN to KeyCode.PageDown,
            KeyEvent.KEYCODE_INSERT to KeyCode.Insert,
        )
        for ((android, expected) in cases) assertEquals("key code $android", expected, AndroidKeys.map(android, 0))
    }

    @Test
    fun functionKeys() {
        assertEquals(KeyCode.F(1u), AndroidKeys.map(KeyEvent.KEYCODE_F1, 0))
        // View only: typing is swallowed, focus keys and system keys are not.
        assertTrue(AndroidKeys.swallowedWhenViewOnly(KeyEvent.KEYCODE_ENTER, 0))
        assertTrue(AndroidKeys.swallowedWhenViewOnly(KeyEvent.KEYCODE_DPAD_CENTER, 0))
        assertTrue(AndroidKeys.swallowedWhenViewOnly(KeyEvent.KEYCODE_A, 'a'.code))
        assertFalse(AndroidKeys.swallowedWhenViewOnly(KeyEvent.KEYCODE_TAB, 0))
        assertFalse(AndroidKeys.swallowedWhenViewOnly(KeyEvent.KEYCODE_DPAD_DOWN, 0))
        assertFalse(AndroidKeys.swallowedWhenViewOnly(KeyEvent.KEYCODE_BACK, 0))
        assertFalse(AndroidKeys.swallowedWhenViewOnly(KeyEvent.KEYCODE_VOLUME_UP, 0))
        assertFalse(AndroidKeys.swallowedWhenViewOnly(KeyEvent.KEYCODE_SHIFT_LEFT, 0))
        assertEquals(KeyCode.F(12u), AndroidKeys.map(KeyEvent.KEYCODE_F12, 0))
    }

    @Test
    fun printableKeysUseTheProducedCharacter() {
        assertEquals(KeyCode.Character("a"), AndroidKeys.map(KeyEvent.KEYCODE_A, 'a'.code))
        assertEquals(KeyCode.Character("A"), AndroidKeys.map(KeyEvent.KEYCODE_A, 'A'.code))
        assertEquals(KeyCode.Character("é"), AndroidKeys.map(KeyEvent.KEYCODE_E, 0xe9))
        assertEquals(KeyCode.Character("😀"), AndroidKeys.character(0x1F600))
    }

    @Test
    fun unmappedKeysAndDeadKeysAreNotTaken() {
        assertNull(AndroidKeys.map(KeyEvent.KEYCODE_VOLUME_UP, 0))
        assertNull(AndroidKeys.map(KeyEvent.KEYCODE_BACK, 0))
        assertNull(AndroidKeys.character(0x0301 or android.view.KeyCharacterMap.COMBINING_ACCENT))
        assertNull(AndroidKeys.character(0x1b))
        assertNull(AndroidKeys.character(0x7f))
    }

    @Test
    fun modifierKeysAreRecognised() {
        assertTrue(AndroidKeys.isModifierKey(KeyEvent.KEYCODE_CTRL_LEFT))
        assertTrue(AndroidKeys.isModifierKey(KeyEvent.KEYCODE_SHIFT_RIGHT))
        assertFalse(AndroidKeys.isModifierKey(KeyEvent.KEYCODE_A))
    }

    @Test
    fun metaStateToModifiers() {
        assertEquals(none, AndroidKeys.modifiers(0))
        val m = AndroidKeys.modifiers(KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON or KeyEvent.META_SHIFT_ON)
        assertEquals(Modifiers(shift = true, ctrl = true, alt = false, meta = false), m)
        assertTrue(AndroidKeys.modifiers(KeyEvent.META_ALT_ON).alt)
        assertTrue(AndroidKeys.modifiers(KeyEvent.META_META_ON).meta)
    }

    @Test
    fun charMetaKeepsShiftAndCapsOnly() {
        val meta = KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON or KeyEvent.META_CTRL_ON or
            KeyEvent.META_CAPS_LOCK_ON or KeyEvent.META_ALT_ON
        assertEquals(KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON or KeyEvent.META_CAPS_LOCK_ON, AndroidKeys.charMeta(meta))
    }

    @Test
    fun altGrTypesTheCharacterAndDropsAlt() {
        val rightAlt = KeyEvent.META_ALT_ON or KeyEvent.META_ALT_RIGHT_ON
        assertEquals('@'.code, AndroidKeys.altGrChar(rightAlt, 'q'.code, '@'.code))
        assertEquals(0, AndroidKeys.withoutAlt(rightAlt))
        // Left Alt stays a modifier.
        assertNull(AndroidKeys.altGrChar(KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON, 'q'.code, '@'.code))
        // Right Alt that produces nothing new stays a modifier.
        assertNull(AndroidKeys.altGrChar(rightAlt, 'q'.code, 'q'.code))
        assertNull(AndroidKeys.altGrChar(rightAlt, 'q'.code, 0))
        // With Ctrl it is a shortcut, not a character.
        assertNull(AndroidKeys.altGrChar(rightAlt or KeyEvent.META_CTRL_ON, 'q'.code, '@'.code))
    }

    @Test
    fun plainTextStaysText() {
        assertEquals(listOf(InputCommand.Text("ls -la")), TextRouting.route("ls -la", none, onlyFirst = true))
    }

    @Test
    fun lineBreaksBecomeEnterAndTabsTab() {
        val out = TextRouting.route("a\nb\r\nc\rd\te", none, onlyFirst = true)
        assertEquals(
            listOf(
                InputCommand.Text("a"), InputCommand.Key(KeyCode.Enter, none),
                InputCommand.Text("b"), InputCommand.Key(KeyCode.Enter, none),
                InputCommand.Text("c"), InputCommand.Key(KeyCode.Enter, none),
                InputCommand.Text("d"), InputCommand.Key(KeyCode.Tab, none),
                InputCommand.Text("e"),
            ),
            out,
        )
    }

    @Test
    fun oneShotModifierAppliesToTheFirstCharacterOnly() {
        val ctrl = Modifiers(shift = false, ctrl = true, alt = false, meta = false)
        assertEquals(
            listOf(InputCommand.Key(KeyCode.Character("c"), ctrl), InputCommand.Text("d")),
            TextRouting.route("cd", ctrl, onlyFirst = true),
        )
    }

    @Test
    fun lockedModifierAppliesToEveryCharacter() {
        val alt = Modifiers(shift = false, ctrl = false, alt = true, meta = false)
        assertEquals(
            listOf(
                InputCommand.Key(KeyCode.Character("x"), alt),
                InputCommand.Key(KeyCode.Space, alt),
                InputCommand.Key(KeyCode.Character("😀"), alt),
            ),
            TextRouting.route("x 😀", alt, onlyFirst = false),
        )
    }

    @Test
    fun preeditCursor() {
        assertEquals(3, ImeMath.preeditCursor("abc", 1)) // just after the text
        assertEquals(0, ImeMath.preeditCursor("abc", 0)) // just before it
        assertEquals(3, ImeMath.preeditCursor("abc", 10)) // clamped
        assertEquals(0, ImeMath.preeditCursor("abc", -5)) // clamped
        assertEquals(2, ImeMath.preeditCursor("😀x", 1)) // code points, not UTF-16 units
    }

    @Test
    fun deleteIsClamped() {
        assertEquals(0, ImeMath.clampDelete(-3))
        assertEquals(2, ImeMath.clampDelete(2))
        assertEquals(ImeMath.MAX_DELETE, ImeMath.clampDelete(1_000_000))
    }

    @Test
    fun modifiersMerge() {
        val a = Modifiers(shift = true, ctrl = false, alt = false, meta = false)
        val b = Modifiers(shift = false, ctrl = true, alt = false, meta = false)
        assertEquals(Modifiers(shift = true, ctrl = true, alt = false, meta = false), a.merged(b))
        assertFalse(none.any)
        assertTrue(b.any)
    }
}
