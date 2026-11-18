import Foundation

/// Turns an error from a core call into the plain sentence the user sees (mobile.md 5.3 item 4,
/// SHELL-RULES: every binding call can fail). The core's own messages are plain, sanitised
/// fragments in lower case without a full stop (they are also log text): they are shown as
/// sentences (`asSentence`); the cases without one get a fixed sentence here. Never the
/// error's debug description, which is not meant for people.
///
/// The app's one general mapping (iOS integration). Screens with their own wording keep it
/// for the core's errors (`PairText`, `TerminalStrings`, `AgentsText`, `PushErrorText`) and
/// come here for everything else.
enum UserMessage {
    static let generic = "Something went wrong. Try again."

    static func text(for error: Error) -> String {
        if let core = error as? CoreError {
            return text(for: core)
        }
        if let platform = error as? PlatformError {
            return text(for: platform)
        }
        return generic
    }

    static func text(for error: CoreError) -> String {
        switch error {
        case .Invalid(let message):
            return sentence(message, otherwise: "That was not accepted. Check it and try again.")
        case .Unreachable(let message):
            return sentence(message, otherwise: "The host could not be reached.")
        case .Refused(let message):
            if HostRevoked.matches(message) { return HostRevoked.sentence }
            return sentence(message, otherwise: "The host refused the request.")
        case .KeyChanged:
            return keyChanged
        case .Expired(let message):
            return sentence(message, otherwise: "This has expired.")
        case .Exists(let message):
            return sentence(message, otherwise: "This host is already paired with another key: forget it first.")
        case .Limited(let message):
            return sentence(message, otherwise: "Too many attempts. Wait a moment and try again.")
        case .ReadOnly:
            return "This pairing is view only."
        case .NotPaired:
            return HostRevoked.sentence
        case .Platform(let message):
            return sentence(message, otherwise: "The phone's secure storage did not respond.")
        case .Storage(let message):
            return sentence(message, otherwise: "The app's saved data could not be read or written.")
        case .NotImplemented:
            return "This is not available yet."
        case .Internal:
            return generic
        }
    }

    static func text(for error: PlatformError) -> String {
        switch error {
        case .Unavailable(let message):
            return sentence(message, otherwise: "This is not available on this phone.")
        case .Cancelled:
            return "Cancelled."
        case .Denied(let message):
            return sentence(message, otherwise: "Permission was denied.")
        case .Failed(let message):
            return sentence(message, otherwise: generic)
        }
    }

    /// The sentence shown when a host's key changed (6.5).
    static let keyChanged =
        "This host presented a different key from the one it was paired with. "
        + "To connect again, forget the host and pair it again."

    private static func sentence(_ message: String, otherwise fallback: String) -> String {
        let shown = asSentence(message)
        return shown.isEmpty ? fallback : shown
    }

    /// The core writes its sentences in lower case without a full stop; on screen they start
    /// with a capital and end with a full stop ("the session ended" -> "The session ended.").
    /// Empty text stays empty.
    static func asSentence(_ text: String) -> String {
        let trimmed = text.trimmingCharacters(in: .whitespacesAndNewlines)
        guard let first = trimmed.first else { return "" }
        var result = first.uppercased() + trimmed.dropFirst()
        if let last = result.last, !".!?".contains(last) { result += "." }
        return result
    }
}
