import Foundation

/// A host's session list (mobile.md 5.4) over `SessionsCore`: `sessions(host)` over the host's
/// preferred route. A host whose key changed is never contacted (6.5). A host that no longer
/// knows this device (`HostRevoked`) offers "Pair again" and "Remove host", not "Try again".
@MainActor
final class SessionListModel: ObservableObject {
    @Published private(set) var host: HostSummary?
    @Published private(set) var sessions: [SessionSummary] = []
    @Published private(set) var loading = false
    @Published private(set) var loadedOnce = false
    /// The last load's failure, shown inline with "Try again".
    @Published private(set) var errorMessage: String?
    /// The last load failed because the host no longer knows this device (`HostRevoked`). The
    /// screen also reads the app's `revokedHosts` (the core's `HostAlert.revoked`).
    @Published private(set) var revokedByError = false

    let hostID: String
    private let core: SessionsCore?

    /// The longest session name accepted for "New session" (characters).
    nonisolated static let maxNameLength = 64

    init(hostID: String, core: SessionsCore?) {
        self.hostID = hostID
        self.core = core
        self.host = core?.host(id: hostID)
    }

    var title: String {
        guard let host else { return "Sessions" }
        return HostListModel.displayName(host)
    }

    var keyChanged: Bool { host?.keyChanged ?? false }

    /// The core's persisted mark (`HostSummary.revoked`, kept across restarts): the host refused
    /// this device as not paired, so it is not dialled.
    var revokedOnHost: Bool { host?.revoked ?? false }

    /// "New session" is for read-write and admin roles (the daemon refuses read-only anyway).
    /// The role is the effective one and can change on the host without pairing.
    var canCreate: Bool {
        guard let host, !host.keyChanged, !host.revoked else { return false }
        return host.role != .readOnly
    }

    /// `onHostsChanged`: re-reads the host (its role, its marks) without dialling it.
    func reloadHost() {
        guard let core else { return }
        host = core.host(id: hostID)
    }

    var hostMissing: Bool { core != nil && host == nil }

    /// Reads the host and its sessions. A load already running is not doubled (the first
    /// appearance, a return from a terminal and pull to refresh can overlap).
    func load() async {
        guard let core, !loading else { return }
        host = core.host(id: hostID)
        guard let host else {
            sessions = []
            return
        }
        if host.keyChanged || host.revoked {
            sessions = []
            errorMessage = nil
            return
        }
        loading = true
        defer {
            loading = false
            loadedOnce = true
        }
        do {
            let list = try await core.sessions(host: hostID)
            sessions = Self.ordered(list)
            errorMessage = nil
            revokedByError = false
        } catch let error as CoreError {
            if HostRevoked.isRevokedError(error) {
                sessions = []
                errorMessage = nil
                revokedByError = true
            } else if case .KeyChanged = error {
                // The core marked the host; re-read it so the screen shows the key-changed notice.
                self.host = core.host(id: hostID)
                sessions = []
                errorMessage = nil
            } else {
                errorMessage = UserMessage.text(for: error)
            }
        } catch {
            errorMessage = UserMessage.text(for: error)
        }
    }

    /// "Remove host" for a host that no longer knows this device: forgotten on this phone only
    /// (the host already dropped it). True when done.
    func removeHost() async -> Bool {
        guard let core else { return false }
        do {
            try await core.forgetHost(id: hostID, tellHost: false)
            return true
        } catch {
            errorMessage = UserMessage.text(for: error)
            return false
        }
    }

    /// Most recently attached first, never-attached sessions after them by creation time.
    nonisolated static func ordered(_ list: [SessionSummary]) -> [SessionSummary] {
        list.sorted { a, b in
            switch (a.lastAttachedMs, b.lastAttachedMs) {
            case let (x?, y?) where x != y: return x > y
            case (.some, .none): return true
            case (.none, .some): return false
            default:
                if a.createdMs != b.createdMs { return a.createdMs > b.createdMs }
                return a.name.localizedStandardCompare(b.name) == .orderedAscending
            }
        }
    }

    /// The trimmed name for "New session", nil when empty (the daemon picks one).
    nonisolated static func newSessionName(_ text: String) -> String? {
        let trimmed = String(text.trimmingCharacters(in: .whitespacesAndNewlines)
            .filter { !$0.isNewline && !$0.unicodeScalars.contains(where: { $0.properties.generalCategory == .control }) }
            .prefix(maxNameLength))
        return trimmed.isEmpty ? nil : trimmed
    }

    /// The row's detail line: tabs, panes, size, attached clients.
    nonisolated static func detail(_ session: SessionSummary) -> String {
        var parts: [String] = []
        parts.append(session.tabs == 1 ? "1 tab" : "\(session.tabs) tabs")
        parts.append(session.panes == 1 ? "1 pane" : "\(session.panes) panes")
        parts.append("\(session.cols)×\(session.rows)")
        switch session.clients {
        case 0: break
        case 1: parts.append("1 client attached")
        default: parts.append("\(session.clients) clients attached")
        }
        return parts.joined(separator: " · ")
    }
}
