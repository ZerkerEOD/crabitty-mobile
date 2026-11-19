package io.zerkersec.crabitty.platform.trust

import android.util.Base64
import io.zerkersec.crabitty.core.PlatformException
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test
import java.io.ByteArrayInputStream
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate

/**
 * ANDPLAT instrumented test (mobile.md 7.6): the platform trust manager refuses what it must.
 * A positive case needs a chain to a system root that stays valid; it belongs to the owner's
 * device checklist (a live relay with a public certificate).
 */
class SystemTrustInstrumentedTest {
    private val trust = SystemTrust()

    // Self-signed P-256 certificate, CN and SAN relay.test.invalid and 192.0.2.10 (test only).
    private val selfSigned: ByteArray = Base64.decode("MIIBkzCCATmgAwIBAgIUaNMpjfbQMPAiDTqM41CqnFYn8hYwCgYIKoZIzj0EAwIwHTEbMBkGA1UEAwwScmVsYXkudGVzdC5pbnZhbGlkMB4XDTI2MTExODE0NTQxMVoXDTM2MTExNTE0NTQxMVowHTEbMBkGA1UEAwwScmVsYXkudGVzdC5pbnZhbGlkMFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE9CjLZUtKGZLx4lZFhvzNJrSOrjcnUerCflxplVCNL/hLkBW1Yjn4Sn5CrXawSXFqMVVG/ryMK4VxpT6EdGZ58aNXMFUwHQYDVR0OBBYEFLiBdtiZ4SfUVRsqZ1Ua6J/vv9RkMA8GA1UdEwEB/wQFMAMBAf8wIwYDVR0RBBwwGoIScmVsYXkudGVzdC5pbnZhbGlkhwTAAAIKMAoGCCqGSM49BAMCA0gAMEUCIBZc74+/EuqFyZ5dK5+iM4xAzcJ5fF1gt4ZnA+d+UEX5AiEA3xbDuG6NBFRCz6BT9FRMNzT7vp2lzc+VCUunlDqbcls=", Base64.DEFAULT)

    @Test
    fun emptyAndUnreadableChainsFail() {
        expect<PlatformException.Failed> { trust.verifyChain("relay.test.invalid", emptyList()) }
        expect<PlatformException.Failed> { trust.verifyChain("relay.test.invalid", listOf(byteArrayOf(1, 2, 3))) }
    }

    @Test
    fun aSelfSignedCertificateIsNotTrusted() {
        expect<PlatformException.Denied> { trust.verifyChain("relay.test.invalid", listOf(selfSigned)) }
    }

    @Test
    fun theLeafNamesAreRead() {
        val cert = CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(selfSigned)) as X509Certificate
        val sans = SystemTrust.subjectAltNames(cert)
        assertEquals(
            listOf(HostnameMatch.San(HostnameMatch.DNS_NAME, "relay.test.invalid"), HostnameMatch.San(HostnameMatch.IP_ADDRESS, "192.0.2.10")),
            sans,
        )
        assertEquals("ECDHE_ECDSA", SystemTrust.authType(cert))
    }

    private inline fun <reified E : PlatformException> expect(block: () -> Unit) {
        try {
            block()
            fail("no error")
        } catch (e: PlatformException) {
            if (e !is E) fail("got ${e::class.simpleName}")
        }
    }
}
