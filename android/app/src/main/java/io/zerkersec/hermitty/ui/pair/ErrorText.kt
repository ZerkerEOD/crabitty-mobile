package io.zerkersec.hermitty.ui.pair

import io.zerkersec.hermitty.ui.app.errorDetail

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
     * The core's own sentence carried by an error ([errorDetail]); [fallback] when the error
     * carries none or it is blank.
     */
    fun detailText(e: Throwable, fallback: String): String =
        errorDetail(e)?.trim()?.ifEmpty { null } ?: fallback

    /** Ends [s] with a full stop unless it already ends with punctuation. */
    fun sentence(s: String): String {
        val t = s.trim()
        if (t.isEmpty()) return UNEXPECTED
        val first = t.substring(0, 1).uppercase() + t.substring(1)
        return if (first.last() in ".!?") first else "$first."
    }
}
