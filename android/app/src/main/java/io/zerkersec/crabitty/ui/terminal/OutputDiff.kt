package io.zerkersec.crabitty.ui.terminal

/**
 * What is new on the screen between two readings of `TerminalSession.visible_text` (row by
 * row, mobile.md 14.4), for "Read new output". Pure.
 *
 * The rows of the new reading are matched against the old reading scrolled up by 0 to all of
 * its rows; the shift that keeps the longest run of equal rows from the top wins (the smallest
 * shift on a tie). The rows after that run are the new output; blank rows are left out.
 * A screen with no row in common (cleared, another program) is new as a whole.
 */
object OutputDiff {
    /** Most characters of one announcement; the rest is cut (TalkBack reads it in full otherwise). */
    const val MAX_CHARS = 2000

    fun newText(old: String, new: String): String {
        if (old == new) return ""
        val a = rows(old)
        val b = rows(new)
        var best = 0
        for (shift in 0..a.size) {
            var n = 0
            while (shift + n < a.size && n < b.size && a[shift + n] == b[n]) n++
            if (n > best) best = n
        }
        val fresh = b.drop(best).filter { it.isNotBlank() }.joinToString("\n")
        return if (fresh.length <= MAX_CHARS) fresh else fresh.substring(fresh.length - MAX_CHARS)
    }

    /** Rows with trailing spaces trimmed and trailing blank rows dropped. */
    private fun rows(text: String): List<String> =
        text.split('\n').map { it.trimEnd() }.dropLastWhile { it.isEmpty() }
}
