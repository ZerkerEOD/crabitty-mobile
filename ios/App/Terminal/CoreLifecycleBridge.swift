import Network
import UIKit

/// The app-wide lifecycle calls of mobile.md 12.2 and the roaming signal of 7.5, made once
/// per process for the one `MobileCore`:
///
/// | UIKit                                      | core call               |
/// |--------------------------------------------|-------------------------|
/// | `UIScene.willEnterForegroundNotification`  | `onForeground()`        |
/// | `UIScene.didEnterBackgroundNotification`   | `onBackground()`        |
/// | `UIApplication.didReceiveMemoryWarning...` | `onMemoryWarning()`     |
/// | `UIApplication.willTerminateNotification`  | `shutdown()`            |
/// | `NWPathMonitor` path change                | `onNetworkChanged(kind)`|
///
/// Seam: `install(core:)` is idempotent. The terminal screen calls it when it opens; the app
/// (IOSAPP) may call it at start-up as well, and should not make these calls itself, so
/// each happens once. The terminal screen's own lifecycle (surface visibility, the grace's
/// background task, the privacy cover, re-attach) is in `TerminalViewModel`.
@MainActor
final class CoreLifecycleBridge {
    static let shared = CoreLifecycleBridge()

    private weak var core: MobileCore?
    private var observers: [NSObjectProtocol] = []
    private var monitor: NWPathMonitor?
    private let monitorQueue = DispatchQueue(label: "terminal.network-path")
    private var filter = NetworkChangeFilter()

    private init() {}

    func install(core: MobileCore) {
        guard self.core !== core else { return }
        uninstall()
        self.core = core
        let nc = NotificationCenter.default
        func on(_ name: Notification.Name, _ body: @escaping @MainActor (MobileCore) -> Void) {
            observers.append(nc.addObserver(forName: name, object: nil, queue: .main) { [weak self] _ in
                MainActor.assumeIsolated {
                    guard let core = self?.core else { return }
                    body(core)
                }
            })
        }
        on(UIScene.willEnterForegroundNotification) { $0.onForeground() }
        on(UIScene.didEnterBackgroundNotification) { $0.onBackground() }
        on(UIApplication.didReceiveMemoryWarningNotification) { $0.onMemoryWarning() }
        on(UIApplication.willTerminateNotification) { $0.shutdown() }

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
    }

    func uninstall() {
        for o in observers { NotificationCenter.default.removeObserver(o) }
        observers.removeAll()
        monitor?.cancel()
        monitor = nil
        filter = NetworkChangeFilter()
        core = nil
    }

    private func pathChanged(_ kind: NetworkKind) {
        // 7.5: a change of network reconnects at once instead of waiting for the keepalive.
        guard filter.accept(kind), let core else { return }
        core.onNetworkChanged(kind: kind)
    }
}

/// Which path changes reach the core: the first report (the state at start) and repeats
/// of the same kind are dropped. Pure.
struct NetworkChangeFilter {
    private var last: NetworkKind?

    static func kind(satisfied: Bool, wifi: Bool, cellular: Bool) -> NetworkKind {
        guard satisfied else { return .none }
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
