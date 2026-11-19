package io.zerkersec.crabitty.platform.trust

import java.net.IDN
import java.util.Locale

/**
 * Server identity check of a leaf certificate against the host dialled (RFC 6125 / RFC 9525
 * rules as browsers apply them): `subjectAltName` only (no common-name fallback); DNS names
 * compared case-insensitively in their ASCII form, one trailing dot ignored; a wildcard only as
 * the whole left-most label (`*.example.org`), matching exactly one non-empty label, and never
 * directly above a single-label name (`*.org` matches nothing); IP literals (IPv4 dotted quad,
 * IPv6 with or without brackets) only against `iPAddress` entries, compared as bytes.
 *
 * Why it exists: `X509TrustManagerExtensions.checkServerTrusted(chain, authType, host)` builds
 * and validates the chain (and applies the network security config for `host`) but does not
 * check that the leaf names `host`; the iOS counterpart (`SecPolicyCreateSSL(true, host)`)
 * does both. Pure JVM code; never touches DNS.
 */
object HostnameMatch {
    /** `GeneralName` tag of a `dNSName` (as `X509Certificate.getSubjectAlternativeNames` gives it). */
    const val DNS_NAME = 2

    /** `GeneralName` tag of an `iPAddress`. */
    const val IP_ADDRESS = 7

    /** One subjectAltName entry. */
    data class San(val type: Int, val value: String)

    /** Whether [host] is named by one of [sans]. */
    fun matches(host: String, sans: List<San>): Boolean {
        val h = host.trim().removePrefix("[").removeSuffix("]")
        if (h.isEmpty()) return false
        if (isIpLiteral(h)) {
            val want = parseIp(h) ?: return false
            return sans.any { it.type == IP_ADDRESS && parseIp(it.value)?.contentEquals(want) == true }
        }
        val name = asciiName(h) ?: return false
        return sans.any { it.type == DNS_NAME && dnsMatches(name, it.value) }
    }

    /** Whether [s] is meant as an IP literal (an IPv4 dotted quad or anything with a colon). */
    fun isIpLiteral(s: String): Boolean = s.contains(':') || parseIpv4(s) != null

    /** The bytes of an IPv4 or IPv6 literal, or null. Zone ids (`%eth0`) are refused. */
    fun parseIp(s: String): ByteArray? {
        val t = s.trim().removePrefix("[").removeSuffix("]")
        return if (t.contains(':')) parseIpv6(t) else parseIpv4(t)
    }

    /** Strict dotted quad: four decimal parts 0 to 255, no leading zeros, nothing else. */
    fun parseIpv4(s: String): ByteArray? {
        val parts = s.split('.')
        if (parts.size != 4) return null
        val out = ByteArray(4)
        for ((i, p) in parts.withIndex()) {
            if (p.isEmpty() || p.length > 3 || !p.all { it in '0'..'9' }) return null
            if (p.length > 1 && p[0] == '0') return null
            val v = p.toInt()
            if (v > 255) return null
            out[i] = v.toByte()
        }
        return out
    }

    /** RFC 4291 section 2.2 text forms, including `::` and a trailing dotted quad. */
    fun parseIpv6(s: String): ByteArray? {
        if (s.isEmpty() || s.contains('%')) return null
        val gap = s.indexOf("::")
        if (gap >= 0 && s.indexOf("::", gap + 1) >= 0) return null
        val head = if (gap >= 0) s.substring(0, gap) else s
        val tail = if (gap >= 0) s.substring(gap + 2) else ""
        val headWords = words(head, lastMayBeV4 = gap < 0) ?: return null
        val tailWords = words(tail, lastMayBeV4 = true) ?: return null
        val total = headWords.size + tailWords.size
        if (gap < 0 && total != 8) return null
        if (gap >= 0 && total > 7) return null
        val all = headWords + List(8 - total) { 0 } + tailWords
        val out = ByteArray(16)
        for ((i, w) in all.withIndex()) {
            out[2 * i] = (w shr 8).toByte()
            out[2 * i + 1] = w.toByte()
        }
        return out
    }

    private fun words(part: String, lastMayBeV4: Boolean): List<Int>? {
        if (part.isEmpty()) return emptyList()
        val groups = part.split(':')
        val out = ArrayList<Int>(groups.size + 1)
        for ((i, g) in groups.withIndex()) {
            if (lastMayBeV4 && i == groups.lastIndex && g.contains('.')) {
                val v4 = parseIpv4(g) ?: return null
                out += ((v4[0].toInt() and 0xff) shl 8) or (v4[1].toInt() and 0xff)
                out += ((v4[2].toInt() and 0xff) shl 8) or (v4[3].toInt() and 0xff)
                continue
            }
            if (g.isEmpty() || g.length > 4 || !g.all { it.isHexDigit() }) return null
            out += g.toInt(16)
        }
        return out
    }

    private fun Char.isHexDigit() = this in '0'..'9' || this in 'a'..'f' || this in 'A'..'F'

    // The host as lowercase ASCII without a trailing dot; null when it is not a usable name.
    private fun asciiName(s: String): String? {
        val ascii = try {
            IDN.toASCII(s, IDN.USE_STD3_ASCII_RULES)
        } catch (e: IllegalArgumentException) {
            return null
        }
        val n = ascii.lowercase(Locale.ROOT).removeSuffix(".")
        if (n.isEmpty() || n.split('.').any { it.isEmpty() }) return null
        return n
    }

    private fun dnsMatches(host: String, pattern: String): Boolean {
        val p = pattern.trim().lowercase(Locale.ROOT).removeSuffix(".")
        if (p.isEmpty() || p.any { it.code > 0x7f }) return false
        if (!p.startsWith("*.")) return !p.contains('*') && p == host
        val rest = p.substring(2)
        // `*.org` and `*.*.org` match nothing.
        if (rest.contains('*') || !rest.contains('.') || rest.split('.').any { it.isEmpty() }) return false
        if (!host.endsWith(".$rest")) return false
        val label = host.substring(0, host.length - rest.length - 1)
        return label.isNotEmpty() && !label.contains('.')
    }
}
