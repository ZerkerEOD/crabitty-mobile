import SwiftUI
import UIKit

/// The app's one shared state (mobile.md 4.2, 12): starts the core, hands it to the app-wide
/// owners (`CoreLifecycleBridge` for every lifecycle and network call, `PushCoordinator` for
/// push, `AppLock` for the lock policy), keeps the router, and relays the core's events to
/// the screens. Other packages read it from the environment (`@EnvironmentObject var app:
/// AppModel`) or, outside views, through `AppModel.shared`.
@MainActor
final class AppModel: ObservableObject {
    static let shared = AppModel(router: AppRouter())

    enum CoreStatus: Hashable {
        case starting
        case ready
        case failed(String)
    }

    /// The phone core, `nil` while it starts or when it could not start. Screens stay usable
    /// without it and say why (`status`).
    @Published private(set) var core: MobileCore?
    @Published private(set) var status: CoreStatus = .starting
    /// Bumped on every `onHostsChanged` and host alert: host screens re-read the core.
    @Published private(set) var hostsRevision = 0
    /// The latest alert per host (`HostAlert`), shown as badges in the host list.
    @Published private(set) var hostAlerts: [String: HostAlert] = [:]
    /// Hosts that refused this device as not paired: the core's persisted marks
    /// (`HostSummary.revoked`, read at the core's start and on every `onHostsChanged`) and every
    /// `HostAlert.revoked` since. Kept apart from `hostAlerts`, which holds only the latest alert: a later alert
    /// (a push failure) must not hide it. Cleared when the host is paired again or removed.
    @Published private(set) var revokedHosts: Set<String> = []
    /// The latest theme sync status pushed by the core.
    @Published private(set) var syncInfo: SyncInfo?

    let router: AppRouter
    /// The app lock (5.8, IOSPLAT). Off until the core's settings are read at start.
    let lock: AppLock

    private var launched = false
    private var restoredLastView = false

    init(router: AppRouter, lock: AppLock = AppLock(policy: .off)) {
        self.router = router
        self.lock = lock
        router.onSplashFinished = { [weak self] in
            self?.restoreLastViewIfNeeded()
        }
    }

    /// True inside the unit-test host: the core is not started there.
    static var isUnitTestHost: Bool {
        ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil
    }

    // MARK: launch and core start

    /// From `application(_:didFinishLaunchingWithOptions:)` (`AppDelegate`).
    func didFinishLaunching() {
        guard !launched else { return }
        launched = true
        guard !Self.isUnitTestHost else { return }
        startCore()
    }

    func startCore() {
        guard core == nil else { return }
        status = .starting
        let events = CoreEventBridge(model: self)
        let deviceName = AppPaths.defaultDeviceName()
        Task.detached(priority: .userInitiated) {
            let result: Result<MobileCore, Error>
            do {
                let config = try AppPaths.coreConfig(deviceName: deviceName)
                let platform = Seams.makePlatform()
                result = .success(try MobileCore(
                    config: config,
                    signer: platform.signer,
                    store: platform.store,
                    trust: platform.trust,
                    events: events
                ))
            } catch {
                result = .failure(error)
            }
            await self.coreStartFinished(result)
        }
    }

    private func coreStartFinished(_ result: Result<MobileCore, Error>) {
        switch result {
        case .success(let started):
            core = started
            status = .ready
            syncInfo = started.syncInfo()
            noteRevoked(started.hosts())
            hostsRevision += 1
            let settings = started.settings()
            lock.applyLaunchPolicy(AppLockPolicy(enabled: settings.appLock, afterSeconds: settings.appLockAfterS))
            // The one owner of onForeground/onBackground/onMemoryWarning/shutdown/
            // onNetworkChanged and of the grace's background task.
            CoreLifecycleBridge.shared.install(core: started)
            PushCoordinator.shared.attach(core: started)
            restoreLastViewIfNeeded()
        case .failure(let error):
            status = .failed(UserMessage.text(for: error))
        }
    }

    /// 5.9: the last screen (host, session) comes back after the OS killed the app: the host's
    /// session list, then the terminal above it, so "Back" leads to the list. Not while the
    /// splash shows (then when it ends); once per process; not when a tapped notification
    /// opened the app (that route wins, `RootView`). Leaving a terminal detaches, and the core
    /// then clears its last view, so a later start opens the host list.
    private func restoreLastViewIfNeeded() {
        guard !restoredLastView, let core, !router.showingSplash else { return }
        restoredLastView = true
        guard router.path.isEmpty, PushCoordinator.shared.pendingLink == nil,
              let last = core.lastView() else { return }
        guard let host = core.host(id: last.host) else { return }
        if host.revoked || revokedHosts.contains(last.host) {
            // Not dialled: the session list offers pairing again or removing the host.
            router.show([.sessions(host: last.host)])
            return
        }
        router.show([.sessions(host: last.host), .terminal(host: last.host, session: last.session)])
    }

    /// Adds the core's persisted marks; a mark goes only through `pairedAgain`/`clearAlerts`.
    private func noteRevoked(_ hosts: [HostSummary]) {
        for host in hosts where host.revoked { revokedHosts.insert(host.id) }
    }

    // MARK: core events (from CoreEventBridge, on the main actor)

    func hostsChanged() {
        if let core { noteRevoked(core.hosts()) }
        hostsRevision += 1
    }

    func hostAlert(host: String, alert: HostAlert) {
        // An alert about a host that is gone (forgotten meanwhile) is not kept.
        if let core, core.host(id: host) == nil { return }
        if alert == .revoked { revokedHosts.insert(host) }
        hostAlerts[host] = alert
        hostsRevision += 1
    }

    /// A pairing with `host` succeeded: its old alerts (revoked, key changed) no longer apply.
    func pairedAgain(host: String) {
        revokedHosts.remove(host)
        hostAlerts[host] = nil
        hostsRevision += 1
    }

    func syncChanged(_ info: SyncInfo) {
        syncInfo = info
    }

    /// After "Forget all hosts and keys", "Forget host" or "Remove host": drops the alerts and
    /// the revoked marks kept for them.
    func clearAlerts(host: String? = nil) {
        if let host {
            hostAlerts[host] = nil
            revokedHosts.remove(host)
        } else {
            hostAlerts.removeAll()
            revokedHosts.removeAll()
        }
        hostsRevision += 1
    }
}
