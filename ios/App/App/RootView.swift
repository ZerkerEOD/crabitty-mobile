import SwiftUI

/// The app's root: the navigation stack over `Route` with the host list as its root, the
/// first-open splash above it, the app lock around both (mobile.md 5.1, 5.2, 5.8), and the
/// one path of a tapped notification to the router (5.7). The lifecycle calls to the core are
/// `CoreLifecycleBridge`'s, not the root view's (12.2). The app's chrome is dark whatever the
/// system theme is (5.1); the terminal surface uses the terminal theme (IOSTERM).
struct RootView: View {
    @EnvironmentObject private var app: AppModel
    @EnvironmentObject private var router: AppRouter
    @ObservedObject private var push = PushCoordinator.shared

    var body: some View {
        ZStack {
            NavigationStack(path: $router.path) {
                HostListScreen(core: app.core, status: app.status)
                    .id(app.status)
                    .navigationDestination(for: Route.self) { route in
                        RouteDestination(route: route)
                    }
            }
            if router.showingSplash {
                SplashScreen(onFinish: { router.splashFinished() })
                    .transition(.opacity)
                    .zIndex(1)
            }
        }
        .appLockGate(app.lock)
        .preferredColorScheme(.dark)
        .tint(AppPalette.crimsonBright)
        .background(AppPalette.ink.ignoresSafeArea())
        // A tapped notification (PushCenterDelegate -> PushCoordinator.pendingLink), taken
        // once the core runs so the named session can be looked up.
        .onChange(of: push.pendingLink) { _, _ in openPendingNotification() }
        .onChange(of: app.status) { _, _ in openPendingNotification() }
        .onAppear { openPendingNotification() }
    }

    private func openPendingNotification() {
        guard push.pendingLink != nil, app.core != nil else { return }
        Task {
            if let route = await push.consumePendingRoute() {
                router.openNotification(route)
            }
        }
    }
}

/// The screen of each pushed route. Routes of other packages go through `Seams`.
struct RouteDestination: View {
    let route: Route
    @EnvironmentObject private var app: AppModel
    @EnvironmentObject private var router: AppRouter

    var body: some View {
        switch route {
        case .splash, .hosts:
            // Never pushed (AppRouter.open handles them); kept for exhaustiveness.
            EmptyView()
        case .pairScan, .pairPaste, .pairShortCode:
            Seams.pair(route: route, core: app.core, status: app.status, router: router)
        case .sessions(let host):
            SessionListScreen(hostID: host, core: app.core, status: app.status)
                .id(app.status)
        case .terminal(let host, _), .newSession(let host, _):
            if let target = route.attachTarget {
                Seams.terminal(host: host, target: target, core: app.core, status: app.status)
            }
        case .agents(let host):
            Seams.agents(host: host, core: app.core, status: app.status)
        case .settings:
            SettingsScreen(core: app.core, status: app.status)
                .id(app.status)
        case .about:
            AboutScreen()
        }
    }
}
