import Foundation

/// The host list's state and actions (mobile.md 5.2) over `HostsCore`. Pull to refresh only
/// re-reads the core's state; it connects nothing.
@MainActor
final class HostListModel: ObservableObject {
    @Published private(set) var hosts: [HostSummary] = []
    @Published private(set) var busy = false
    @Published var errorMessage: String?

    /// The longest local label accepted (characters).
    nonisolated static let maxLabelLength = 64

    private let core: HostsCore?

    init(core: HostsCore?) {
        self.core = core
    }

    var hasCore: Bool { core != nil }

    func reload() {
        guard let core else {
            hosts = []
            return
        }
        hosts = core.hosts().sorted {
            Self.displayName($0).localizedStandardCompare(Self.displayName($1)) == .orderedAscending
        }
    }

    /// The local label when set, else the daemon's name.
    nonisolated static func displayName(_ host: HostSummary) -> String {
        if let label = host.label?.trimmingCharacters(in: .whitespacesAndNewlines), !label.isEmpty {
            return label
        }
        return host.name
    }

    /// Renames locally; an empty name goes back to the host's own name.
    func rename(_ host: HostSummary, to text: String) {
        let trimmed = String(text.trimmingCharacters(in: .whitespacesAndNewlines)
            .filter { !$0.isNewline }
            .prefix(Self.maxLabelLength))
        perform { try $0.setHostLabel(id: host.id, label: trimmed.isEmpty ? nil : trimmed) }
    }

    func setRoute(_ host: HostSummary, _ pref: RoutePref) {
        guard pref != host.routePref else { return }
        perform { try $0.setRoutePref(id: host.id, pref: pref) }
    }

    func setNotifications(_ host: HostSummary, on: Bool) {
        perform { try $0.setHostPush(host: host.id, on: on) }
    }

    /// Forgets a host; with `tellHost` the core first sends `DeviceLeave` (6.4, up to 10 s).
    func forget(_ host: HostSummary, tellHost: Bool) async {
        guard let core else { return }
        busy = true
        defer { busy = false }
        do {
            try await core.forgetHost(id: host.id, tellHost: tellHost)
        } catch {
            errorMessage = UserMessage.text(for: error)
        }
        reload()
    }

    private func perform(_ action: (HostsCore) throws -> Void) {
        guard let core else { return }
        do {
            try action(core)
        } catch {
            errorMessage = UserMessage.text(for: error)
        }
        reload()
    }
}

extension RoutePref {
    var routeChoiceText: String {
        switch self {
        case .auto: return "Automatic"
        case .directOnly: return "Direct only"
        case .hostedOnly: return "Hosted only"
        }
    }

    static let routeChoices: [RoutePref] = [.auto, .directOnly, .hostedOnly]
}
