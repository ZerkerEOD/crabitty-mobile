import Foundation

/// A host's session list (mobile.md 5.4) over `SessionsCore`: `sessions(host)` over the host's
/// preferred route. A host whose key changed is never contacted (6.5).
@MainActor
final class SessionListModel: ObservableObject {
    @Published private(set) var host: HostSummary?
    @Published private(set) var sessions: [SessionSummary] = []
    @Published private(set) var loading = false
    @Published private(set) var loadedOnce = false
    /// The last load's failure, shown inline with "Try again".
    @Published private(set) var errorMessage: String?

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

    /// "New session" is for read-write and admin pairings (the daemon refuses read-only anyway).
    var canCreate: Bool {
        guard let host, !host.keyChanged else { return false }
        return host.role != .readOnly
    }

    var hostMissing: Bool { core != nil && host == nil }

    func load() async {
        guard let core else { return }
        host = core.host(id: hostID)
        guard let host else {
            sessions = []
            return
        }
        if host.keyChanged {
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
        } catch let error as CoreError {
            if case .KeyChanged = error {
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
