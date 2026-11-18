import SwiftUI

/// App-level navigation: the `NavigationStack` path over `Route` (root: the host list) and the
/// first-open splash shown above it (mobile.md 5.1). Other packages navigate with `open`,
/// `show`, `pairingFinished` and `openNotification` (a tapped notification, 5.7: the route
/// `PushCoordinator.consumePendingRoute()` resolved).
@MainActor
final class AppRouter: ObservableObject {
    @Published var path: [Route] = []
    @Published private(set) var showingSplash: Bool

    /// Called once each time the splash ends (the app uses it to restore the last screen).
    var onSplashFinished: (() -> Void)?

    private let splashGate: SplashGate

    init(splashGate: SplashGate = SplashGate()) {
        self.splashGate = splashGate
        self.showingSplash = !splashGate.seen
    }

    /// Opens one route on top of the current screen.
    func open(_ route: Route) {
        switch route {
        case .splash:
            showSplash()
        case .hosts:
            popToRoot()
        default:
            path.append(route)
        }
    }

    /// Replaces the whole stack (the host list stays the root).
    func show(_ stack: [Route]) {
        path = stack.filter { route in
            switch route {
            case .splash, .hosts: return false
            default: return true
            }
        }
    }

    func popToRoot() {
        path.removeAll()
    }

    func back() {
        _ = path.popLast()
    }

    /// After a successful pairing (IOSPLAT): the new host's session list.
    func pairingFinished(host: String) {
        show([.sessions(host: host)])
    }

    /// A tapped notification (5.7): the session named in it, the host's session list when no
    /// session is named (or it is gone), or the Agents screen for `plugin:agents/*` kinds,
    /// always above the host's session list so "Back" leads there.
    func openNotification(_ route: Route) {
        switch route {
        case .terminal(let host, _), .agents(let host), .newSession(let host, _):
            show([.sessions(host: host), route])
        case .sessions:
            show([route])
        default:
            open(route)
        }
    }

    /// "Show welcome screen" in About.
    func showSplash() {
        withAnimation(.easeInOut(duration: 0.2)) {
            showingSplash = true
        }
    }

    /// The splash ended (timeout or tap): the seen flag is written now (5.1), then a 450 ms fade.
    func splashFinished() {
        guard showingSplash else { return }
        splashGate.markSeen()
        withAnimation(.easeInOut(duration: 0.45)) {
            showingSplash = false
        }
        onSplashFinished?()
    }
}
