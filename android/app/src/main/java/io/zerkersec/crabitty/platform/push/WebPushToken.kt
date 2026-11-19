package io.zerkersec.crabitty.platform.push

/**
 * The token the phone registers at the relay for provider `webpush` (mobile.md 8.4): compact
 * JSON `{"endpoint":<https URL>,"p256dh":<base64url 65-byte P-256 point>,"auth":<base64url 16
 * bytes>}`, members in that order, no whitespace. The relay parses it with
 * `webpush.ParseToken` (at most 4096 bytes, 18.5). The keys come from `MobileCore.webpushKeys`.
 */
object WebPushToken {
    /** The relay's cap on the token (18.5). */
    const val MAX_TOKEN_BYTES = 4096

    /** The endpoint must leave room for the keys inside [MAX_TOKEN_BYTES]. */
    const val MAX_ENDPOINT_CHARS = 3800

    /**
     * Whether a push endpoint from a distributor is acceptable to register: an absolute
     * `https` URL with a host, no user information, no fragment, no whitespace or control
     * characters, within [MAX_ENDPOINT_CHARS]. The relay applies its own address policy on
     * top (18.5).
     */
    fun endpointAcceptable(endpoint: String): Boolean {
        if (endpoint.isEmpty() || endpoint.length > MAX_ENDPOINT_CHARS) return false
        if (endpoint.any { it <= ' ' || it == '\u007F' || it.code > 0x7E }) return false
        if (!endpoint.regionMatches(0, "https://", 0, 8, ignoreCase = true)) return false
        if ('#' in endpoint) return false
        val rest = endpoint.substring(8)
        val authority = rest.substringBefore('/').substringBefore('?')
        if (authority.isEmpty() || '@' in authority) return false
        val host = if (authority.startsWith("[")) {
            if (!authority.contains(']')) return false
            authority.substring(1, authority.indexOf(']'))
        } else {
            authority.substringBefore(':')
        }
        if (host.isEmpty()) return false
        val port = when {
            authority.startsWith("[") -> authority.substringAfter(']', "").removePrefix(":")
            ':' in authority -> authority.substringAfter(':')
            else -> ""
        }
        if (port.isNotEmpty() && (port.length > 5 || port.any { !it.isAsciiDigitChar() } || port.toInt() !in 1..65535)) return false
        return true
    }

    /** Whether `p256dh` is the unpadded base64url of a 65-byte uncompressed P-256 point. */
    fun p256dhAcceptable(p256dh: String): Boolean {
        val b = PushPayload.decodeBase64Url(p256dh) ?: return false
        return b.size == 65 && b[0] == 0x04.toByte()
    }

    /** Whether `auth` is the unpadded base64url of 16 bytes. */
    fun authAcceptable(auth: String): Boolean = PushPayload.decodeBase64Url(auth)?.size == 16

    /**
     * The compact JSON token, or null when a part is not acceptable (the caller reports a
     * failed registration instead of sending a token the relay would refuse).
     */
    fun build(endpoint: String, p256dh: String, auth: String): String? {
        if (!endpointAcceptable(endpoint) || !p256dhAcceptable(p256dh) || !authAcceptable(auth)) return null
        val token = "{\"endpoint\":" + MiniJson.quote(endpoint) +
            ",\"p256dh\":" + MiniJson.quote(p256dh) +
            ",\"auth\":" + MiniJson.quote(auth) + "}"
        return if (token.toByteArray(Charsets.UTF_8).size <= MAX_TOKEN_BYTES) token else null
    }

    private fun Char.isAsciiDigitChar() = this in '0'..'9'
}
