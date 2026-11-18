import Foundation
import Network

/// Tells the core when the network changes (mobile.md 5.9, 7.5: Wi-Fi to cellular reconnects
/// at once). The first path seen is the starting point and is not reported.
final class NetworkWatcher: @unchecked Sendable {
    private let monitor = NWPathMonitor()
    private let queue = DispatchQueue(label: "app.network-watcher")
    private var last: NetworkKind?   // touched only on `queue`
    private var started = false

    func start(onChange: @escaping @Sendable (NetworkKind) -> Void) {
        guard !started else { return }
        started = true
        monitor.pathUpdateHandler = { [weak self] path in
            guard let self else { return }
            let kind = Self.kind(
                satisfied: path.status == .satisfied,
                wifi: path.usesInterfaceType(.wifi),
                cellular: path.usesInterfaceType(.cellular)
            )
            if let previous = self.last, previous != kind {
                onChange(kind)
            }
            self.last = kind
        }
        monitor.start(queue: queue)
    }

    func stop() {
        monitor.cancel()
    }

    /// Maps a path to the core's kind. Wi-Fi wins when both are in use.
    static func kind(satisfied: Bool, wifi: Bool, cellular: Bool) -> NetworkKind {
        guard satisfied else { return .none }
        if wifi { return .wifi }
        if cellular { return .cellular }
        return .other
    }
}
