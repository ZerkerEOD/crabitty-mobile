import SwiftUI

/// The app's root: the navigation stack over `Route` with the host list as its root, the
/// first-open splash above it, the app lock around both, and the scene phase forwarded to the
/// core (mobile.md 5.1, 5.2, 12.2). The app's chrome is dark whatever the system theme is
/// (5.1); the terminal surface uses the terminal theme (IOSTERM).
struct RootView: View {
    @EnvironmentObject private var app: AppModel
    @EnvironmentObject private var router: AppRouter
    @Environment(\.scenePhase) private var scenePhase

    var body: some View {
        Seams.lockGate {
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
        }
        .preferredColorScheme(.dark)
        .tint(AppPalette.crimsonBright)
        .background(AppPalette.ink.ignoresSafeArea())
        .onChange(of: scenePhase) { _, phase in
            app.phaseChanged(phase)
        }
    }
}

/// The screen of each pushed route. Routes of other packages go through `Seams`.
struct RouteDestination: View {
    let route: Route
    @EnvironmentObject private var app: AppModel

    var body: some View {
        switch route {
        case .splash, .hosts:
            // Never pushed (AppRouter.open handles them); kept for exhaustiveness.
            EmptyView()
        case .pairScan:
            Seams.pairScan()
        case .pairPaste:
            Seams.pairPaste()
        case .pairShortCode:
            Seams.pairShortCode()
        case .sessions(let host):
            SessionListScreen(hostID: host, core: app.core, status: app.status)
                .id(app.status)
        case .terminal(let host, _), .newSession(let host, _):
            if let target = route.attachTarget {
                Seams.terminal(host: host, target: target)
            }
        case .agents(let host):
            Seams.agents(host: host)
        case .settings:
            SettingsScreen(core: app.core, status: app.status)
                .id(app.status)
        case .about:
            AboutScreen()
        }
    }
}
