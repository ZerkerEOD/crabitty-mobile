import SwiftUI

/// An app-level participant from another package (IOSPUSH today). `AppModel` calls every
/// module listed by `Seams.modules()`, on the main actor, in this order of events:
/// `didFinishLaunching` (inside `application(_:didFinishLaunchingWithOptions:)`, so a
/// `BGTaskScheduler` registration made there is in time), `coreStarted` once the core exists,
/// `phaseChanged` on every scene phase change, and the APNs callbacks of the app delegate.
/// All methods have empty defaults.
@MainActor
protocol AppModule: AnyObject {
    func didFinishLaunching(app: AppModel)
    func coreStarted(_ core: MobileCore)
    func phaseChanged(_ phase: ScenePhase)
    func didRegisterForRemoteNotifications(deviceToken: Data)
    func didFailToRegisterForRemoteNotifications(error: Error)
}

extension AppModule {
    func didFinishLaunching(app: AppModel) {}
    func coreStarted(_ core: MobileCore) {}
    func phaseChanged(_ phase: ScenePhase) {}
    func didRegisterForRemoteNotifications(deviceToken: Data) {}
    func didFailToRegisterForRemoteNotifications(error: Error) {}
}

extension Notification.Name {
    /// Posted on the main thread when the user turns notifications on or off in settings
    /// (5.8). `userInfo["enabled"]` is a `Bool`. The settings screen has already saved
    /// `Settings.pushEnabled` and, when turned off, called `pushUnregister()`; IOSPUSH asks
    /// for notification permission and registers with APNs when turned on.
    static let pushPreferenceChanged = Notification.Name("app.pushPreferenceChanged")
}
