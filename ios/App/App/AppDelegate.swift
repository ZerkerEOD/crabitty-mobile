import UIKit

/// The app's one application delegate (iOS integration): IOSPUSH's `PushAppDelegate`, which
/// handles the APNs callbacks and registers the notification delegate, the category and the
/// ticket-renewal task before launching finishes, extended with the app's start-up.
///
/// Memory warnings and termination are not handled here: `CoreLifecycleBridge` observes them
/// and makes the core calls (mobile.md 12.2), so each call has one owner.
final class AppDelegate: PushAppDelegate {
    override func application(
        _ application: UIApplication,
        didFinishLaunchingWithOptions launchOptions: [UIApplication.LaunchOptionsKey: Any]? = nil
    ) -> Bool {
        // The unit-test host starts neither the core nor push.
        guard !AppModel.isUnitTestHost else { return true }
        // A background launch for ticket renewal (7.4) asks for the core through this.
        PushCoordinator.shared.coreFactory = { AppModel.shared.core }
        let launched = super.application(application, didFinishLaunchingWithOptions: launchOptions)
        AppModel.shared.didFinishLaunching()
        return launched
    }
}
