import Foundation
import Security

/// The `PlatformTrust` foreign trait (mobile.md 7.6, 11.2): validates a server certificate
/// chain (DER, leaf first) for a host with the platform's trust store and the TLS server
/// policy, so user-installed and enterprise roots behave as in Safari. The core's rustls
/// verifier calls it for the chain and keeps its own signature checks.
///
/// `SecTrustEvaluateWithError` may fetch intermediates or revocation data and blocks: it runs
/// on the core thread that asked (never the main thread).
final class SecTrustVerifier: PlatformTrust, @unchecked Sendable {
    func verifyChain(host: String, chain: [Data]) throws {
        guard let name = TrustHost.normalized(host) else {
            throw PlatformError.Failed(message: "certificate check: the host name is not usable")
        }
        guard !chain.isEmpty else {
            throw PlatformError.Failed(message: "certificate check: the server sent no certificate")
        }
        var certificates: [SecCertificate] = []
        certificates.reserveCapacity(chain.count)
        for (index, der) in chain.enumerated() {
            guard let certificate = SecCertificateCreateWithData(nil, der as CFData) else {
                throw PlatformError.Failed(message: "certificate check: certificate \(index) is unreadable")
            }
            certificates.append(certificate)
        }
        let policy = SecPolicyCreateSSL(true, name as CFString)
        var trust: SecTrust?
        let status = SecTrustCreateWithCertificates(certificates as CFArray, policy, &trust)
        guard status == errSecSuccess, let trust else {
            throw PlatformErrors.from(status, operation: "certificate check")
        }
        var error: CFError?
        if SecTrustEvaluateWithError(trust, &error) { return }
        let code = error.map { CFErrorGetCode($0) } ?? 0
        throw PlatformError.Denied(message: "the certificate of \(name) is not trusted (status \(code))")
    }
}
