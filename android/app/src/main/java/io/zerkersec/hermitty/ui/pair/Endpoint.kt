package io.zerkersec.hermitty.ui.pair

import io.zerkersec.hermitty.platform.trust.HostnameMatch

/**
 * A first look at the host address typed for the short code (mobile.md 5.3 item 3, 7.2):
 * `ip:port`, `[ipv6]:port` or `name:port`. The daemon listens on an explicit `ip:port` and has
 * no default port (Phase 6 spec 6.1), so the port is required. The device agent resolves names
 * and applies the address policy; this check only catches typing mistakes. Pure JVM code.
 */
object Endpoint {
    /** Longest host name (RFC 1035). */
    private const val MAX_NAME = 253

    /** Why an address is not usable. */
    enum class Problem { EMPTY, NO_PORT, BAD_PORT, BAD_HOST }

    sealed interface Result {
        /** The address in the form the core takes. */
        data class Ok(val endpoint: String) : Result

        data class Bad(val problem: Problem) : Result
    }

    fun check(input: String): Result {
        val s = input.trim()
        if (s.isEmpty()) return Result.Bad(Problem.EMPTY)
        val host: String
        val port: String
        if (s.startsWith("[")) {
            val close = s.indexOf(']')
            if (close < 0) return Result.Bad(Problem.BAD_HOST)
            host = s.substring(1, close)
            val rest = s.substring(close + 1)
            if (rest.isEmpty()) return Result.Bad(Problem.NO_PORT)
            if (!rest.startsWith(":")) return Result.Bad(Problem.BAD_HOST)
            port = rest.substring(1)
            if (HostnameMatch.parseIpv6(host) == null) return Result.Bad(Problem.BAD_HOST)
        } else {
            val colons = s.count { it == ':' }
            if (colons == 0) return Result.Bad(Problem.NO_PORT)
            // An IPv6 address must be in brackets when a port follows it.
            if (colons > 1) {
                return Result.Bad(if (HostnameMatch.parseIpv6(s) != null) Problem.NO_PORT else Problem.BAD_HOST)
            }
            host = s.substringBefore(':')
            port = s.substringAfter(':')
            if (!validHost(host)) return Result.Bad(Problem.BAD_HOST)
        }
        val p = if (port.isNotEmpty() && port.length <= 5 && port.all { it in '0'..'9' }) port.toInt() else -1
        if (p !in 1..65535) return Result.Bad(Problem.BAD_PORT)
        val canonicalHost = if (s.startsWith("[")) "[$host]" else host
        return Result.Ok("$canonicalHost:$p")
    }

    /** A sentence for [problem]. */
    fun sentence(problem: Problem): String = when (problem) {
        Problem.EMPTY -> "Type the host's address."
        Problem.NO_PORT -> "Add the port the host listens on, as address:port."
        Problem.BAD_PORT -> "The port must be a number from 1 to 65535."
        Problem.BAD_HOST -> "This is not a host address. Use an IP address or a host name, then :port."
    }

    // An IPv4 literal, or a host name of letters, digits and hyphens in dot-separated labels.
    private fun validHost(h: String): Boolean {
        if (h.isEmpty() || h.length > MAX_NAME) return false
        if (h.all { it in '0'..'9' || it == '.' }) return HostnameMatch.parseIpv4(h) != null
        val labels = h.removeSuffix(".").split('.')
        return labels.all { l ->
            l.isNotEmpty() && l.length <= 63 && !l.startsWith('-') && !l.endsWith('-') &&
                l.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' }
        }
    }
}
