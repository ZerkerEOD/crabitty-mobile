import SwiftUI

/// The app entry point (mobile.md 4.2): the shared `AppModel` and `AppRouter` go into the
/// environment of every screen; `RootView` holds the navigation and the splash. The one
/// application delegate is `AppDelegate`, a subclass of IOSPUSH's `PushAppDelegate`.
@main
struct MainApp: App {
    @UIApplicationDelegateAdaptor(AppDelegate.self) private var delegate
    @StateObject private var app = AppModel.shared

    var body: some Scene {
        WindowGroup {
            RootView()
                .environmentObject(app)
                .environmentObject(app.router)
        }
    }
}
