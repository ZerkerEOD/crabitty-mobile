import Foundation

/// A host that no longer knows this device (its key was revoked there). The core marks the
/// host, stops dialling it and raises `HostAlert.revoked`; the calls and the link that hit the
/// refusal fail with `CoreError.Refused` carrying the core's fixed sentence `coreSentence`
/// (mobile-core `term::dial::REVOKED`), or with `CoreError.NotPaired`. The screens offer
/// "Pair again" and "Remove host" instead of "Try again" (same rule as the Android app).
enum HostRevoked {
    /// The core's fixed sentence, matched exactly (case and a final full stop aside).
    static let coreSentence = "this device is no longer paired with this host: pair again or remove it"

    /// What the user reads instead of the core's sentence.
    static let sentence = "This phone is no longer paired with this host. Pair again, or remove the host from this phone."

    static func matches(_ text: String?) -> Bool {
        guard let text else { return false }
        var t = text.trimmingCharacters(in: .whitespacesAndNewlines)
        while t.hasSuffix(".") { t.removeLast() }
        return t.caseInsensitiveCompare(coreSentence) == .orderedSame
    }

    /// The error a call or an attach failed with says this device is no longer paired.
    static func isRevokedError(_ error: Error) -> Bool {
        guard let core = error as? CoreError else { return false }
        switch core {
        case .NotPaired:
            return true
        case .Refused(let detail):
            return matches(detail)
        default:
            return false
        }
    }
}
