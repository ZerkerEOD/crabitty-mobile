package io.zerkersec.crabitty.ui.app

import io.zerkersec.crabitty.core.CoreException

/**
 * A host that no longer knows this device (its key was revoked there). The core marks the host,
 * stops dialling it and raises `HostAlert::Revoked`; the calls and the link that hit the refusal
 * fail with `CoreError::Refused` carrying the core's fixed sentence [CORE_SENTENCE] (mobile-core
 * `term::dial::REVOKED`), or `CoreError::NotPaired`. The screens offer "Pair again" and
 * "Remove" instead of "Try again".
 */
object HostRevoked {
    /** The core's fixed sentence, matched exactly (case and a final full stop aside). */
    const val CORE_SENTENCE = "this device is no longer paired with this host: pair again or remove it"

    /** What the user reads instead of the core's sentence. */
    const val SENTENCE = "This phone is no longer paired with this host. Pair again, or remove the host from this phone."

    fun matches(text: String?): Boolean =
        text != null && text.trim().trimEnd('.').equals(CORE_SENTENCE, ignoreCase = true)

    /** The error a call or attach failed with says this device is no longer paired. */
    fun isRevokedError(e: Throwable): Boolean =
        e is CoreException.NotPaired || (e is CoreException.Refused && matches(e.detail))
}
