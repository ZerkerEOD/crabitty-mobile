import Foundation

/// The plain sentences of the agents screens (wording rule: mobile.md 16).
enum AgentsText {
    static let approvalsNeedAdmin = "Approvals need an admin pairing."
    static let notAvailable = "Agents are not available in this build yet."
    static let channelClosed = "The connection to the agents on this host closed."
    static let sessionGone = "That agent session is no longer on the host."
    static let requestGone = "The request is no longer waiting. It may have been answered on the host or timed out."
    static let genericFailure = "Something went wrong. Try again."
    static let decideFailed = "The answer did not reach the agent."
    static let promptFailed = "The text did not reach the agent."

    /// Why approvals are read-only on this device, for the card's second line.
    static func adminExplanation(role: DeviceRole?) -> String {
        switch role {
        case .readOnly?:
            return "This device is paired as view only. Pair it again with the admin role to answer from here."
        case .readWrite?:
            return "This device is paired with full access, not admin. Pair it again with the admin role to answer from here."
        case .admin?, nil:
            return "The host does not let this device answer right now."
        }
    }

    static func state(_ state: AgentState) -> String {
        switch state {
        case .working: return "Working"
        case .waiting: return "Waiting for input"
        case .attention: return "Needs attention"
        case .finished: return "Finished"
        case .ended: return "Ended"
        case .unknown: return "Status unknown"
        }
    }

    static func outcome(_ outcome: PermissionOutcome, tool: String?) -> String {
        let subject = tool.map { "The request for \($0)" } ?? "The request"
        switch outcome {
        case .allow: return "\(subject) was allowed."
        case .deny: return "\(subject) was denied."
        case .timeout: return "\(subject) timed out."
        case .noWatcher: return "\(subject) went back to the agent's terminal."
        case .other: return "\(subject) ended."
        }
    }

    static func kind(_ kind: TranscriptKind) -> String {
        switch kind {
        case .text: return "Message"
        case .toolCall: return "Tool call"
        case .toolResult: return "Tool result"
        case .thinking: return "Thinking"
        }
    }

    /// A plain sentence for an error thrown by a binding call. The core's messages are plain
    /// lower-case fragments (5.3 item 4), shown as sentences; the rest get our own.
    static func sentence(for error: Error) -> String {
        guard let error = error as? CoreError else { return UserMessage.text(for: error) }
        if HostRevoked.isRevokedError(error) { return HostRevoked.sentence }
        switch error {
        case .Refused(let message):
            let shown = UserMessage.asSentence(message)
            return shown.isEmpty ? "The host refused the request." : shown
        case .Invalid(let message), .Unreachable(let message),
             .Expired(let message), .Exists(let message), .Limited(let message):
            let shown = UserMessage.asSentence(message)
            return shown.isEmpty ? genericFailure : shown
        case .KeyChanged:
            return "This host's key changed. Forget the host and pair again."
        case .ReadOnly:
            return "This device is paired as view only."
        case .NotPaired:
            return HostRevoked.sentence
        case .Platform:
            return "The phone could not complete this step. Try again."
        case .Storage:
            return "The app's saved data could not be read or written."
        case .NotImplemented:
            return notAvailable
        case .Internal:
            return genericFailure
        }
    }
}
