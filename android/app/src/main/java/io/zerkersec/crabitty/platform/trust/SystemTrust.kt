package io.zerkersec.crabitty.platform.trust

import android.net.http.X509TrustManagerExtensions
import io.zerkersec.crabitty.core.PlatformException
import io.zerkersec.crabitty.core.PlatformTrust
import java.io.ByteArrayInputStream
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.security.cert.CertificateException
import java.security.cert.CertificateFactory
import java.security.cert.CertificateParsingException
import java.security.cert.X509Certificate
import java.security.interfaces.ECPublicKey
import java.security.interfaces.RSAPublicKey
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

/**
 * `PlatformTrust` for Android (mobile.md 7.6): the certificate chain of the relay, grant and
 * sync services and of the broker's outer `wss` is validated by the platform, so user-installed
 * CAs and enterprise roots behave as in the platform's browser (as the app's network security
 * config allows them; the default config of `targetSdk` 24 and later trusts system CAs only).
 *
 * - Chain: `X509TrustManagerExtensions.checkServerTrusted(chain, authType, host)` on the default
 *   `TrustManagerFactory`'s `X509TrustManager` (the spec's choice; the host argument lets the
 *   platform apply the network security config, pins included). `authType` follows the leaf's
 *   key: `ECDHE_ECDSA` for EC keys (the spec's value), `ECDHE_RSA` for RSA keys, so an RSA leaf
 *   is not refused for a key-usage mismatch the handshake never had.
 * - Name: the leaf must name `host` ([HostnameMatch]); the trust manager does not check it.
 * - Signatures of the handshake itself stay with rustls (MNET's `PlatformVerifier`).
 *
 * Errors: an empty, oversized or unreadable chain is `Failed`; an untrusted chain or a leaf for
 * another name is `Denied`. Messages carry no certificate content.
 */
class SystemTrust internal constructor(private val trustManager: () -> X509TrustManager) : PlatformTrust {
    constructor() : this(::defaultTrustManager)

    private val extensions: X509TrustManagerExtensions by lazy { X509TrustManagerExtensions(trustManager()) }

    override fun verifyChain(host: String, chain: List<ByteArray>) {
        if (chain.isEmpty()) throw PlatformException.Failed("the server sent no certificate")
        if (chain.size > MAX_CHAIN) throw PlatformException.Failed("the server sent too many certificates")
        val certs = parse(chain)
        val leaf = certs[0]
        try {
            extensions.checkServerTrusted(certs.toTypedArray(), authType(leaf), host)
        } catch (e: CertificateException) {
            throw PlatformException.Denied("the server's certificate is not trusted")
        } catch (e: IllegalArgumentException) {
            throw PlatformException.Failed("the server's certificate could not be checked")
        }
        if (!HostnameMatch.matches(host, subjectAltNames(leaf))) {
            throw PlatformException.Denied("the server's certificate is for another name")
        }
    }

    private fun parse(chain: List<ByteArray>): List<X509Certificate> {
        val factory = try {
            CertificateFactory.getInstance("X.509")
        } catch (e: CertificateException) {
            throw PlatformException.Unavailable("no X.509 support")
        }
        return chain.map { der ->
            try {
                factory.generateCertificate(ByteArrayInputStream(der)) as? X509Certificate
                    ?: throw PlatformException.Failed("the server sent a certificate of another type")
            } catch (e: CertificateException) {
                throw PlatformException.Failed("the server sent a certificate that could not be read")
            }
        }
    }

    companion object {
        /** Longest chain accepted (leaf, intermediates, root). */
        const val MAX_CHAIN = 10

        /** The TLS `authType` for the leaf's key. */
        fun authType(leaf: X509Certificate): String = when (leaf.publicKey) {
            is ECPublicKey -> "ECDHE_ECDSA"
            is RSAPublicKey -> "ECDHE_RSA"
            else -> "UNKNOWN"
        }

        /** The leaf's `dNSName` and `iPAddress` entries. */
        fun subjectAltNames(leaf: X509Certificate): List<HostnameMatch.San> {
            val entries = try {
                leaf.subjectAlternativeNames
            } catch (e: CertificateParsingException) {
                null
            } ?: return emptyList()
            return entries.mapNotNull { entry ->
                val type = entry.getOrNull(0) as? Int ?: return@mapNotNull null
                val value = entry.getOrNull(1) as? String ?: return@mapNotNull null
                if (type == HostnameMatch.DNS_NAME || type == HostnameMatch.IP_ADDRESS) HostnameMatch.San(type, value) else null
            }
        }

        private fun defaultTrustManager(): X509TrustManager {
            try {
                val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
                factory.init(null as KeyStore?)
                return factory.trustManagers.filterIsInstance<X509TrustManager>().firstOrNull()
                    ?: throw PlatformException.Unavailable("the platform has no X.509 trust manager")
            } catch (e: GeneralSecurityException) {
                throw PlatformException.Unavailable("the platform trust store could not be opened")
            }
        }
    }
}
