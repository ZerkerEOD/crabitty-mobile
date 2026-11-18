import Foundation
import UIKit
import UserNotifications

/// The application delegate push needs (mobile.md 8.2 step 1, 7.4). IOSAPP adopts it in
/// `MainApp` with `@UIApplicationDelegateAdaptor(PushAppDelegate.self)`; if the app needs a
/// delegate of its own, it subclasses this one and calls `super` in these three methods.
class PushAppDelegate: NSObject, UIApplicationDelegate {
    func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        PushCoordinator.shared.didFinishLaunching()
        return true
    }

    func application(_ application: UIApplication, didRegisterForRemoteNotificationsWithDeviceToken deviceToken: Data) {
        PushCoordinator.shared.didRegister(deviceToken: deviceToken)
    }

    func application(_ application: UIApplication, didFailToRegisterForRemoteNotificationsWithError error: Error) {
        // The error is not shown or logged; the settings screen shows a plain sentence.
        PushCoordinator.shared.didFailToRegister()
    }
}

/// Foreground presentation and taps. Taps carry the deep link the extension (or the missed
/// alerts) put into `userInfo`; anything else opens the app where it was.
final class PushCenterDelegate: NSObject, UNUserNotificationCenterDelegate, @unchecked Sendable {
    static let shared = PushCenterDelegate()

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        willPresent notification: UNNotification,
        withCompletionHandler completionHandler: @escaping (UNNotificationPresentationOptions) -> Void
    ) {
        completionHandler([.banner, .list, .sound])
    }

    func userNotificationCenter(
        _ center: UNUserNotificationCenter,
        didReceive response: UNNotificationResponse,
        withCompletionHandler completionHandler: @escaping () -> Void
    ) {
        if response.actionIdentifier == UNNotificationDefaultActionIdentifier,
           let link = PushDeepLink(userInfo: response.notification.request.content.userInfo) {
            Task { @MainActor in
                PushCoordinator.shared.handleTap(link)
            }
        }
        completionHandler()
    }
}
