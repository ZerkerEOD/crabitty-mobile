import Foundation

/// Plain sentences for the push screens (mobile.md 8.2 item 6: a refusal from a relay is the
/// core's fixed text, never the service's own words).
enum PushErrorText {
    static let systemOff = "Notifications are turned off for this app in the system settings."
    static let registrationFailed = "This phone could not register for notifications. Try again later."
    static let notReady = "Notifications cannot be set up until the app has started."
    static let notAvailable = "Notifications are not available in this version yet."
    static let generic = "Notifications could not be set up."

    static func sentence(for error: Error) -> String {
        guard let error = error as? CoreError else {
            return error is PlatformError ? UserMessage.text(for: error) : generic
        }
        switch error {
        case .NotImplemented:
            return notAvailable
        case .Unreachable:
            return "The relay could not be reached. Notifications will be set up at the next connection."
        case let .Invalid(message), let .Refused(message), let .Expired(message), let .Exists(message),
             let .Limited(message), let .Platform(message), let .Storage(message), let .Internal(message):
            // The core's lower-case fragment, shown as a sentence.
            let shown = UserMessage.asSentence(message)
            return shown.isEmpty ? generic : shown
        case .KeyChanged:
            return "A host's key changed. Pair with it again to receive its notifications."
        case .NotPaired:
            return "Pair with a host first."
        case .ReadOnly:
            return generic
        }
    }
}
