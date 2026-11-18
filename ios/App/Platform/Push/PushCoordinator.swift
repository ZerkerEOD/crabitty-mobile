import Foundation
import UIKit
import UserNotifications

/// The app side of push (mobile.md 8.1 to 8.3, 7.4, 5.7). One instance, on the main actor.
///
/// Seams (the app's start-up and settings, IOSAPP), as integrated:
/// - `coreFactory`: set by `AppDelegate` before launching finishes; returns the app's
///   `MobileCore` (nil while it starts), so a background launch for ticket renewal finds it.
/// - `attach(core:)`: `AppModel` calls it once the core exists (runs the foreground steps).
/// - `setEnabled(_:)`: the settings screen's notifications switch (`SettingsModel` through
///   `PushControl`); it also writes `push_enabled` into the core's settings.
/// - `setLockscreenDetails(_:)`: after the settings screen saved `lockscreen_details`, so the
///   extension sees it at once (it is also re-read on every foreground).
/// - `pendingLink` / `consumePendingRoute()`: a tapped notification; `RootView` takes the
///   returned `Route` to `AppRouter.openNotification(_:)`. Agents links are also posted to
///   `AgentsDeepLinkInbox` here, so they reach the agents screen through the same path.
/// - `PushAppDelegate` forwards the APNs callbacks here.
@MainActor
final class PushCoordinator: ObservableObject {
    enum Status: Equatable {
        case off
        /// On, waiting for the APNs token or for the core's registration.
        case waiting
        case on
        /// A plain sentence for the settings screen.
        case failed(String)
    }

    static let shared = PushCoordinator()

    @Published private(set) var status: Status = .off
    @Published private(set) var pendingLink: PushDeepLink?

    var coreFactory: (@MainActor () -> MobileCoreProtocol?)?

    private var core: MobileCoreProtocol?
    private var token: String?
    private var registeredToken: String?
    private var registering = false
    private var launched = false
    private let renewal = TicketRenewal()
    private let defaults = UserDefaults(suiteName: Brand.appGroup)
    private var foregroundObserver: NSObjectProtocol?

    private init() {}

    // MARK: start-up

    /// From `application(_:didFinishLaunchingWithOptions:)`: the notification delegate (so a
    /// tap that launched the app is delivered), the category, and the renewal task, all of
    /// which iOS requires before launching finishes.
    func didFinishLaunching() {
        guard !launched else { return }
        launched = true
        UNUserNotificationCenter.current().delegate = PushCenterDelegate.shared
        registerCategories()
        renewal.register { [weak self] in self?.currentCore() }
        foregroundObserver = NotificationCenter.default.addObserver(
            forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main
        ) { [weak self] _ in
            MainActor.assumeIsolated { self?.enteredForeground() }
        }
    }

    func attach(core: MobileCoreProtocol) {
        self.core = core
        enteredForeground()
    }

    func currentCore() -> MobileCoreProtocol? {
        if let core { return core }
        guard let built = coreFactory?() else { return nil }
        core = built
        return built
    }

    // MARK: APNs callbacks

    func didRegister(deviceToken: Data) {
        token = PushToken.hex(deviceToken)
        Task { await sendToken() }
    }

    func didFailToRegister() {
        if currentCore()?.settings().pushEnabled == true {
            status = .failed(PushErrorText.registrationFailed)
        }
    }

    // MARK: settings

    func setEnabled(_ on: Bool) async {
        guard let core = currentCore() else {
            status = .failed(PushErrorText.notReady)
            return
        }
        if on {
            let granted = (try? await UNUserNotificationCenter.current()
                .requestAuthorization(options: [.alert, .sound, .badge])) ?? false
            guard granted else {
                _ = persistEnabled(false, core: core)
                status = .failed(PushErrorText.systemOff)
                return
            }
            guard persistEnabled(true, core: core) else { return }
            status = .waiting
            UIApplication.shared.registerForRemoteNotifications()
            await sendToken()
        } else {
            guard persistEnabled(false, core: core) else { return }
            registeredToken = nil
            status = .off
            do {
                try await core.pushUnregister()
            } catch {
                status = .failed(PushErrorText.sentence(for: error))
            }
        }
    }

    func setLockscreenDetails(_ on: Bool) {
        PushSharedSettings.setShowDetails(on, defaults: defaults)
    }

    // MARK: taps

    func handleTap(_ link: PushDeepLink) {
        pendingLink = link
    }

    /// The route for the pending tap (and clears it); nil when there is none.
    func consumePendingRoute() async -> Route? {
        guard let link = pendingLink else { return nil }
        pendingLink = nil
        if let agents = AgentsDeepLink(host: link.host, kind: link.kind, session: link.session) {
            AgentsDeepLinkInbox.shared.post(agents)
        }
        let core = currentCore()
        let destination = await PushLinkResolver.destination(for: link) { host in
            guard let core else { return [] }
            return try await core.sessions(host: host).map { PushSessionRef(id: $0.id, name: $0.name) }
        }
        return destination.route
    }

    // MARK: private

    private func enteredForeground() {
        guard let core = currentCore() else { return }
        let settings = core.settings()
        setLockscreenDetails(settings.lockscreenDetails)
        renewal.schedule()
        guard settings.pushEnabled else {
            status = .off
            return
        }
        if registeredToken == nil { status = .waiting }
        Task {
            await registerIfAuthorized()
            await postMissedAlerts(core)
        }
    }

    /// Re-registers with APNs on every foreground (Apple's advice; the token can change). No
    /// prompt here: authorisation is asked only from the settings switch.
    private func registerIfAuthorized() async {
        let settings = await UNUserNotificationCenter.current().notificationSettings()
        switch settings.authorizationStatus {
        case .authorized, .provisional, .ephemeral:
            UIApplication.shared.registerForRemoteNotifications()
        case .denied:
            status = .failed(PushErrorText.systemOff)
        default:
            break
        }
    }

    /// `push_register` with the APNs token (8.2 step 1). The core compares the token with the
    /// one it registered and does the relay work; it is called on every new token so a failed
    /// registration is retried at the next foreground.
    private func sendToken() async {
        guard let token, !registering, let core = currentCore(), core.settings().pushEnabled else { return }
        registering = true
        defer { registering = false }
        do {
            try await core.pushRegister(registration: PushRegistration(provider: .apns, token: token))
            registeredToken = token
            status = .on
        } catch {
            status = .failed(PushErrorText.sentence(for: error))
        }
    }

    private func persistEnabled(_ on: Bool, core: MobileCoreProtocol) -> Bool {
        var settings = core.settings()
        guard settings.pushEnabled != on else { return true }
        settings.pushEnabled = on
        do {
            try core.updateSettings(settings: settings)
            return true
        } catch {
            status = .failed(PushErrorText.sentence(for: error))
            return false
        }
    }

    /// Alerts the provider lost (8.3): the core polls each watch's inbox once; each is shown
    /// as a local notification under the same rules as a push.
    private func postMissedAlerts(_ core: MobileCoreProtocol) async {
        guard let alerts = try? await core.missedAlerts(), !alerts.isEmpty else { return }
        let showDetails = PushSharedSettings.showDetails(defaults: defaults)
        let center = UNUserNotificationCenter.current()
        for alert in alerts {
            let content = UNMutableNotificationContent()
            content.body = NSString.localizedUserNotificationString(forKey: Brand.pushPlaceholderKey, arguments: nil)
            content.sound = .default
            PushComposer.apply(PushComposer.compose(.notification(PushFields(alert)), showDetails: showDetails), to: content)
            let request = UNNotificationRequest(identifier: Self.requestIdentifier(eventId: alert.eventId), content: content, trigger: nil)
            try? await center.add(request)
        }
    }

    /// One local notification per event id (the core already drops duplicates).
    nonisolated static func requestIdentifier(eventId: String) -> String {
        let kept = eventId.utf8.lazy.filter { byte in
            (UInt8(ascii: "0")...UInt8(ascii: "9")).contains(byte)
                || (UInt8(ascii: "a")...UInt8(ascii: "z")).contains(byte)
                || (UInt8(ascii: "A")...UInt8(ascii: "Z")).contains(byte)
        }.prefix(64)
        return "missed-" + String(decoding: Array(kept), as: UTF8.self)
    }

    private func registerCategories() {
        let placeholder = NSString.localizedUserNotificationString(forKey: Brand.pushPlaceholderKey, arguments: nil)
        let category = UNNotificationCategory(
            identifier: PushComposer.categoryIdentifier,
            actions: [],
            intentIdentifiers: [],
            hiddenPreviewsBodyPlaceholder: placeholder,
            options: []
        )
        UNUserNotificationCenter.current().setNotificationCategories([category])
    }
}

/// The settings switch's view of push (`SettingsModel`; tests use a fake).
@MainActor
protocol PushControl: AnyObject {
    func setEnabled(_ on: Bool) async
    func setLockscreenDetails(_ on: Bool)
}

extension PushCoordinator: PushControl {}

extension PushDestination {
    var route: Route {
        switch self {
        case let .sessions(host): return .sessions(host: host)
        case let .terminal(host, session): return .terminal(host: host, session: session)
        case let .agents(host): return .agents(host: host)
        }
    }
}
