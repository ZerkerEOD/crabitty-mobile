import Foundation

/// The host name handed to `SecPolicyCreateSSL` (mobile.md 7.6): the name the core dialled,
/// normalised so the platform matches it against the certificate's names. Pure (tested).
enum TrustHost {
    /// Trimmed, lower-cased, IPv6 brackets and one trailing dot removed. Nil when nothing usable
    /// is left or the text cannot be a host (spaces, slashes, a port, control characters).
    static func normalized(_ host: String) -> String? {
        var text = host.trimmingCharacters(in: .whitespacesAndNewlines).lowercased()
        if text.hasPrefix("["), text.hasSuffix("]") {
            text = String(text.dropFirst().dropLast())
        }
        if text.hasSuffix(".") { text.removeLast() }
        guard !text.isEmpty, text.utf8.count <= 253 else { return nil }
        let isIPv6 = text.contains(":")
        for scalar in text.unicodeScalars {
            let ok = CharacterSet.alphanumerics.contains(scalar) && scalar.isASCII
                || scalar == "-" || scalar == "." || (isIPv6 && (scalar == ":" || scalar == "%"))
            if !ok { return nil }
        }
        // A colon in anything but an IPv6 literal would be a port: the core passes names only.
        if isIPv6, text.filter({ $0 == ":" }).count < 2 { return nil }
        return text
    }
}
