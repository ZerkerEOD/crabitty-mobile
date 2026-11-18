import SwiftUI
import UIKit

/// The app's one shared state (mobile.md 4.2, 12): starts the core, forwards lifecycle,
/// network and memory events to it, keeps the router, and relays the core's events to the
/// screens. Other packages read it from the environment (`@EnvironmentObject var app:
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
    /// The latest theme sync status pushed by the core.
    @Published private(set) var syncInfo: SyncInfo?

    let router: AppRouter
    private(set) var modules: [AppModule] = []

    private var launched = false
    private var restoredLastView = false
    private var inBackground = true
    private var graceTask: UIBackgroundTaskIdentifier = .invalid
    private var graceGeneration = 0
    private let network = NetworkWatcher()

    /// iOS keeps a backgrounded app running for a short task window; the core's grace detach
    /// (5.9, 12.2) happens inside it. At most 25 s.
    static let graceSeconds: UInt64 = 25

    init(router: AppRouter) {
        self.router = router
        router.onSplashFinished = { [weak self] in
            self?.restoreLastViewIfNeeded()
        }
    }

    /// True inside the unit-test host: the core is not started there.
    static var isUnitTestHost: Bool {
        ProcessInfo.processInfo.environment["XCTestConfigurationFilePath"] != nil
    }

    // MARK: launch and core start

    /// From `application(_:didFinishLaunchingWithOptions:)`.
    func didFinishLaunching() {
        guard !launched else { return }
        launched = true
        guard !Self.isUnitTestHost else { return }
        modules = Seams.modules()
        for module in modules {
            module.didFinishLaunching(app: self)
        }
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
            hostsRevision += 1
            network.start { [started] kind in
                started.onNetworkChanged(kind: kind)
            }
            for module in modules {
                module.coreStarted(started)
            }
            if !inBackground {
                started.onForeground()
            }
            restoreLastViewIfNeeded()
        case .failure(let error):
            status = .failed(UserMessage.text(for: error))
        }
    }

    /// 5.9: the last screen (host, session) comes back after the OS killed the app. Not while
    /// the splash shows; then when it ends.
    private func restoreLastViewIfNeeded() {
        guard !restoredLastView, let core, !router.showingSplash else { return }
        restoredLastView = true
        guard router.path.isEmpty, let last = core.lastView() else { return }
        guard core.host(id: last.host) != nil else { return }
        router.show([.sessions(host: last.host), .terminal(host: last.host, session: last.session)])
    }

    // MARK: core events (from CoreEventBridge, on the main actor)

    func hostsChanged() {
        hostsRevision += 1
    }

    func hostAlert(host: String, alert: HostAlert) {
        hostAlerts[host] = alert
        hostsRevision += 1
    }

    func syncChanged(_ info: SyncInfo) {
        syncInfo = info
    }

    /// After "Forget all hosts and keys" or "Forget host": drops the alerts kept for them.
    func clearAlerts(host: String? = nil) {
        if let host {
            hostAlerts[host] = nil
        } else {
            hostAlerts.removeAll()
        }
        hostsRevision += 1
    }

    // MARK: lifecycle (12.2)

    func phaseChanged(_ phase: ScenePhase) {
        switch phase {
        case .active, .inactive:
            if inBackground {
                inBackground = false
                endGraceTask()
                core?.onForeground()
            }
        case .background:
            if !inBackground {
                inBackground = true
                core?.onBackground()
                beginGraceTask()
            }
        @unknown default:
            break
        }
        for module in modules {
            module.phaseChanged(phase)
        }
    }

    func memoryWarning() {
        core?.onMemoryWarning()
    }

    func willTerminate() {
        network.stop()
        core?.shutdown()
    }

    func didRegisterForRemoteNotifications(deviceToken: Data) {
        for module in modules {
            module.didRegisterForRemoteNotifications(deviceToken: deviceToken)
        }
    }

    func didFailToRegisterForRemoteNotifications(error: Error) {
        for module in modules {
            module.didFailToRegisterForRemoteNotifications(error: error)
        }
    }

    private func beginGraceTask() {
        guard graceTask == .invalid, core != nil else { return }
        graceGeneration += 1
        let generation = graceGeneration
        graceTask = UIApplication.shared.beginBackgroundTask(withName: "detach") { [weak self] in
            // The system calls this on the main thread when the window is about to close.
            MainActor.assumeIsolated {
                self?.endGraceTask()
            }
        }
        Task { [weak self] in
            try? await Task.sleep(nanoseconds: Self.graceSeconds * 1_000_000_000)
            guard let self, self.graceGeneration == generation else { return }
            self.endGraceTask()
        }
    }

    private func endGraceTask() {
        guard graceTask != .invalid else { return }
        let task = graceTask
        graceTask = .invalid
        UIApplication.shared.endBackgroundTask(task)
    }
}
