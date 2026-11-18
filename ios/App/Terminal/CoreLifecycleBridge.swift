import Network
import UIKit

extension Notification.Name {
    /// Posted on the main thread when the background grace (5.9, 12.2) ends, by its timer or
    /// because iOS is about to end the background task (`CoreLifecycleBridge.isEarly`). On
    /// time, the core has detached by itself (`on_background` started its own 25 s grace) and
    /// re-attaches on the foreground: screens do nothing. Early, the core's grace is still
    /// running: screens that hold an attachment detach now, before the task ends (the
    /// terminal view model), and attach again themselves on the foreground.
    static let coreGraceEnded = Notification.Name("core.graceEnded")
}

/// The ONE owner of the app-wide lifecycle calls of mobile.md 12.2 and of the roaming signal
/// of 7.5, for the one `MobileCore` of the process (iOS integration: nothing else makes these
/// calls):
///
/// | UIKit                                      | core call               |
/// |--------------------------------------------|-------------------------|
/// | `UIScene.willEnterForegroundNotification`  | `onForeground()`        |
/// | `UIScene.didEnterBackgroundNotification`   | `onBackground()`        |
/// | `UIApplication.didReceiveMemoryWarning...` | `onMemoryWarning()`     |
/// | `UIApplication.willTerminateNotification`  | `shutdown()`            |
/// | `NWPathMonitor` path change                | `onNetworkChanged(kind)`|
///
/// It also owns the one background task of the grace: begun with `onBackground`, ended when
/// the app returns, after `graceSeconds`, or when iOS expires it; at the end of the grace it
/// posts `.coreGraceEnded` (synchronously, so the detaches go out before the task ends).
///
/// Seam: `AppModel` calls `install(core:)` once the core has started. `install` is
/// idempotent; the terminal screen calls it too (harmless). When installed while the app is in
/// the foreground, `onForeground()` is called once so the core starts its foreground work.
@MainActor
final class CoreLifecycleBridge {
    static let shared = CoreLifecycleBridge()

    /// iOS keeps a backgrounded app running for a short task window; the grace (5.9) is at
    /// most this long on iOS.
    static let graceSeconds: TimeInterval = 25
    /// The task is held this much longer than the core's grace, so the core's own grace
    /// detach goes out before iOS suspends the process.
    static let detachSlackSeconds: TimeInterval = 2
    /// The `userInfo` key of `.coreGraceEnded`: true when iOS ended the task early.
    static let earlyKey = "early"

    /// Whether a `.coreGraceEnded` notification reports an early end (see there).
    static func isEarly(_ note: Notification) -> Bool {
        (note.userInfo?[earlyKey] as? Bool) ?? false
    }

    private weak var core: MobileCore?
    private var observers: [NSObjectProtocol] = []
    private var monitor: NWPathMonitor?
    private let monitorQueue = DispatchQueue(label: "core.network-path")
    private var filter = NetworkChangeFilter()
    private var graceTask: UIBackgroundTaskIdentifier = .invalid
    private var graceTimer: Timer?

    private init() {}

    func install(core: MobileCore) {
        guard self.core !== core else { return }
        uninstall()
        self.core = core
        let nc = NotificationCenter.default
        func on(_ name: Notification.Name, _ body: @escaping @MainActor (CoreLifecycleBridge, MobileCore) -> Void) {
            observers.append(nc.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated {
                    guard let self, let core = self.core else { return }
                    body(self, core)
                }
            })
        }
        on(UIScene.willEnterForegroundNotification) { bridge, core in
            bridge.endGrace(notify: false)
            core.onForeground()
        }
        on(UIScene.didEnterBackgroundNotification) { bridge, core in
            core.onBackground()
            bridge.beginGrace()
        }
        on(UIApplication.didReceiveMemoryWarningNotification) { _, core in core.onMemoryWarning() }
        on(UIApplication.willTerminateNotification) { bridge, core in
            bridge.monitor?.cancel()
            core.shutdown()
        }

        let monitor = NWPathMonitor()
        monitor.pathUpdateHandler = { [weak self] path in
            let kind = NetworkChangeFilter.kind(
                satisfied: path.status == .satisfied,
                wifi: path.usesInterfaceType(.wifi),
                cellular: path.usesInterfaceType(.cellular)
            )
            DispatchQueue.main.async {
                MainActor.assumeIsolated { self?.pathChanged(kind) }
            }
        }
        monitor.start(queue: monitorQueue)
        self.monitor = monitor

        if UIApplication.shared.applicationState != .background {
            core.onForeground()
        }
    }

    func uninstall() {
        for o in observers { NotificationCenter.default.removeObserver(o) }
        observers.removeAll()
        monitor?.cancel()
        monitor = nil
        filter = NetworkChangeFilter()
        endGrace(notify: false)
        core = nil
    }

    private func pathChanged(_ kind: NetworkKind) {
        // 7.5: a change of network reconnects at once instead of waiting for the keepalive.
        guard filter.accept(kind), let core else { return }
        core.onNetworkChanged(kind: kind)
    }

    // MARK: The grace's background task (5.9, 12.2)

    private func beginGrace() {
        guard graceTask == .invalid else { return }
        graceTask = UIApplication.shared.beginBackgroundTask(withName: "core.grace") { [weak self] in
            // The expiration handler runs on the main thread: the grace ends early (12.2).
            MainActor.assumeIsolated { self?.endGrace(notify: true, early: true) }
        }
        let timer = Timer(timeInterval: Self.graceSeconds + Self.detachSlackSeconds, repeats: false) { [weak self] _ in
            MainActor.assumeIsolated { self?.endGrace(notify: true, early: false) }
        }
        RunLoop.main.add(timer, forMode: .common)
        graceTimer = timer
    }

    /// Ends the grace: with `notify`, the screens hear of it first (`.coreGraceEnded`; on an
    /// `early` end they detach), then the task ends. Without, the app came back within the
    /// grace and nothing is detached.
    private func endGrace(notify: Bool, early: Bool = false) {
        graceTimer?.invalidate()
        graceTimer = nil
        guard graceTask != .invalid else { return }
        if notify {
            NotificationCenter.default.post(name: .coreGraceEnded, object: nil, userInfo: [Self.earlyKey: early])
        }
        let task = graceTask
        graceTask = .invalid
        UIApplication.shared.endBackgroundTask(task)
    }
}

/// Which path changes reach the core: the first report (the state at start) and repeats
/// of the same kind are dropped. Pure.
struct NetworkChangeFilter {
    private var last: NetworkKind?

    static func kind(satisfied: Bool, wifi: Bool, cellular: Bool) -> NetworkKind {
        guard satisfied else { return NetworkKind.none }
        if wifi { return .wifi }
        if cellular { return .cellular }
        return .other
    }

    mutating func accept(_ kind: NetworkKind) -> Bool {
        defer { last = kind }
        guard let last else { return false }
        return last != kind
    }
}
