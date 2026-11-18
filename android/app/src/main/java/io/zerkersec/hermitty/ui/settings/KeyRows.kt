package io.zerkersec.hermitty.ui.settings

import io.zerkersec.hermitty.core.KeyRowItem

/** The key row (5.5) as settings edit it (5.8 "the key row editor"). Pure, for tests. */
object KeyRows {
    /** The default row of 5.5. */
    val default: List<KeyRowItem> = listOf(
        KeyRowItem.Esc, KeyRowItem.Tab, KeyRowItem.Ctrl, KeyRowItem.Alt,
        KeyRowItem.Up, KeyRowItem.Down, KeyRowItem.Left, KeyRowItem.Right,
        KeyRowItem.Text("|"), KeyRowItem.Text("~"), KeyRowItem.Text("/"), KeyRowItem.Text("-"),
        KeyRowItem.Home, KeyRowItem.End, KeyRowItem.PageUp, KeyRowItem.PageDown,
        KeyRowItem.FunctionPage, KeyRowItem.Paste, KeyRowItem.HideKeyboard,
    )

    /** Every fixed key the editor offers to add (text keys are typed). */
    val fixed: List<KeyRowItem> = listOf(
        KeyRowItem.Esc, KeyRowItem.Tab, KeyRowItem.Ctrl, KeyRowItem.Alt,
        KeyRowItem.Up, KeyRowItem.Down, KeyRowItem.Left, KeyRowItem.Right,
        KeyRowItem.Home, KeyRowItem.End, KeyRowItem.PageUp, KeyRowItem.PageDown,
        KeyRowItem.FunctionPage, KeyRowItem.Paste, KeyRowItem.HideKeyboard,
    )

    /** At most this many keys; a text key holds at most [TEXT_MAX] characters. */
    const val MAX = 40
    const val TEXT_MAX = 8

    fun add(row: List<KeyRowItem>, item: KeyRowItem): List<KeyRowItem> {
        if (row.size >= MAX) return row
        if (item is KeyRowItem.Text && (item.text.isEmpty() || item.text.length > TEXT_MAX)) return row
        // A fixed key appears once; text keys may repeat.
        if (item !is KeyRowItem.Text && item in row) return row
        return row + item
    }

    fun remove(row: List<KeyRowItem>, index: Int): List<KeyRowItem> =
        if (index in row.indices) row.filterIndexed { i, _ -> i != index } else row

    /** Moves the key at [index] by [delta] places, clamped to the row. */
    fun move(row: List<KeyRowItem>, index: Int, delta: Int): List<KeyRowItem> {
        if (index !in row.indices) return row
        val target = (index + delta).coerceIn(0, row.size - 1)
        if (target == index) return row
        val list = row.toMutableList()
        val item = list.removeAt(index)
        list.add(target, item)
        return list
    }

    /** What the key shows on the row. */
    fun caption(item: KeyRowItem): String = when (item) {
        is KeyRowItem.Esc -> "Esc"
        is KeyRowItem.Tab -> "Tab"
        is KeyRowItem.Ctrl -> "Ctrl"
        is KeyRowItem.Alt -> "Alt"
        is KeyRowItem.Up -> "↑"
        is KeyRowItem.Down -> "↓"
        is KeyRowItem.Left -> "←"
        is KeyRowItem.Right -> "→"
        is KeyRowItem.Home -> "Home"
        is KeyRowItem.End -> "End"
        is KeyRowItem.PageUp -> "PgUp"
        is KeyRowItem.PageDown -> "PgDn"
        is KeyRowItem.FunctionPage -> "F1-F12"
        is KeyRowItem.Paste -> "Paste"
        is KeyRowItem.HideKeyboard -> "Hide"
        is KeyRowItem.Text -> item.text
    }

    /** The spoken name of the key (14.4: "Control", "Escape"). */
    fun spoken(item: KeyRowItem): String = when (item) {
        is KeyRowItem.Esc -> "Escape"
        is KeyRowItem.Tab -> "Tab"
        is KeyRowItem.Ctrl -> "Control"
        is KeyRowItem.Alt -> "Alt"
        is KeyRowItem.Up -> "Arrow up"
        is KeyRowItem.Down -> "Arrow down"
        is KeyRowItem.Left -> "Arrow left"
        is KeyRowItem.Right -> "Arrow right"
        is KeyRowItem.Home -> "Home"
        is KeyRowItem.End -> "End"
        is KeyRowItem.PageUp -> "Page up"
        is KeyRowItem.PageDown -> "Page down"
        is KeyRowItem.FunctionPage -> "Function keys"
        is KeyRowItem.Paste -> "Paste"
        is KeyRowItem.HideKeyboard -> "Hide keyboard"
        is KeyRowItem.Text -> when (item.text) {
            "|" -> "Vertical bar"
            "~" -> "Tilde"
            "/" -> "Slash"
            "-" -> "Minus"
            else -> "Type ${item.text}"
        }
    }
}
