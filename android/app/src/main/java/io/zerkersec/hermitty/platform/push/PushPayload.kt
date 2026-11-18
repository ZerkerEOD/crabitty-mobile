package io.zerkersec.hermitty.platform.push

/**
 * Extraction of the relay's opaque payload from what a provider hands the app (mobile.md 8.3,
 * 18.5). Pure Kotlin, no Android classes, so it is unit-tested on the JVM.
 *
 * - FCM: a data-only message whose `data` map carries `h = base64url(P)` without padding. `P`
 *   is the sealed event (`0x01 ‖ nonce ‖ ciphertext`) or the notice JSON; it goes to
 *   `openPush` as bytes.
 * - UnifiedPush (Web Push): the distributor hands over the raw request body that reached the
 *   push endpoint, the RFC 8291 `aes128gcm` record; it goes to `openWebpush` unchanged.
 *
 * Nothing here decides whether a payload is genuine: the core opens it (sealed under K_push)
 * and answers Unreadable for anything forged. These checks only bound the work and the memory.
 */
object PushPayload {
    /** The data key FCM messages carry (18.5). */
    const val FIELD = "h"

    /**
     * FCM limits a message's data to 4096 bytes, so a valid `h` is shorter; 8 KiB of text
     * bounds the decode either way (our choice).
     */
    const val MAX_FIELD_CHARS = 8192

    /** Upper bound of a Web Push body: one RFC 8291 record of size 4096 (18.5). */
    const val MAX_WEBPUSH_BODY = 4096

    /** The smallest sealed payload: version byte, 12-byte nonce, 16-byte tag. */
    private const val MIN_SEALED = 1 + 12 + 16

    /**
     * The payload `P` from an FCM `data` map, or null when the message is not ours or is
     * malformed (missing, oversized, not unpadded base64url, too short to be sealed).
     */
    fun fromFcmData(data: Map<String, String>): ByteArray? {
        val h = data[FIELD] ?: return null
        val bytes = decodeBase64Url(h) ?: return null
        return if (bytes.size >= MIN_SEALED) bytes else null
    }

    /**
     * The Web Push body from a UnifiedPush MESSAGE broadcast, or null. Only the byte array
     * extra is used: the legacy text extra cannot carry an encrypted binary body intact.
     */
    fun fromUnifiedPush(bytes: ByteArray?): ByteArray? {
        if (bytes == null || bytes.isEmpty() || bytes.size > MAX_WEBPUSH_BODY) return null
        // RFC 8188 header: salt (16) ‖ rs (4) ‖ idlen (1) ‖ keyid (65 for RFC 8291) ‖ record.
        if (bytes.size < 16 + 4 + 1 + 16) return null
        return bytes
    }

    /**
     * Strict base64url decoding without padding (RFC 4648 section 5): only `A-Z a-z 0-9 - _`,
     * no `=`, no whitespace, and no length of the form 4n+1. Returns null on any violation.
     */
    fun decodeBase64Url(text: String): ByteArray? {
        if (text.isEmpty() || text.length > MAX_FIELD_CHARS || text.length % 4 == 1) return null
        val out = ByteArray(text.length * 3 / 4)
        var acc = 0
        var bits = 0
        var n = 0
        for (c in text) {
            val v = when (c) {
                in 'A'..'Z' -> c - 'A'
                in 'a'..'z' -> c - 'a' + 26
                in '0'..'9' -> c - '0' + 52
                '-' -> 62
                '_' -> 63
                else -> return null
            }
            acc = (acc shl 6) or v
            bits += 6
            if (bits >= 8) {
                bits -= 8
                out[n++] = (acc shr bits and 0xFF).toByte()
            }
        }
        // The unused low bits of the last character must be zero (canonical encoding).
        if (bits > 0 && (acc and ((1 shl bits) - 1)) != 0) return null
        return if (n == out.size) out else out.copyOf(n)
    }

    /** Unpadded base64url encoding (used for tests and the Web Push token's checks). */
    fun encodeBase64Url(bytes: ByteArray): String {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_"
        val sb = StringBuilder((bytes.size * 4 + 2) / 3)
        var i = 0
        while (i + 3 <= bytes.size) {
            val v = (bytes[i].toInt() and 0xFF shl 16) or (bytes[i + 1].toInt() and 0xFF shl 8) or
                (bytes[i + 2].toInt() and 0xFF)
            sb.append(alphabet[v shr 18 and 63]).append(alphabet[v shr 12 and 63])
                .append(alphabet[v shr 6 and 63]).append(alphabet[v and 63])
            i += 3
        }
        when (bytes.size - i) {
            1 -> {
                val v = bytes[i].toInt() and 0xFF shl 16
                sb.append(alphabet[v shr 18 and 63]).append(alphabet[v shr 12 and 63])
            }
            2 -> {
                val v = (bytes[i].toInt() and 0xFF shl 16) or (bytes[i + 1].toInt() and 0xFF shl 8)
                sb.append(alphabet[v shr 18 and 63]).append(alphabet[v shr 12 and 63])
                    .append(alphabet[v shr 6 and 63])
            }
        }
        return sb.toString()
    }
}
