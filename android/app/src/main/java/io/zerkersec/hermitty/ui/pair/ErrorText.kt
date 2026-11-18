package io.zerkersec.hermitty.ui.pair

/**
 * Plain sentences for failures (mobile.md 5.3 item 4; SHELL-RULES: every binding call can fail,
 * the user sees a sentence). The core's own message is shown where its error carries one (it is
 * sanitised and fixed-text by the core, 11.1); the shell supplies the sentence otherwise.
 * Pure JVM code.
 */
object ErrorText {
    const val KEY_CHANGED = "This host is already paired with another key: forget it first, then pair again."
    const val NOT_PAIRED = "This host is not paired."
    const val READ_ONLY = "This device has view-only access to this host."
    const val NOT_AVAILABLE = "Pairing is not available in this version yet."
    const val UNEXPECTED = "Something went wrong. Try again."
    const val NOT_A_PAIRING_CODE = "This is not a pairing code."

    /**
     * The text of an error message as the generated bindings expose it. UniFFI's Kotlin error
     * classes render `Throwable.message` as `field=value` (`message=...`, `host=...`); the
     * prefix is removed so the sentence reads plainly. A message that is blank after that gives
     * [fallback].
     */
    fun fieldText(raw: String?, fallback: String): String {
        val s = raw?.trim().orEmpty()
        val m = FIELD_PREFIX.find(s)
        val text = if (m != null) s.substring(m.range.last + 1).trim() else s
        return text.ifEmpty { fallback }
    }

    /** Ends [s] with a full stop unless it already ends with punctuation. */
    fun sentence(s: String): String {
        val t = s.trim()
        if (t.isEmpty()) return UNEXPECTED
        val first = t.substring(0, 1).uppercase() + t.substring(1)
        return if (first.last() in ".!?") first else "$first."
    }

    private val FIELD_PREFIX = Regex("^[a-z_]+=")
}
