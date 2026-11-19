package io.zerkersec.crabitty.platform.trust

import io.zerkersec.crabitty.platform.trust.HostnameMatch.DNS_NAME
import io.zerkersec.crabitty.platform.trust.HostnameMatch.IP_ADDRESS
import io.zerkersec.crabitty.platform.trust.HostnameMatch.San
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM test of the leaf name check that complements `X509TrustManagerExtensions` (mobile.md 7.6). */
class HostnameMatchTest {
    private fun dns(vararg names: String) = names.map { San(DNS_NAME, it) }

    @Test
    fun exactNamesIgnoreCaseAndOneTrailingDot() {
        val sans = dns("relay.example.org")
        assertTrue(HostnameMatch.matches("relay.example.org", sans))
        assertTrue(HostnameMatch.matches("RELAY.Example.ORG", sans))
        assertTrue(HostnameMatch.matches("relay.example.org.", sans))
        assertFalse(HostnameMatch.matches("other.example.org", sans))
        assertFalse(HostnameMatch.matches("example.org", sans))
        assertFalse(HostnameMatch.matches("", sans))
    }

    @Test
    fun wildcardsMatchExactlyOneLeftLabel() {
        val sans = dns("*.example.org")
        assertTrue(HostnameMatch.matches("relay.example.org", sans))
        assertFalse(HostnameMatch.matches("a.relay.example.org", sans))
        assertFalse(HostnameMatch.matches("example.org", sans))
        assertFalse(HostnameMatch.matches("relay.example.org.evil", sans))
        assertFalse(HostnameMatch.matches("relay.example.org", dns("*.org")))
        assertFalse(HostnameMatch.matches("relay.example.org", dns("re*.example.org")))
        assertFalse(HostnameMatch.matches("relay.example.org", dns("*.*.org")))
        assertFalse(HostnameMatch.matches("relay.example.org", dns("relay.*.org")))
    }

    @Test
    fun noCommonNameOrTypeConfusion() {
        // A dNSName holding an address does not match the address, nor the reverse.
        assertFalse(HostnameMatch.matches("192.0.2.10", dns("192.0.2.10")))
        assertFalse(HostnameMatch.matches("relay.example.org", listOf(San(IP_ADDRESS, "relay.example.org"))))
        assertFalse(HostnameMatch.matches("relay.example.org", emptyList()))
    }

    @Test
    fun ipLiteralsCompareAsBytes() {
        val sans = listOf(San(IP_ADDRESS, "192.0.2.10"), San(IP_ADDRESS, "2001:DB8:0:0:0:0:0:1"))
        assertTrue(HostnameMatch.matches("192.0.2.10", sans))
        assertTrue(HostnameMatch.matches("2001:db8::1", sans))
        assertTrue(HostnameMatch.matches("[2001:db8::1]", sans))
        assertFalse(HostnameMatch.matches("192.0.2.11", sans))
        assertFalse(HostnameMatch.matches("2001:db8::2", sans))
        assertFalse(HostnameMatch.matches("192.0.2.010", sans))
    }

    @Test
    fun ipv4ParsingIsStrict() {
        assertArrayEquals(byteArrayOf(10, 0, 0, 1), HostnameMatch.parseIpv4("10.0.0.1"))
        for (bad in listOf("10.0.0", "10.0.0.1.2", "256.0.0.1", "01.0.0.1", "1..0.1", "a.b.c.d", " 1.2.3.4", "1.2.3.4 ")) {
            assertNull(bad, HostnameMatch.parseIpv4(bad))
        }
    }

    @Test
    fun ipv6ParsingFollowsRfc4291() {
        val loop = ByteArray(16).also { it[15] = 1 }
        assertArrayEquals(loop, HostnameMatch.parseIpv6("::1"))
        assertArrayEquals(ByteArray(16), HostnameMatch.parseIpv6("::"))
        assertArrayEquals(loop, HostnameMatch.parseIpv6("0:0:0:0:0:0:0:1"))
        val mapped = HostnameMatch.parseIpv6("::ffff:192.0.2.1")!!
        assertArrayEquals(byteArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -1, -1, -64, 0, 2, 1), mapped)
        assertArrayEquals(HostnameMatch.parseIpv6("fe80:0:0:0:0:0:0:1"), HostnameMatch.parseIpv6("fe80::1"))
        for (bad in listOf("", ":", ":1", "1:", "1::2::3", ":::", "1:2:3:4:5:6:7", "1:2:3:4:5:6:7:8:9",
            "1::2:3:4:5:6:7:8", "12345::1", "g::1", "fe80::1%eth0", "1.2.3.4::", "::1.2.3")) {
            assertNull(bad, HostnameMatch.parseIpv6(bad))
        }
    }
}
