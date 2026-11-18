import Foundation

// Seams of the agents screens (mobile.md 5.6, 9). IOSAGENTS owns this directory.
//
// How a neighbour opens the screens:
//   - navigation (IOSAPP): for `Route.agents(host:)` show
//     `AgentsScreen(host: host, source: CoreAgentsSource(core: core))`; the screen registers its
//     own transcript destination inside the surrounding `NavigationStack`.
//   - push (IOSPUSH): for a notification whose kind starts with `plugin:agents/`, build
//     `AgentsDeepLink(host:kind:session:)`, call `AgentsDeepLinkInbox.shared.post(_:)`, then
//     navigate to `Route.agents(host:)`. A screen already open for that host follows the link
//     at once; a screen opened afterwards takes it when it appears.

/// What the agents screens need from the core. `CoreAgentsSource` adapts `MobileCore`; tests
/// use a fake.
protocol AgentsSource: AnyObject, Sendable {
    /// This device's role on the host, or nil when the host is not (or no longer) paired.
    func hostRole(host: String) -> DeviceRole?
    /// The host's display name (the local label, else the daemon's name).
    func hostName(host: String) -> String?
    /// The "hide content in the app switcher and screenshots" setting (5.8; default on).
    func secureScreen() -> Bool
    /// Opens the host's agents channel (`MobileCore.agents`). Throws `CoreError`.
    func openAgents(host: String, events: AgentsEvents) async throws -> AgentsChannelProtocol
}

/// The production source over the generated `MobileCore` binding.
final class CoreAgentsSource: AgentsSource {
    private let core: MobileCoreProtocol

    init(core: MobileCoreProtocol) {
        self.core = core
    }

    func hostRole(host: String) -> DeviceRole? {
        core.host(id: host)?.role
    }

    func hostName(host: String) -> String? {
        guard let summary = core.host(id: host) else { return nil }
        if let label = summary.label, !label.isEmpty { return label }
        return summary.name
    }

    func secureScreen() -> Bool {
        core.settings().secureScreen
    }

    func openAgents(host: String, events: AgentsEvents) async throws -> AgentsChannelProtocol {
        try await core.agents(host: host, events: events)
    }
}

/// Where a tapped notification wants the agents screens to go (5.7: the Agents screen for
/// `plugin:agents/*` kinds).
struct AgentsDeepLink: Equatable {
    static let kindPrefix = "plugin:agents/"
    static let permissionKind = "plugin:agents/permission"

    /// The host (daemon key id).
    let host: String
    /// The agent session to open, when the notification names one.
    let agentSession: String?
    /// True for `plugin:agents/permission`: the user came to answer a request.
    let forPermission: Bool

    init(host: String, agentSession: String?, forPermission: Bool) {
        self.host = host
        self.agentSession = (agentSession?.isEmpty ?? true) ? nil : agentSession
        self.forPermission = forPermission
    }

    /// From a notification's fields (`NotificationContent.host`, `.kind`, `.session`); nil
    /// for kinds that are not agents kinds. For these kinds `session` is the agent session id
    /// (`<agent>:<id>`, the id `AgentSession.id` carries), never a terminal session's name.
    init?(host: String, kind: String, session: String?) {
        guard AgentsDeepLink.isAgentsKind(kind), !host.isEmpty else { return nil }
        self.init(host: host, agentSession: session, forPermission: kind == AgentsDeepLink.permissionKind)
    }

    static func isAgentsKind(_ kind: String) -> Bool {
        kind.hasPrefix(kindPrefix)
    }
}

/// Hands a deep link from the push handler to the agents screen of its host.
@MainActor
final class AgentsDeepLinkInbox: ObservableObject {
    static let shared = AgentsDeepLinkInbox()

    /// Changes on every post, so open screens notice.
    @Published private(set) var revision = 0
    private var links: [String: AgentsDeepLink] = [:]

    func post(_ link: AgentsDeepLink) {
        links[link.host] = link
        revision &+= 1
    }

    /// Takes (and removes) the link waiting for `host`.
    func take(host: String) -> AgentsDeepLink? {
        links.removeValue(forKey: host)
    }
}
