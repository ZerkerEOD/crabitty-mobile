package io.zerkersec.crabitty.ui.settings

import io.zerkersec.crabitty.core.KeyRowItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyRowsTest {
    @Test
    fun defaultRowIsTheSpecRow() {
        assertEquals(19, KeyRows.default.size)
        assertEquals(KeyRowItem.Esc, KeyRows.default.first())
        assertEquals(KeyRowItem.HideKeyboard, KeyRows.default.last())
        assertTrue(KeyRowItem.Text("~") in KeyRows.default)
    }

    @Test
    fun fixedKeysAppearOnceTextKeysRepeat() {
        val row = listOf<KeyRowItem>(KeyRowItem.Esc)
        assertEquals(row, KeyRows.add(row, KeyRowItem.Esc))
        val twice = KeyRows.add(KeyRows.add(row, KeyRowItem.Text("|")), KeyRowItem.Text("|"))
        assertEquals(3, twice.size)
    }

    @Test
    fun textKeyLimits() {
        val row = emptyList<KeyRowItem>()
        assertEquals(row, KeyRows.add(row, KeyRowItem.Text("")))
        assertEquals(row, KeyRows.add(row, KeyRowItem.Text("x".repeat(KeyRows.TEXT_MAX + 1))))
        assertEquals(1, KeyRows.add(row, KeyRowItem.Text("x".repeat(KeyRows.TEXT_MAX))).size)
    }

    @Test
    fun rowLimit() {
        val full = List(KeyRows.MAX) { KeyRowItem.Text("a") }
        assertEquals(full, KeyRows.add(full, KeyRowItem.Esc))
    }

    @Test
    fun moveAndRemove() {
        val row = listOf(KeyRowItem.Esc, KeyRowItem.Tab, KeyRowItem.Ctrl)
        assertEquals(listOf(KeyRowItem.Tab, KeyRowItem.Esc, KeyRowItem.Ctrl), KeyRows.move(row, 0, 1))
        assertEquals(listOf(KeyRowItem.Ctrl, KeyRowItem.Esc, KeyRowItem.Tab), KeyRows.move(row, 2, -5))
        assertEquals(row, KeyRows.move(row, 0, -1))
        assertEquals(row, KeyRows.move(row, 7, 1))
        assertEquals(listOf(KeyRowItem.Esc, KeyRowItem.Ctrl), KeyRows.remove(row, 1))
        assertEquals(row, KeyRows.remove(row, -1))
    }

    @Test
    fun spokenNames() {
        assertEquals("Control", KeyRows.spoken(KeyRowItem.Ctrl))
        assertEquals("Escape", KeyRows.spoken(KeyRowItem.Esc))
        assertEquals("Tilde", KeyRows.spoken(KeyRowItem.Text("~")))
        assertEquals("Type ab", KeyRows.spoken(KeyRowItem.Text("ab")))
        // The editor and the terminal's key row say the same names.
        assertEquals("Up arrow", KeyRows.spoken(KeyRowItem.Up))
        assertEquals("Dash", KeyRows.spoken(KeyRowItem.Text("-")))
    }

    @Test
    fun firstAndLastKeysOfferOnlyTheMovesTheyCanMake() {
        assertEquals(KeyRows.Moves(left = false, right = true), KeyRows.moves(first = true, last = false))
        assertEquals(KeyRows.Moves(left = true, right = false), KeyRows.moves(first = false, last = true))
        assertEquals(KeyRows.Moves(left = false, right = false), KeyRows.moves(first = true, last = true))
        assertEquals(KeyRows.Moves(left = true, right = true), KeyRows.moves(first = false, last = false))
    }
}
