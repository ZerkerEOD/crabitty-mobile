import Foundation

/// The screen a tapped notification opens (mobile.md 5.7), without the app's `Route` type so
/// the tests can compile it alone. `PushDestination.route` maps it.
enum PushDestination: Equatable, Sendable {
    case sessions(host: String)
    case terminal(host: String, session: String)
    case agents(host: String)
}

/// A session of the host as the resolver needs it (from `SessionSummary`).
struct PushSessionRef: Equatable, Sendable {
    var id: String
    var name: String
}

enum PushLinkResolver {
    /// The session named in the link when the host still has one of that name (the first, if
    /// several share it), otherwise the host's session list; the Agents screen for agent kinds.
    /// A failing session lookup (host unreachable, the core's stubs) also lands on the list,
    /// which shows its own error.
    static func destination(
        for link: PushDeepLink,
        sessions: (String) async throws -> [PushSessionRef]
    ) async -> PushDestination {
        switch link.target {
        case let .agents(host):
            return .agents(host: host)
        case let .sessions(host):
            return .sessions(host: host)
        case let .session(host, name):
            guard let list = try? await sessions(host),
                  let match = list.first(where: { $0.name == name })
            else { return .sessions(host: host) }
            return .terminal(host: host, session: match.id)
        }
    }
}
