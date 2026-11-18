import UIKit

/// The UIKit callbacks SwiftUI does not offer (launch, APNs token, memory warning,
/// termination), forwarded to `AppModel` (mobile.md 12.2) and from there to the modules.
@MainActor
final class AppDelegate: NSObject, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        AppModel.shared.didFinishLaunching()
        return true
    }

    func application(_ application: UIApplication,
                     didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        AppModel.shared.didRegisterForRemoteNotifications(deviceToken: deviceToken)
    }

    func application(_ application: UIApplication,
                     didFailToRegisterForRemoteNotificationsWithError error: Error) {
        AppModel.shared.didFailToRegisterForRemoteNotifications(error: error)
    }

    func applicationDidReceiveMemoryWarning(_ application: UIApplication) {
        AppModel.shared.memoryWarning()
    }

    func applicationWillTerminate(_ application: UIApplication) {
        AppModel.shared.willTerminate()
    }
}
