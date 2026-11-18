import Foundation

/// The sentences and small text rules of the pairing screens (mobile.md 5.3). Pure (tested).
enum PairText {
    /// The length of a short code without its hyphens (Crockford Base32, 32 symbols and a
    /// check symbol; the Rust side validates it, this only guides typing).
    static let shortCodeSymbols = 33

    // MARK: Errors (5.3 item 4: plain sentences from the core)

    /// The sentence shown for a failed pairing call. The core's own message when it has one;
    /// a fixed sentence otherwise. Never a raw error dump.
    static func message(for error: Error) -> String {
        if let error = error as? CoreError { return message(for: error) }
        if let error = error as? PlatformError { return message(for: error) }
        return "Something went wrong. Try again."
    }

    static func message(for error: CoreError) -> String {
        switch error {
        case .Invalid(let message):
            return sentence(message, otherwise: "This is not a valid pairing code.")
        case .Unreachable(let message):
            return sentence(message, otherwise: "The host could not be reached. Check the address and that the phone is on the same network or VPN.")
        case .Refused(let message):
            return sentence(message, otherwise: "The host refused the pairing.")
        case .KeyChanged:
            return "The host answered with a different identity than expected. Nothing was paired."
        case .Expired(let message):
            return sentence(message, otherwise: "The invitation has expired. Create a new one on the host.")
        case .Exists(let message):
            return sentence(message, otherwise: "This host is already paired with another key: forget it first.")
        case .Limited(let message):
            return sentence(message, otherwise: "Too many attempts. Wait a moment and try again.")
        case .ReadOnly:
            return "This pairing is view only."
        case .NotPaired:
            return "This host is not paired."
        case .Platform(let message):
            return sentence(message, otherwise: "The phone's keychain could not be used.")
        case .Storage(let message):
            return sentence(message, otherwise: "The app's saved data could not be written.")
        case .NotImplemented:
            return "Pairing is not available in this build yet."
        case .Internal:
            return "Something went wrong. Try again."
        }
    }

    static func message(for error: PlatformError) -> String {
        switch error {
        case .Cancelled: return "Cancelled."
        case .Unavailable(let message), .Denied(let message), .Failed(let message):
            return sentence(message, otherwise: "The phone's keychain could not be used.")
        }
    }

    /// `text` as a sentence (capitalised, with a full stop), or `otherwise` when empty.
    static func sentence(_ text: String, otherwise: String) -> String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let first = trimmed.first else { return otherwise }
        var result = first.uppercased() + trimmed.dropFirst()
        if let last = result.last, !".!?".contains(last) { result += "." }
        return result
    }

    // MARK: Short code and address

    /// The code as typed, minus spaces and line breaks, upper-cased (Crockford Base32 is
    /// case-insensitive; hyphens between groups are kept, the core accepts them).
    static func normalizedCode(_ text: String) -> String {
        String(text.unicodeScalars.filter { !CharacterSet.whitespacesAndNewlines.contains($0) }).uppercased()
    }

    /// How many symbols the code has, not counting hyphens and spaces.
    static func symbolCount(_ text: String) -> Int {
        normalizedCode(text).filter { $0 != "-" }.count
    }

    /// The address as typed, trimmed.
    static func normalizedAddress(_ text: String) -> String {
        text.trimmingCharacters(in: .whitespacesAndNewlines)
    }

    /// Whether the "Check" button can be pressed: an address without spaces and a code of the
    /// right length. The core decides the rest.
    static func canCheck(address: String, code: String) -> Bool {
        let address = normalizedAddress(address)
        return !address.isEmpty && address.count <= 300
            && !address.contains(where: { $0.isWhitespace })
            && symbolCount(code) == shortCodeSymbols
    }

    // MARK: Preview

    static func roleName(_ role: DeviceRole) -> String {
        switch role {
        case .readOnly: return "View only"
        case .readWrite: return "Full access"
        case .admin: return "Admin"
        }
    }

    /// "Direct (2 addresses) and hosted", "Hosted", "Direct (1 address)", "None".
    static func routes(direct: [String], hosted: Bool) -> String {
        var parts: [String] = []
        if !direct.isEmpty {
            parts.append("Direct (\(direct.count) \(direct.count == 1 ? "address" : "addresses"))")
        }
        if hosted { parts.append(parts.isEmpty ? "Hosted" : "hosted") }
        return parts.isEmpty ? "None" : parts.joined(separator: " and ")
    }

    /// Whether an invitation with `expiresMs` is expired at `nowMs` (none: never).
    static func isExpired(expiresMs: UInt64?, nowMs: UInt64) -> Bool {
        guard let expiresMs else { return false }
        return nowMs >= expiresMs
    }

    /// "Expires in 4 min 05 s", "Expires in 12 s", "Expired".
    static func expiry(expiresMs: UInt64, nowMs: UInt64) -> String {
        guard expiresMs > nowMs else { return "Expired" }
        let seconds = (expiresMs - nowMs + 999) / 1000
        let minutes = seconds / 60
        let rest = seconds % 60
        if minutes == 0 { return "Expires in \(rest) s" }
        return "Expires in \(minutes) min " + (rest < 10 ? "0\(rest)" : "\(rest)") + " s"
    }

    /// The host line of the fingerprint check (`FingerprintCheck.daemonName`): nil when the
    /// check learnt no name (the short-code check today) or the name only repeats the address.
    static func hostName(_ name: String?, endpoint: String) -> String? {
        guard let clean = name?.trimmingCharacters(in: .whitespacesAndNewlines),
              !clean.isEmpty, clean != endpoint else { return nil }
        return clean
    }

    /// The fingerprint split for reading aloud and comparing (`SHA256:` and groups of four).
    static func fingerprintGroups(_ fingerprint: String) -> String {
        let prefix = "SHA256:"
        let body = fingerprint.hasPrefix(prefix) ? String(fingerprint.dropFirst(prefix.count)) : fingerprint
        var groups: [String] = []
        var index = body.startIndex
        while index < body.endIndex {
            let end = body.index(index, offsetBy: 4, limitedBy: body.endIndex) ?? body.endIndex
            groups.append(String(body[index..<end]))
            index = end
        }
        let grouped = groups.joined(separator: " ")
        return fingerprint.hasPrefix(prefix) ? prefix + " " + grouped : grouped
    }
}
