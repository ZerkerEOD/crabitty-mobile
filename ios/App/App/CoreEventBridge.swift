import Foundation

/// The app's `CoreEvents` (mobile.md 11.2). Callbacks arrive on core threads; each one hops to
/// the main actor and returns at once (11.1: never block, never call back synchronously).
final class CoreEventBridge: CoreEvents, @unchecked Sendable {
    @MainActor private weak var model: AppModel?

    @MainActor
    init(model: AppModel) {
        self.model = model
    }

    func onHostsChanged() {
        Task { @MainActor in self.model?.hostsChanged() }
    }

    func onHostAlert(host: String, alert: HostAlert) {
        Task { @MainActor in self.model?.hostAlert(host: host, alert: alert) }
    }

    func onSync(info: SyncInfo) {
        Task { @MainActor in self.model?.syncChanged(info) }
    }

    func onLog(level: LogLevel, message: String) {
        // Redacted by the core (P17); printed in debug builds only, never in release.
        #if DEBUG
        print("core \(level): \(message)")
        #endif
    }
}
