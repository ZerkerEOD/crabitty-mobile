package io.zerkersec.hermitty.ui.pair

/**
 * The pairing screens' wording (mobile.md 5.3; section 16: no key, price or purchase wording).
 * Kept in Kotlin because `res/` belongs to ANDAPP; moved to string resources when the app is
 * localised. Pure JVM code.
 */
object PairText {
    const val TITLE_SCAN = "Scan QR code"
    const val TITLE_PASTE = "Paste pairing link"
    const val TITLE_SHORT = "Type short code"
    const val TITLE_CONFIRM = "Pair with this host?"
    const val TITLE_COMPARE = "Compare fingerprints"
    const val TITLE_SYNC = "Join theme sync?"

    const val SCAN_HINT = "Point the camera at the QR code on the host's screen."
    const val CAMERA_ASK = "The camera is used only to read the QR code. Nothing it sees leaves this phone."
    const val CAMERA_REFUSED = "Camera access is off. Paste the pairing link or type the short code instead."
    const val ALLOW_CAMERA = "Allow camera"
    const val USE_PASTE = "Paste a link instead"
    const val USE_SHORT = "Type a short code instead"

    const val PASTE_HINT = "Paste the pairing link copied from the computer or a password manager."
    const val PASTE_LABEL = "Pairing link"
    const val PASTE_FROM_CLIPBOARD = "Paste from clipboard"
    const val CONTINUE = "Continue"

    const val ADDRESS_LABEL = "Host address"
    const val ADDRESS_HINT = "IP or host name:port"
    const val CODE_LABEL = "Short code"
    const val CODE_HINT = "XXXXX-XXXXX-XXXXX-XXXXX-XXXXX-XXXXX-XXX"
    const val CHECK_HOST = "Check host"
    const val CHECK_EXPLAINED = "Your phone connects to the host, then shows a fingerprint. Nothing else is sent until you confirm it matches."

    const val COMPARE_QUESTION = "Does the host show the same fingerprint?"
    const val SAME = "Same"
    const val DIFFERENT = "Different"
    const val STOPPED = "Pairing stopped. The code was not sent. Different fingerprints can mean someone is intercepting the connection."

    const val PAIR = "Pair"
    const val CANCEL = "Cancel"
    const val DONE = "Done"
    const val TRY_AGAIN = "Try again"
    const val EDIT = "Change address or code"
    const val SCAN_AGAIN = "Scan again"
    const val JOIN = "Join"

    const val CONNECTING = "Connecting to the host…"
    const val PAIRING = "Pairing…"
    const val JOINING = "Joining theme sync…"
    const val JOINED = "Joined theme sync. Themes from your other devices appear in Settings."
    const val SYNC_EXPLAINED = "This link joins theme sync. This phone reads themes from your other devices and never changes them."
    const val ALSO_SYNC = "Pairing also joins theme sync."

    const val NAME = "Host"
    const val ADDRESS = "Address"
    const val FINGERPRINT = "Fingerprint"
    const val ROLE = "Access"
    const val ROUTES = "Routes"
    const val EXPIRES = "Expires in"
    const val UNKNOWN_HOST = "Unnamed host"
    const val HOSTED_ROUTE = "Hosted channel"
    const val NO_ROUTE = "None offered"
    const val MAY_HAVE_EXPIRED = "This invitation may have expired. If pairing fails, show a new one on the computer."

    fun paired(name: String) = "Paired with $name."

    /**
     * What the comparison screen says about the host: its own name then the address, when the
     * check returned a name; the address alone otherwise.
     */
    fun hostLines(name: String?, endpoint: String): List<String> {
        val clean = name?.trim().orEmpty()
        return if (clean.isEmpty() || clean == endpoint) listOf(endpoint) else listOf(clean, endpoint)
    }

    fun role(role: PairRole?): String = when (role) {
        PairRole.VIEW_ONLY -> "View only"
        PairRole.FULL_ACCESS -> "Full access"
        PairRole.ADMIN -> "Admin"
        null -> "Full access"
    }

    /** The routes an invitation offers, one per line. */
    fun routes(invitation: Invitation): List<String> {
        val out = invitation.direct.map { "Direct: $it" }.toMutableList()
        if (invitation.hosted) out += HOSTED_ROUTE
        if (out.isEmpty()) out += NO_ROUTE
        return out
    }

    /** `m:ss` until [expiresAtMs], or null when it has passed (or there is no expiry). */
    fun countdown(expiresAtMs: Long?, nowMs: Long): String? {
        if (expiresAtMs == null) return null
        val left = expiresAtMs - nowMs
        if (left <= 0) return null
        val seconds = (left + 999) / 1000
        return "%d:%02d".format(seconds / 60, seconds % 60)
    }

    /** The fingerprint split for reading aloud and comparing: `SHA256:` then groups of four. */
    fun fingerprintGroups(fingerprint: String): String {
        val prefix = "SHA256:"
        if (!fingerprint.startsWith(prefix)) return fingerprint
        return prefix + " " + fingerprint.removePrefix(prefix).chunked(4).joinToString(" ")
    }
}
